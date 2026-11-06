# run.ps1 이 쓰는 판정 함수 (S15P31C107-126). 서버·k6 를 건드리지 않는 순수 함수라 tests/run-lib.test.ps1 로 검사한다.
#   . "$PSScriptRoot\run-lib.ps1"

# k6 종료 코드 중 "측정 자체는 유효" 인 값. 0 = 기준 통과, 99 = 기준(p95·에러율) 초과 — 한계를 찾는 테스트라 둘 다 유효한 결과
$script:ValidExitCodes = @(0, 99)

# k6 --summary-export 파일과 종료 코드로 단계 결과를 읽는다.
# 돌려주는 값: @{ Valid; Reason; Failed; Reqs; ChecksFail }
#   Valid=false 는 "측정 무효" — 파일이 없거나 깨짐, 필수 metric 없음, 요청 0건, k6 가 설정·시작 오류(0·99 외 코드)로 끝남.
#   예전에는 이 경우 에러율 0 으로 기록돼 다음 단계 생략 판단을 그냥 통과했다(!138 리뷰).
function ParseStepResult([string]$summaryPath, [int]$exitCode) {
  $r = @{ Valid = $false; Reason = ''; Failed = 0.0; Reqs = 0; ChecksFail = 0.0 }
  if ($script:ValidExitCodes -notcontains $exitCode) {
    $r.Reason = "k6 종료 코드 $exitCode (설정·시작·중단 오류)"
  }
  if (-not (Test-Path $summaryPath)) {
    $r.Reason = (@($r.Reason, 'summary 파일 없음') | Where-Object { $_ }) -join '; '
    return $r
  }
  try {
    $m = (Get-Content $summaryPath -Raw -Encoding utf8 | ConvertFrom-Json).metrics
  } catch {
    $r.Reason = (@($r.Reason, 'summary 파일 손상') | Where-Object { $_ }) -join '; '
    return $r
  }
  if (-not $m -or -not $m.http_req_failed -or -not $m.http_reqs) {
    $r.Reason = (@($r.Reason, '필수 metric(http_req_failed·http_reqs) 없음') | Where-Object { $_ }) -join '; '
    return $r
  }
  $r.Failed = [double]$m.http_req_failed.value
  $r.Reqs = [int]$m.http_reqs.count
  if ($m.checks -and ($m.checks.passes + $m.checks.fails) -gt 0) {
    $r.ChecksFail = [double]$m.checks.fails / ($m.checks.passes + $m.checks.fails)
  }
  if ($r.Reqs -le 0) {
    $r.Reason = (@($r.Reason, '요청 0건') | Where-Object { $_ }) -join '; '
    return $r
  }
  if ($r.Reason) { return $r }   # 종료 코드가 이상하면 숫자가 있어도 무효
  $r.Valid = $true
  return $r
}

# 한 단계(데우기 포함)가 끝난 뒤 다음에 할 일. 돌려주는 값: 'continue' | 'skip-scenario' | 'stop-all'
#   stop-all     : 측정 무효, 회복 안 됨, 컨테이너 unhealthy/Restarting → 전체 중단(기록 수거는 finally 가 함)
#   skip-scenario: 에러율이 SkipAt 이상 → 이 시나리오의 더 큰 단계는 생략. 데우기도 같은 규칙(!138 리뷰: 데우기 실패를 버리고 50명으로 올라갔음)
function StepVerdict($result, [bool]$recovered, [string]$health, [double]$skipAt, [string]$restarted = '') {
  if (-not $result.Valid) { return 'stop-all' }
  if (-not $recovered) { return 'stop-all' }
  if ($health -match 'unhealthy|Restarting') { return 'stop-all' }
  if ($restarted) { return 'stop-all' }   # 회복 대기 중에 재시작을 마쳐 지금은 healthy 여도 재시작은 재시작 (!138 리뷰)
  if ($result.Failed -ge $skipAt) { return 'skip-scenario' }
  return 'continue'
}

# 컨테이너 재시작·재생성 검출. before/after 는 "이름 ID 재시작횟수" 줄 목록(docker inspect -f '{{.Name}} {{.Id}} {{.RestartCount}}').
# 단계가 끝난 뒤 docker ps 에 Restarting 이 없어도(이미 다시 떠서 healthy) 재시작은 있었던 것이므로, 사전 상태와 비교해 잡는다.
# 돌려주는 값: 재시작·재생성된 컨테이너 설명(없으면 빈 문자열)
function RestartDetected([string[]]$before, [string[]]$after) {
  $parse = { param($lines) $h = @{}; foreach ($l in @($lines)) { $f = ("$l".Trim() -split '\s+'); if ($f.Count -ge 3) { $h[$f[0].TrimStart('/')] = @{ Id = $f[1]; Count = [int]$f[2] } } }; $h }
  $b = & $parse $before; $a = & $parse $after
  $out = @()
  foreach ($name in $b.Keys) {
    if (-not $a.ContainsKey($name)) { $out += "$name 사라짐"; continue }
    if ($a[$name].Id -ne $b[$name].Id) { $out += "$name 재생성(컨테이너 ID 변경)"; continue }
    if ($a[$name].Count -gt $b[$name].Count) { $out += "$name 재시작 $($b[$name].Count)→$($a[$name].Count)" }
  }
  return ($out -join ', ')
}

# 단계 인원 정규화. lib.js 의 MAX_VUS(200)와 같은 상한으로 잘라 실제 부하·파일명·steps.csv·보고서가 같은 값을 쓰게 한다 (!138 리뷰: -Steps 300 이면
# k6 는 200 으로 돌면서 기록은 300 으로 남아 "300명까지 여유" 가 나올 수 있었음). 0 이하·중복은 버리고 오름차순.
$script:MaxVus = 200
function NormalizeSteps([string]$steps) {
  $out = @()
  foreach ($x in ($steps -split ',')) {
    $n = 0; if (-not [int]::TryParse($x.Trim(), [ref]$n)) { continue }
    if ($n -le 0) { continue }
    if ($n -gt $script:MaxVus) { $n = $script:MaxVus }
    if ($out -notcontains $n) { $out += $n }
  }
  return ,($out | Sort-Object)
}
