# 부하 테스트 (S15P31C107-126)

실행: 저장소 루트에서 `powershell -File scripts/loadtest/run.ps1` (배포 서버, B → A, 동시 50·100·200명을 단계마다 따로, 유지 2분). 절차·중단 기준·복구·보고서 양식은 [docs/09-load-test.md](../../docs/09-load-test.md).

| 파일 | 내용 |
|---|---|
| `a-tiles.js` | 시나리오 A. 로그인 없이 지도 열기(첫 화면 + 레이어 목록 + 타일 묶음) |
| `b-flow.js` | 시나리오 B. 로그인한 기업 담당자의 사업장 분석 흐름(조회 전용) |
| `setup-accounts.js` | B 용 테스트 계정 `loadtest-NN@example.com` 과 사업장 준비. 이미 있으면 건너뜀 |
| `lib.js` | 공통 설정(대상 주소, 단계, 200명 상한, 타일·육각형 칸 만들기) |
| `monitor.sh` | 서버에서 `docker stats`·DB 연결 수 기록(UTC) |
| `run.ps1` | 위를 순서대로 실행: 단계별 k6 → 회복 시간 측정 → 건너뛰기·중단 판단 → 서버 기록 수거 → `report.py`. 결과는 `results/<시각>/`(커밋 안 함) |
| `run-lib.ps1` | `run.ps1` 의 판정 함수: 단계 결과 읽기(무효 판정)·다음 행동 결정. 서버 없이 검사할 수 있게 분리 |
| `report.py` | 결과 폴더 → `report.md` (결론 한 줄, 신호등, 단계별 p95, 컨테이너 피크, 상태 변화, 에러 상세). 무효·불완전 단계는 ⚪ 로 표시하고 결론에서 뺌 |
| `tests/` | 실패 경로 회귀: `run-lib.test.ps1`(판정 함수), `setup-accounts.test.ps1` + `setup-stub.py`(계정 준비 실패 시 k6 가 0 이 아닌 코드로 끝나는지). 보고서 판정은 `scripts/tests/test_loadtest_report.py`(CI 의 scripts-test 가 돌림) |

자주 쓰는 옵션: `-Local`(로컬 http://localhost:8088), `-Order a,b`(실행 순서), `-Steps 50,100`, `-Hold 3m`(본 측정), `-SkipAt 0.05`(이 에러율 이상이면 다음 단계 생략), `-Yes`(시작 확인 생략), `-Live`(실시간 그래프 http://localhost:5665, 단계가 끝나면 탭을 닫아야 진행됨).

실패 처리(!138 리뷰 반영): ① 계정 준비가 하나라도 실패하면 k6 가 99(또는 비밀번호 없음 107)로 끝나 본 측정이 시작되지 않음 ② 데우기(5명)도 본 단계와 같은 판정 — 회복 안 됨·컨테이너 이상이면 전체 중단, 에러율이 생략 기준 이상이면 더 큰 단계로 안 올라감 ③ summary 파일 없음·손상·요청 0건·k6 설정 오류는 "측정 무효" 로 기록(`steps.csv` 의 `valid`,`reason`)하고 전체 중단 ④ 보고서는 기능 체크 실패율과 필수 경로 수행 여부까지 봐서, 빈 응답 200 만 빨리 받은 결과를 "여유" 로 판정하지 않음 ⑤ 단계마다 컨테이너 ID·재시작 횟수를 시작 전과 비교해, 회복 대기 중 다시 뜬 재시작도 잡아 전체 중단 ⑥ "N명부터 기준 초과" 는 색이 아니라 실제 위반(에러율 ≥1% 등)으로 계산.

회귀 검사(로컬): `powershell -File scripts/loadtest/tests/run-lib.test.ps1`, `powershell -File scripts/loadtest/tests/setup-accounts.test.ps1`(k6·python 필요), `python -m pytest scripts/tests/test_loadtest_report.py --noconftest`.
