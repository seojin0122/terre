# 부하 테스트 한 번에 실행 (S15P31C107-126). 저장소 루트에서:
#   powershell -File scripts/loadtest/run.ps1                          # 배포 서버, B → A, 단계 50·100·200명을 하나씩
#   powershell -File scripts/loadtest/run.ps1 -Local -Steps 5 -Hold 20s  # 로컬 연습
# 순서: 사전 확인 → 서버 관찰 시작 → 테스트 계정 준비 → 시나리오마다 [데우기 → 단계 → 회복 측정 → 다음 단계] → 기록 수거 → 보고서
# 단계는 k6 를 따로 돌려서 단계별 수치가 그대로 남는다. 한 단계의 에러율이 SkipAt(기본 5%) 이상이면 그 시나리오의 더 큰 단계는 건너뛴다.
# 결과: scripts/loadtest/results/<시각>/ (커밋하지 않음). -Live 를 주면 실시간 그래프 http://localhost:5665
param(
  [switch]$Local,
  [switch]$Live,
  [string]$Order = 'b,a',          # 실행 순서. 무거운 A(지도)를 뒤에 둬 B(사용자 흐름) 결과를 먼저 확보한다
  [string]$Steps = '50,100,200',
  [string]$Hold = '2m',
  [string]$Warmup = '1m',
  [double]$SkipAt = 0.05,          # 이 에러율 이상이면 다음 단계 생략
  [int]$RecoverMax = 180,          # 회복 대기 최대 초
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
$Scripts = @{ a = 'a-tiles.js'; b = 'b-flow.js' }
$Names = @{ a = 'A 지도 열기'; b = 'B 사업장 분석' }
# 측정 중에는 API뿐 아니라 첨부 저장소까지 현재 Compose 서비스가 모두 떠 있어야 한다.
# RustFS가 빠진 상태에서는 분석·첨부 관련 동작을 정상 배포라고 볼 수 없으므로 시작 전에 막는다.
$ExpectedContainers = @(
  'terre-service-db-1',
  'terre-service-redis-1',
  'terre-service-rustfs-1',
  'terre-service-backend-1',
  'terre-service-screening-1',
  'terre-service-web-1'
)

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
function Utc() { (Get-Date).ToUniversalTime().ToString('HH:mm:ss') }
function Csv($file, $line) { Add-Content -Path "$Out\$file" -Value $line -Encoding utf8 }

# k6 를 PowerShell 파이프 없이 실행한다(파이프로 받으면 테스트가 끝나도 k6 가 종료되지 않는 경우가 있었음).
. (Join-Path $PSScriptRoot 'run-lib.ps1')   # ParseStepResult · StepVerdict (tests/run-lib.test.ps1 로 검사)

function K6($logName, [string[]]$k6Args) {
  $quoted = $k6Args | ForEach-Object { if ($_ -match '\s') { "`"$_`"" } else { $_ } }
  $p = Start-Process -FilePath $K6 -ArgumentList (@('run', '-q') + $quoted) -NoNewWindow -Wait -PassThru `
    -RedirectStandardOutput "$Out\$logName.log" -RedirectStandardError "$Out\$logName.err.log"
  return $p.ExitCode
}

# backend·DB 를 거치는 요청으로 상태를 본다. 첫 화면 "/" 은 nginx 가 파일만 주므로 backend 가 죽어도 200 이라 쓰지 않는다
function Probe() {
  $sw = [Diagnostics.Stopwatch]::StartNew()
  try { $code = (Invoke-WebRequest -UseBasicParsing -Uri "$Base/api/v1/layers" -TimeoutSec 10).StatusCode } catch { $code = 0 }
  return @{ code = $code; ms = [int]$sw.ElapsedMilliseconds }
}

# 부하가 끝난 뒤 정상으로 돌아오기까지 걸린 시간. 5초마다 확인해 3번 연속 200 이고 기준(baseline×3, 최소 500ms) 안이면 회복으로 본다
function WaitRecover($scen, $step) {
  $limit = [Math]::Max(500, $script:Baseline * 3)
  $ok = 0; $sw = [Diagnostics.Stopwatch]::StartNew(); $last = $null
  while ($sw.Elapsed.TotalSeconds -lt $RecoverMax) {
    $r = Probe; $last = $r
    Csv 'recovery-probes.csv' "$scen,$step,$([int]$sw.Elapsed.TotalSeconds),$($r.code),$($r.ms)"
    if ($r.code -eq 200 -and $r.ms -le $limit) { $ok++ } else { $ok = 0 }
    if ($ok -ge 3) { break }
    Start-Sleep -Seconds 5
  }
  $secs = [int]$sw.Elapsed.TotalSeconds; $recovered = ($ok -ge 3)
  Csv 'recovery.csv' "$scen,$step,$secs,$recovered,$($last.code),$($last.ms)"
  Log ("  회복: {0} ({1}초, 마지막 {2} {3}ms, 기준 {4}ms)" -f $(if ($recovered) { '됨' } else { '안 됨' }), $secs, $last.code, $last.ms, $limit)
  return $recovered
}

function ServerHealth() {
  if ($Local) { return '' }
  return (ssh $Server "docker ps --format '{{.Names}}={{.Status}}' | sed 's/terre-service-//' | tr '\n' ' '")
}

# 컨테이너 이름·ID·재시작 횟수. 측정 시작 전 값과 비교해 재시작·재생성을 잡는다 (RestartDetected)
function ContainerState() {
  if ($Local) { return @() }
  return @(ssh $Server "docker inspect -f '{{.Name}} {{.Id}} {{.RestartCount}}' `$(docker ps -aq --filter name=terre-service)")
}

function RunStep($scen, $step, $hold, $warm, $label) {
  $name = "$scen-$step"
  $env:K6_WEB_DASHBOARD = 'true'
  $env:K6_WEB_DASHBOARD_EXPORT = "$Out\$name-report.html"
  $env:K6_WEB_DASHBOARD_OPEN = 'false'
  $env:K6_WEB_DASHBOARD_PORT = if ($Live) { '5665' } else { '-1' }
  $start = Utc
  Log "$($Names[$scen]) $label 시작"
  $exit = K6 "$name-k6" @('--summary-export', "$Out\$name-summary.json",
    '-e', "BASE=$Base", '-e', "STEPS=$step", '-e', "HOLD=$hold", '-e', "WARMUP=$warm", '-e', "ACCOUNTS=$Accounts",
    '-e', "LOADTEST_PASSWORD=$Password", "$PSScriptRoot\$($Scripts[$scen])")
  $end = Utc
  # 측정 유효성과 에러율을 따로 본다. 파일 없음·손상·요청 0건·k6 설정 오류는 "측정 무효" (예전엔 에러율 0 으로 넘어갔음, !138 리뷰)
  $r = ParseStepResult "$Out\$name-summary.json" $exit
  Csv 'steps.csv' "$scen,$step,$start,$end,$exit,$($r.Failed),$($r.Reqs),$($r.Valid),$($r.Reason)"
  if ($r.Valid) {
    # 종료 코드 99 는 판정 기준(p95·에러율) 중 하나 이상을 넘은 것. 한계를 찾는 테스트라 실패가 아니다
    Log ("  끝: 요청 {0}건, 에러율 {1:P2}, 체크 실패율 {2:P1}, 종료 코드 {3}" -f $r.Reqs, $r.Failed, $r.ChecksFail, $exit)
  } else {
    Log ("  끝: 측정 무효 — {0} (종료 코드 {1}, {2}-k6.err.log 확인)" -f $r.Reason, $exit, $name)
  }
  return $r
}

# 1) 사전 확인
$stepList = NormalizeSteps $Steps   # 200 상한·중복 제거. k6(lib.js)도 같은 상한이라 실제 부하·파일명·steps.csv·보고서가 같은 값
$StepsText = $stepList -join ','
if ($StepsText -ne (($Steps -split ',' | ForEach-Object { $_.Trim() }) -join ',')) { Log "단계 인원 정규화: $Steps → $StepsText (상한 $($script:MaxVus)명)" }
Log "대상 $Base, 순서 $Order, 단계 $StepsText (유지 $Hold, 데우기 $Warmup, 생략 기준 $($SkipAt*100)%)"
$p = Probe
if ($p.code -ne 200) { throw "layers 응답 $($p.code). 서버 상태를 먼저 확인하세요" }
if (-not $Local) {
  $ps = ssh $Server "docker ps --format '{{.Names}} {{.Status}} {{.Image}}'"
  $ps | Out-File "$Out\before-ps.txt" -Encoding utf8
  $ps | ForEach-Object { Log "  $_" }
  $missing = @($ExpectedContainers | Where-Object { -not ($ps -match ('^{0}\s' -f [regex]::Escape($_))) })
  if ($missing.Count -gt 0 -or ($ps -match 'unhealthy|Restarting')) {
    $detail = if ($missing.Count -gt 0) { "누락: $($missing -join ', ')" } else { 'unhealthy 또는 Restarting 상태가 있습니다' }
    throw "측정 전 Compose 서비스가 정상이 아닙니다 ($detail)"
  }
  ssh $Server "docker inspect -f '{{.Name}} restart={{.RestartCount}} oom={{.State.OOMKilled}}' `$(docker ps -q); echo; nproc; free -m | sed -n 2p; cat /sys/fs/cgroup/cpu.stat 2>/dev/null | head -3" |
    Out-File "$Out\before-server.txt" -Encoding utf8
  Log '확인: GitLab 에 도는 파이프라인이 없고, 팀에 측정 시작을 알렸나요? (MR·push·develop 머지 금지)'
  if (-not $Yes) { if ((Read-Host '시작하려면 y') -ne 'y') { throw '중단' } }
}

# 기준 응답시간(한가할 때): 5번 재서 중앙값
$samples = 1..5 | ForEach-Object { (Probe).ms; Start-Sleep -Milliseconds 300 }
$script:Baseline = ($samples | Sort-Object)[2]
Log "기준 응답시간(layers): $($script:Baseline)ms (표본 $($samples -join '/'))"
Csv 'meta.csv' "base,$Base"; Csv 'meta.csv' "baseline_ms,$($script:Baseline)"; Csv 'meta.csv' "hold,$Hold"; Csv 'meta.csv' "steps,$StepsText"; Csv 'meta.csv' "order,$Order"
Csv 'steps.csv' 'scenario,step,start_utc,end_utc,exit,failed_rate,requests,valid,reason'
Csv 'recovery.csv' 'scenario,step,seconds,recovered,last_code,last_ms'
Csv 'recovery-probes.csv' 'scenario,step,elapsed_s,code,ms'

# 2) 서버 관찰 시작
$Remote = "~/loadtest/$Stamp"
if (-not $Local) {
  Get-Content "$PSScriptRoot\monitor.sh" -Raw | ssh $Server "mkdir -p ~/loadtest && cat > ~/loadtest/monitor.sh"
  ssh $Server "nohup bash ~/loadtest/monitor.sh $Remote > /dev/null 2>&1 &"
  Log "서버 관찰 시작 ($Remote)"
}
$StartedAt = (Get-Date).ToUniversalTime().ToString('yyyy-MM-ddTHH:mm:ssZ')
Csv 'meta.csv' "started_utc,$StartedAt"
$script:BaseState = ContainerState   # 재시작 검출 기준
if (-not $Local) { Csv 'meta.csv' "image,$(ssh $Server "docker inspect -f '{{.Config.Image}}' terre-service-backend-1")" }

$stopAll = $false
try {
  # 3) 테스트 계정 준비 (이미 있으면 건너뜀)
  if (-not $SkipSetup -and $Order -match 'b') {
    $exit = K6 'setup' @('-e', "BASE=$Base", '-e', "ACCOUNTS=$Accounts", '-e', "LOADTEST_PASSWORD=$Password", "$PSScriptRoot\setup-accounts.js")
    Get-Content "$Out\setup.err.log" -Encoding utf8 | Select-String '준비됨|실패' | ForEach-Object { Log "  $($_.Line)" }
    if ($exit -ne 0) { throw '테스트 계정 준비 실패 (setup.err.log 확인)' }
  }

  # 4) 시나리오마다: 데우기 → 단계 하나씩 → 회복 측정
  foreach ($scen in $Order.Split(',')) {
    if ($stopAll) { break }
    if (-not $Scripts.ContainsKey($scen)) { Log "모르는 시나리오 '$scen' 건너뜀"; continue }
    Log "=== $($Names[$scen]) ==="
    # 데우기(5명)도 본 단계와 같은 판정을 거친다: 무효·회복 실패·컨테이너 이상이면 전체 중단, 에러율이 높으면 더 큰 단계로 안 올라감 (!138 리뷰)
    $plan = @(@{ n = 5; hold = $Warmup; label = "데우기 5명 $Warmup"; rec = '5' })   # 회복 기록 키도 단계 키(5)와 같게 — report.py 가 같은 키로 찾음
    $plan += $stepList | ForEach-Object { @{ n = $_; hold = $Hold; label = "$_명 $Hold"; rec = "$_" } }
    foreach ($st in $plan) {
      $r = RunStep $scen $st.n $st.hold '0s' $st.label
      $rec = WaitRecover $scen $st.rec
      $h = ServerHealth; if ($h) { Log "  컨테이너: $h"; Csv 'health.csv' "$scen,$($st.n),$h" }
      $restarted = RestartDetected $script:BaseState (ContainerState)
      if ($restarted) { Log "  재시작 감지: $restarted"; Csv 'health.csv' "$scen,$($st.n),RESTART $restarted" }
      $verdict = StepVerdict $r $rec $h $SkipAt $restarted
      if ($verdict -eq 'stop-all') {
        if (-not $r.Valid) { Log "측정 무효라 여기서 멈춥니다 (원인: $($r.Reason))" }
        elseif (-not $rec) { Log "회복되지 않아 여기서 멈춥니다 (docs/09 복구 절차)" }
        elseif ($restarted) { Log "컨테이너가 재시작돼 여기서 멈춥니다 (docs/09 복구 절차): $restarted" }
        else { Log "컨테이너 이상으로 여기서 멈춥니다" }
        $stopAll = $true; break
      }
      if ($verdict -eq 'skip-scenario') { Log ("  에러율 {0:P1} ≥ {1:P0}: 이 시나리오의 더 큰 단계는 건너뜁니다" -f $r.Failed, $SkipAt); break }
    }
  }
}
finally {
  # 5) 관찰 종료·기록 수거
  if (-not $Local) {
    ssh $Server "pkill -f 'loadtest/monitor.sh'; true"
    # 끝의 \ 는 따옴표를 깨뜨리므로 / 로 (폴더 이름에 공백이 있어도 됨)
    scp -q "${Server}:$Remote/stats.csv" "${Server}:$Remote/db.csv" "$Out/" 2>$null
    ssh $Server "docker inspect -f '{{.Name}} restart={{.RestartCount}} oom={{.State.OOMKilled}}' `$(docker ps -aq --filter name=terre-service); echo; cat /sys/fs/cgroup/cpu.stat 2>/dev/null | head -3" |
      Out-File "$Out\after-server.txt" -Encoding utf8
    # WARN/ERROR 첫 줄만(스택 트레이스 제외), 줄 수 제한 없이. report.py 7절이 종류·단계별로 센다
    ssh $Server "docker logs --since $StartedAt terre-service-backend-1 2>&1 | grep -E '^[0-9]{4}-' | grep -E ' (WARN|ERROR) ' | grep -v HHH000247 | cut -c1-400" |
      Out-File "$Out\backend-errors.txt" -Encoding utf8
    ssh $Server "docker ps --format '{{.Names}} {{.Status}}'" | Out-File "$Out\after-ps.txt" -Encoding utf8
    # nginx 접근 로그 → API 별 상태 코드 집계(어느 API 가 몇 번 4xx/5xx/499 였는지). 숫자 경로는 N 으로
    $sedPath = 's#^.*"(GET|POST|PUT|DELETE) ([^ ?]+)[^"]*" ([0-9]{3}) .*#\3 \1 \2#; s#/[0-9]+#/N#g'
    ssh $Server "docker logs --since $StartedAt terre-service-web-1 2>&1 | grep -E '\"\" (4|5)[0-9]{2} ' | sed -E '$sedPath' | sort | uniq -c | sort -rn | sed -E 's/^ +//'" |
      Out-File "$Out\nginx-status.txt" -Encoding utf8
    ssh $Server "docker logs --since $StartedAt terre-service-web-1 2>&1 | grep -E '\"\" [0-9]{3} ' | sed -E '$sedPath' | cut -d' ' -f2- | sort | uniq -c | sort -rn | sed -E 's/^ +//'" |
      Out-File "$Out\nginx-total.txt" -Encoding utf8
    Log '서버 기록 수거 완료'
  }
  # 6) 보고서 초안 (results/<시각>/report.md)
  $py = (Get-Command python -ErrorAction SilentlyContinue).Source
  if ($py) { & $py -X utf8 -I "$PSScriptRoot\report.py" "$Out" | Out-Host } else { Log 'python 이 없어 보고서는 나중에: python scripts/loadtest/report.py <결과 폴더>' }
  Log "결과 폴더: $Out"
}
