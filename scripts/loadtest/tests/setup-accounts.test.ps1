# setup-accounts.js 실패 처리 회귀 (S15P31C107-126, !138 리뷰). 가짜 backend(setup-stub.py)에 k6 를 붙여 종료 코드를 본다. 서버·DB 안 씀.
#   powershell -File scripts/loadtest/tests/setup-accounts.test.ps1   → 실패가 있으면 종료 코드 1
#   필요: k6, python. 포트 18090 사용.
$ErrorActionPreference = 'Stop'
$K6 = if (Get-Command k6 -ErrorAction SilentlyContinue) { 'k6' } else { 'C:\Program Files\k6\k6.exe' }
$root = Resolve-Path "$PSScriptRoot\.."
$port = 18090
$fails = 0
function Check($name, $cond) { if ($cond) { Write-Host "  ok   $name" } else { Write-Host "  FAIL $name"; $script:fails++ } }

function RunCase($mode, $password, [bool]$expectOk) {
  $stub = Start-Process python -ArgumentList @('-X', 'utf8', "`"$PSScriptRoot\setup-stub.py`"", $mode, $port) -NoNewWindow -PassThru
  try {
    Start-Sleep -Seconds 1
    $args = @('run', '-q', '-e', "BASE=http://127.0.0.1:$port", '-e', 'ACCOUNTS=1')
    if ($password) { $args += @('-e', "LOADTEST_PASSWORD=$password") }
    $args += "`"$root\setup-accounts.js`""
    $p = Start-Process $K6 -ArgumentList $args -NoNewWindow -Wait -PassThru -RedirectStandardOutput "$env:TEMP\setup-$mode.log" -RedirectStandardError "$env:TEMP\setup-$mode.err.log"
    $code = $p.ExitCode
  } finally { Stop-Process -Id $stub.Id -Force -ErrorAction SilentlyContinue }
  $label = "$mode" + $(if ($password) { '' } else { ' (비밀번호 없음)' })
  if ($expectOk) { Check "$label → 종료 코드 0 (정상 준비)" ($code -eq 0) } else { Check "$label → 종료 코드 $code ≠ 0 (본 측정 시작 안 됨)" ($code -ne 0) }
}

Write-Host "== setup-accounts.js 종료 코드"
RunCase 'ok' 'pw' $true
RunCase 'signup503' 'pw' $false
RunCase 'sites-bad' 'pw' $false
RunCase 'site-fail' 'pw' $false
RunCase 'ok' '' $false

if ($fails -gt 0) { Write-Host "실패 $fails 건"; exit 1 } else { Write-Host "모두 통과"; exit 0 }