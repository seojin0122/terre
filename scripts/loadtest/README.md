# 부하 테스트 (S15P31C107-126)

실행: 저장소 루트에서 `powershell -File scripts/loadtest/run.ps1` (배포 서버, A → B, 동시 50·100·200명). 절차·중단 기준·복구는 [docs/09-load-test.md](../../docs/09-load-test.md).

| 파일 | 내용 |
|---|---|
| `a-tiles.js` | 시나리오 A. 로그인 없이 지도 열기(첫 화면 + 레이어 목록 + 타일 묶음) |
| `b-flow.js` | 시나리오 B. 로그인한 기업 담당자의 사업장 분석 흐름(조회 전용) |
| `setup-accounts.js` | B 용 테스트 계정 `loadtest-NN@example.com` 과 사업장 준비. 이미 있으면 건너뜀 |
| `lib.js` | 공통 설정(대상 주소, 단계, 200명 상한, 타일·육각형 칸 만들기) |
| `monitor.sh` | 서버에서 `docker stats`·DB 연결 수 기록 |
| `run.ps1` | 위를 순서대로 실행하고 서버 기록까지 모음. 결과는 `results/<시각>/`(커밋 안 함) |

자주 쓰는 옵션: `-Local`(로컬 http://localhost:8088), `-Scenario a|b`, `-Steps 50,100`, `-Hold 2m`, `-Yes`(시작 확인 생략), `-Live`(실시간 그래프 http://localhost:5665, 끝나면 탭을 닫아야 진행됨).
