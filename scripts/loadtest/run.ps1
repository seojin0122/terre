# 부하 테스트 한 번에 실행 (S15P31C107-126). 저장소 루트에서:
#   powershell -File scripts/loadtest/run.ps1                 # 배포 서버, A → B, 50·100·200명
#   powershell -File scripts/loadtest/run.ps1 -Local -Steps 5 -Hold 30s -Warmup 10s   # 로컬 연습
# 순서: 사전 확인 → 서버 관찰 시작 → 테스트 계정 준비 → A → 2분 회복 → B → 관찰 종료·기록 수거
# 결과: scripts/loadtest/results/<시각>/ (커밋하지 않음). -Live 를 주면 실시간 그래프 http://localhost:5665
param(
  [switch]$Local,
  [switch]$Live,
  [ValidateSet('all', 'a', 'b')][string]$Scenario = 'all',
  [string]$Steps = '50,100,200',
  [string]$Hold = '3m',
  [string]$Warmup = '2m',
  [int]$Accounts = 10,
  [switch]$SkipSetup,
  [switch]$Yes
)
$ErrorActionPreference = 'Stop'
$Root = Resolve-Path "$PSScriptRoot\..\.."
$Server = 'k15c107'
$Base = if ($Local) { 'http://localhost:8088' } else { 'http://k15c107.p.ssafy.io:8088' }
$K6 = (Get-Command k6 -ErrorAction SilentlyContinue).Source
if (-not $K6) { $K6 = 'C:\Program Files\k6\k6.exe' }
if (-not (Test-Path $K6)) { throw 'k6 가 없습니다. winget install GrafanaLabs.k6' }

# 테스트 계정 비밀번호: 저장소 루트 .env(커밋 안 됨)의 LOADTEST_PASSWORD. 없으면 만들어 적는다(화면에 출력하지 않음)
$envFile = Join-Path $Root '.env'
$line = Select-String -Path $envFile -Pattern '^LOADTEST_PASSWORD=' -ErrorAction SilentlyContinue | Select-Object -First 1
if ($line) { $Password = $line.Line.Substring('LOADTEST_PASSWORD='.Length) }
else {
  $Password = 'Lt-' + (-join ((48..57) + (65..90) + (97..122) | Get-Random -Count 20 | ForEach-Object { [char]$_ }))
  Add-Content -Path $envFile -Value "`nLOADTEST_PASSWORD=$Password" -Encoding ascii
  Write-Host '테스트 계정 비밀번호를 .env 에 새로 적었어요 (LOADTEST_PASSWORD)'
}

$Stamp = Get-Date -Format 'yyyyMMdd-HHmm'
$Out = Join-Path $PSScriptRoot "results\$Stamp"
New-Item -ItemType Directory -Force $Out | Out-Null
function Log($msg) { $t = Get-Date -Format 'HH:mm:ss'; Add-Content -Path "$Out\run.log" -Value "$t $msg" -Encoding utf8; Write-Host "$t $msg" }

# k6 를 PowerShell 파이프 없이 실행한다(파이프로 받으면 테스트가 끝나도 k6 가 종료되지 않는 경우가 있었음).
# -q 로 진행 막대는 끄고(실시간 상황은 대시보드), 마지막 요약표만 파일에 받아 화면에 보여 준다.
function K6($logName, [string[]]$k6Args) {
  $quoted = $k6Args | ForEach-Object { if ($_ -match '\s') { "`"$_`"" } else { $_ } }
  $p = Start-Process -FilePath $K6 -ArgumentList (@('run', '-q') + $quoted) -NoNewWindow -Wait -PassThru `
    -RedirectStandardOutput "$Out\$logName.log" -RedirectStandardError "$Out\$logName.err.log"
  Get-Content "$Out\$logName.log" -Encoding utf8 | Write-Host
  return $p.ExitCode
}

# 1) 사전 확인
Log "대상 $Base, 시나리오 $Scenario, 단계 $Steps (유지 $Hold)"
$code = (Invoke-WebRequest -UseBasicParsing -Uri "$Base/" -TimeoutSec 10).StatusCode
if ($code -ne 200) { throw "첫 화면 응답 $code. 서버 상태를 먼저 확인하세요" }
if (-not $Local) {
  $ps = ssh $Server "docker ps --format '{{.Names}} {{.Status}} {{.Image}}'"
  $ps | Out-File "$Out\before-ps.txt" -Encoding utf8
  $ps | ForEach-Object { Log "  $_" }
  if (($ps | Measure-Object).Count -lt 5 -or ($ps -match 'unhealthy|Restarting')) { throw '컨테이너 5개가 정상이 아닙니다' }
  ssh $Server "docker inspect -f '{{.Name}} restart={{.RestartCount}} oom={{.State.OOMKilled}}' `$(docker ps -q)" |
    Out-File "$Out\before-restarts.txt" -Encoding utf8
  Log '확인: GitLab 에 도는 파이프라인이 없고, 팀에 측정 시작을 알렸나요? (MR·push·develop 머지 금지)'
  if (-not $Yes) { if ((Read-Host '시작하려면 y') -ne 'y') { throw '중단' } }
}

# 2) 서버 관찰 시작
$Remote = "~/loadtest/$Stamp"
if (-not $Local) {
  Get-Content "$PSScriptRoot\monitor.sh" -Raw | ssh $Server "mkdir -p ~/loadtest && cat > ~/loadtest/monitor.sh"
  ssh $Server "nohup bash ~/loadtest/monitor.sh $Remote > /dev/null 2>&1 &"
  Log "서버 관찰 시작 ($Remote)"
}
$StartedAt = (Get-Date).ToUniversalTime().ToString('yyyy-MM-ddTHH:mm:ssZ')

function RunK6($name, $script) {
  Log "$name 시작"
  # 그래프 보고서(HTML)는 항상 남긴다. 실시간 화면(-Live)은 브라우저 탭이 열려 있는 동안 k6 가 끝나지 않으므로
  # 기본은 끄고, 켰을 때는 테스트가 끝나면 탭을 닫아야 다음 단계로 넘어간다.
  $env:K6_WEB_DASHBOARD = 'true'
  $env:K6_WEB_DASHBOARD_EXPORT = "$Out\$name-report.html"
  $env:K6_WEB_DASHBOARD_OPEN = 'false'
  $env:K6_WEB_DASHBOARD_PORT = if ($Live) { '5665' } else { '-1' }
  if ($Live) { Log '실시간 화면: http://localhost:5665 (테스트가 끝나면 탭을 닫아 주세요)' }
  $exit = K6 "$name-k6" @('--summary-export', "$Out\$name-summary.json",
    '-e', "BASE=$Base", '-e', "STEPS=$Steps", '-e', "HOLD=$Hold", '-e', "WARMUP=$Warmup", '-e', "ACCOUNTS=$Accounts",
    '-e', "LOADTEST_PASSWORD=$Password", "$PSScriptRoot\$script")
  # 종료 코드 0 이 아니면 판정 기준(p95·에러율) 중 하나 이상을 넘은 것. 한계를 찾는 테스트라 실패가 아니다
  $failed = 0
  try { $failed = (Get-Content "$Out\$name-summary.json" -Raw | ConvertFrom-Json).metrics.http_req_failed.value } catch {}
  Log ("$name 끝 (종료 코드 $exit, 에러율 {0:P2})" -f $failed)
  return $failed
}

try {
  # 3) 테스트 계정 준비 (이미 있으면 건너뜀)
  if (-not $SkipSetup -and $Scenario -ne 'a') {
    Remove-Item Env:K6_WEB_DASHBOARD -ErrorAction SilentlyContinue
    $exit = K6 'setup' @('-e', "BASE=$Base", '-e', "ACCOUNTS=$Accounts", '-e', "LOADTEST_PASSWORD=$Password",
      "$PSScriptRoot\setup-accounts.js")
    Get-Content "$Out\setup.err.log" -Encoding utf8 | Select-String '준비됨|실패' | ForEach-Object { Log "  $($_.Line)" }
    if ($exit -ne 0) { throw '테스트 계정 준비 실패 (setup.err.log 확인)' }
  }

  # 4) A → 회복 → B
  if ($Scenario -in 'all', 'a') { $a = RunK6 'a-tiles' 'a-tiles.js' }
  if ($Scenario -eq 'all') {
    if ($a -ge 0.10) { Log 'A 에러율이 10% 이상이에요. B 는 실행하지 않아요(docs/09 복구 절차)'; return }
    Log '회복 대기 2분'
    Start-Sleep -Seconds 120
    $code = (Invoke-WebRequest -UseBasicParsing -Uri "$Base/" -TimeoutSec 10).StatusCode
    if ($code -ne 200) { Log "회복 안 됨 (첫 화면 $code). B 는 실행하지 않아요"; return }
  }
  if ($Scenario -in 'all', 'b') { RunK6 'b-flow' 'b-flow.js' | Out-Null }
}
finally {
  # 5) 관찰 종료·기록 수거
  if (-not $Local) {
    ssh $Server "pkill -f 'loadtest/monitor.sh'; true"
    scp -q "${Server}:$Remote/stats.csv" "${Server}:$Remote/db.csv" "$Out\" 2>$null
    ssh $Server "docker inspect -f '{{.Name}} restart={{.RestartCount}} oom={{.State.OOMKilled}}' `$(docker ps -aq --filter name=terre-service)" |
      Out-File "$Out\after-restarts.txt" -Encoding utf8
    ssh $Server "docker logs --since $StartedAt terre-service-backend-1 2>&1 | grep -iE 'timeout|HikariPool|Connection is not available|OutOfMemory|ERROR' | tail -200" |
      Out-File "$Out\backend-errors.txt" -Encoding utf8
    ssh $Server "docker ps --format '{{.Names}} {{.Status}}'" | Out-File "$Out\after-ps.txt" -Encoding utf8
    Log '서버 기록 수거 완료'
  }
  Log "결과 폴더: $Out"
}
