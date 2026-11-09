# run-lib.ps1 판정 함수 회귀 (S15P31C107-126, !138 리뷰). Pester 없이 돈다. 서버·k6 안 씀.
#   powershell -File scripts/loadtest/tests/run-lib.test.ps1   → 실패가 있으면 종료 코드 1
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot '..\run-lib.ps1')
$tmp = Join-Path ([IO.Path]::GetTempPath()) ("run-lib-test-" + [guid]::NewGuid().ToString('N').Substring(0, 8))
New-Item -ItemType Directory -Force $tmp | Out-Null
$fails = 0
function Check($name, $cond) { if ($cond) { Write-Host "  ok   $name" } else { Write-Host "  FAIL $name"; $script:fails++ } }
function J($name, $text) { $p = Join-Path $tmp $name; [IO.File]::WriteAllText($p, $text, [Text.UTF8Encoding]::new($false)); return $p }

Write-Host "== ParseStepResult"
$good = J 'good.json' '{"metrics":{"http_req_failed":{"value":0.02},"http_reqs":{"count":120},"checks":{"passes":90,"fails":10}}}'
$r = ParseStepResult $good 99
Check '정상 + 기준 초과(99) → 유효, 에러율·체크 실패율 읽힘' ($r.Valid -and [math]::Abs($r.Failed - 0.02) -lt 1e-9 -and $r.Reqs -eq 120 -and [math]::Abs($r.ChecksFail - 0.1) -lt 1e-9)
$r = ParseStepResult $good 0
Check '정상 + 통과(0) → 유효' $r.Valid
$r = ParseStepResult (Join-Path $tmp 'none.json') 99
Check 'summary 없음 → 무효(예전엔 에러율 0 으로 통과)' ((-not $r.Valid) -and $r.Reason -match '없음')
$r = ParseStepResult (J 'bad.json' '{not json') 0
Check 'summary 손상 → 무효' ((-not $r.Valid) -and $r.Reason -match '손상')
$r = ParseStepResult (J 'nometric.json' '{"metrics":{"vus":{"value":1}}}') 0
Check '필수 metric 없음 → 무효' ((-not $r.Valid) -and $r.Reason -match 'metric')
$r = ParseStepResult (J 'zero.json' '{"metrics":{"http_req_failed":{"value":0},"http_reqs":{"count":0}}}') 0
Check '요청 0건 → 무효' ((-not $r.Valid) -and $r.Reason -match '0건')
$r = ParseStepResult $good 107
Check 'k6 설정·시작 오류(107) → 숫자가 있어도 무효' ((-not $r.Valid) -and $r.Reason -match '107')
$r = ParseStepResult $good 105
Check 'k6 중단(105) → 무효' (-not $r.Valid)

Write-Host "== StepVerdict"
$ok = @{ Valid = $true; Failed = 0.01 }
Check '정상·회복·healthy → continue' ((StepVerdict $ok $true 'backend-1=Up (healthy)' 0.05) -eq 'continue')
Check '데우기 에러율 99% → skip-scenario (50명으로 안 올라감)' ((StepVerdict @{ Valid = $true; Failed = 0.99 } $true 'backend-1=Up (healthy)' 0.05) -eq 'skip-scenario')
Check '에러율 = 기준(5%) → skip-scenario' ((StepVerdict @{ Valid = $true; Failed = 0.05 } $true '' 0.05) -eq 'skip-scenario')
Check '회복 안 됨 → stop-all' ((StepVerdict $ok $false '' 0.05) -eq 'stop-all')
Check 'unhealthy → stop-all' ((StepVerdict $ok $true 'backend-1=Up (unhealthy)' 0.05) -eq 'stop-all')
Check 'Restarting → stop-all' ((StepVerdict $ok $true 'db-1=Restarting (1) 5 seconds ago' 0.05) -eq 'stop-all')
Check '측정 무효 → stop-all (에러율 0 이어도)' ((StepVerdict @{ Valid = $false; Failed = 0 } $true 'backend-1=Up (healthy)' 0.05) -eq 'stop-all')

Write-Host "== RestartDetected (재시작을 마쳐 healthy 로 보여도 잡는지)"
$before = @('/terre-service-backend-1 aaa111 0', '/terre-service-db-1 bbb222 0', '/terre-service-web-1 ccc333 1')
Check '변화 없음 → 빈 문자열' ((RestartDetected $before @('/terre-service-backend-1 aaa111 0', '/terre-service-db-1 bbb222 0', '/terre-service-web-1 ccc333 1')) -eq '')
Check '재시작 횟수 증가 → 감지' ((RestartDetected $before @('/terre-service-backend-1 aaa111 1', '/terre-service-db-1 bbb222 0', '/terre-service-web-1 ccc333 1')) -match 'backend-1 재시작 0→1')
Check '컨테이너 재생성(ID 변경) → 감지' ((RestartDetected $before @('/terre-service-backend-1 ddd444 0', '/terre-service-db-1 bbb222 0', '/terre-service-web-1 ccc333 1')) -match 'backend-1 재생성')
Check '컨테이너 사라짐 → 감지' ((RestartDetected $before @('/terre-service-backend-1 aaa111 0', '/terre-service-web-1 ccc333 1')) -match 'db-1 사라짐')
Check '재시작 감지 → stop-all (healthy 문자열이어도)' ((StepVerdict @{ Valid = $true; Failed = 0 } $true 'backend-1=Up 10 seconds (healthy)' 0.05 'backend-1 재시작 0→1') -eq 'stop-all')
Check '재시작 없음 → continue' ((StepVerdict @{ Valid = $true; Failed = 0 } $true 'backend-1=Up (healthy)' 0.05 '') -eq 'continue')

Write-Host "== NormalizeSteps (200 상한, k6 의 MAX_VUS 와 같은 값)"
Check '50,100,200 → 그대로' (((NormalizeSteps '50,100,200') -join ',') -eq '50,100,200')
Check '300 → 200 으로 제한 (기록·보고서도 200)' (((NormalizeSteps '300') -join ',') -eq '200')
Check '50,300,250 → 50,200 (상한 뒤 중복 제거)' (((NormalizeSteps '50,300,250') -join ',') -eq '50,200')
Check '0·음수·빈칸·글자 제거' (((NormalizeSteps ' 0, -5, ,x, 10 ') -join ',') -eq '10')
Check '순서 정렬' (((NormalizeSteps '100,50') -join ',') -eq '50,100')
Check 'lib.js 의 MAX_VUS 와 같은 상한' (([IO.File]::ReadAllText((Join-Path $PSScriptRoot '..\lib.js')) -match 'MAX_VUS\s*=\s*200') -and $script:MaxVus -eq 200)

Write-Host "== run.ps1 흐름: 데우기 판정이 본 단계와 같은 함수를 거치는지 (정적 확인)"
$runPath = Join-Path $PSScriptRoot '..\run.ps1'
$src = [IO.File]::ReadAllText($runPath)
$CR = [string][char]13; $LF = [string][char]10
Check '데우기 결과를 Out-Null 로 버리지 않음' ($src -notmatch 'RunStep \$scen 5 [^\n]*\| Out-Null')
Check '데우기가 단계 계획($plan)에 포함돼 StepVerdict 를 거침' ($src -match '\$plan = @\(@\{ n = 5' -and $src -match 'StepVerdict \$r \$rec \$h \$SkipAt')
Check 'steps.csv 에 valid·reason 열 기록' ($src -match 'requests,valid,reason')
Check 'run-lib 를 Join-Path 로 읽음(경로에 제어문자 없음)' ($src -match "\. \(Join-Path \`$PSScriptRoot 'run-lib\.ps1'\)")
Check 'run.ps1 에 줄 끝(CRLF) 외의 외톨이 CR 제어문자 없음' (-not [regex]::IsMatch($src, $CR + '(?!' + $LF + ')'))
Check 'run.ps1 에 탭·널 등 다른 제어문자 없음' (-not [regex]::IsMatch($src, '[\x00-\x08\x0b\x0c\x0e-\x1f]'))
Check '실행기가 NormalizeSteps 로 단계를 정규화함' ($src -match 'NormalizeSteps \$Steps')
Check '데우기 회복 기록 키가 단계 키(5)와 같음' ($src -match "rec = '5'" -and $src -notmatch "rec = 'warmup'")
Check '단계마다 사전 상태와 비교해 재시작 검출' ($src -match 'RestartDetected \$script:BaseState \(ContainerState\)' -and $src -match 'StepVerdict \$r \$rec \$h \$SkipAt \$restarted')
Check '측정 전 RustFS를 포함한 Compose 서비스 목록을 확인함' ($src -match "'terre-service-rustfs-1'" -and $src -match '\$ExpectedContainers' -and $src -match '\$missing\.Count -gt 0')

Write-Host "== 실행기 스모크: run.ps1 을 실제로 띄워 run-lib 를 읽은 뒤(첫 Log) 사전 확인에서 멈추는지 (-Local, 8088 에 아무것도 없어야 함. 서버 부하 없음)"
# run.ps1 은 여기서 throw 로 끝나는 게 정상(8088 응답 없음). 자식의 stderr 가 이 스크립트의 Stop 에 걸리지 않게 잠시 Continue
$root = Resolve-Path (Join-Path $PSScriptRoot '..\..\..')
$envPath = Join-Path $root '.env'
$madeEnv = -not (Test-Path -LiteralPath $envPath)
if ($madeEnv) { [IO.File]::WriteAllText($envPath, "LOADTEST_PASSWORD=smoke-only`n", [Text.UTF8Encoding]::new($false)) }
$prevEap = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
$smoke = (& powershell -NoProfile -File $runPath -Local -Yes 2>&1 | Out-String)
$ErrorActionPreference = $prevEap
Check 'run.ps1 이 run-lib 를 읽고 사전 확인까지 진행함' ($smoke -match '대상 http://localhost:8088' -and $smoke -match 'layers 응답' -and $smoke -notmatch 'is not recognized|cmdlet')
$prevEap = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
$smoke300 = (& powershell -NoProfile -File $runPath -Local -Yes -Steps '50,300' 2>&1 | Out-String)
$ErrorActionPreference = $prevEap
Check '-Steps 50,300 → 실행기가 50,200 으로 정규화해 기록·표시 (300 이 어디에도 안 남음)' ($smoke300 -match '정규화: 50,300 → 50,200' -and $smoke300 -match '단계 50,200 ' -and $smoke300 -notmatch '단계 50,300')

if ($madeEnv) { Remove-Item -LiteralPath $envPath -Force }
Remove-Item -Recurse -Force $tmp
if ($fails -gt 0) { Write-Host "실패 $fails 건"; exit 1 } else { Write-Host "모두 통과"; exit 0 }
