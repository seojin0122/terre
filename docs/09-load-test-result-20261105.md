# 부하 테스트 사전 실측 (2026-11-05 점심 12:12~12:40) (20261105-1212)

> 이 문서는 `scripts/loadtest/report.py` 가 결과 폴더(`scripts/loadtest/results/20261105-1212`, 커밋 안 함)에서 만든 `report.md` 를 그대로 옮긴 것(Jira S15P31C107-152). 측정 도구·절차는 S15P31C107-126 브랜치의 `scripts/loadtest/`·`docs/09-load-test.md` 참고. 원자료(k6 그래프·CSV·로그)는 측정한 PC 에 있음.

> **⚠️ 이 결과는 서비스 전체가 아니라 "조회" 기능 두 흐름만 잰 것임.**
> 잰 것: 지도 열기(첫 화면·레이어 목록·벡터/지형 타일) · 로그인한 사용자의 사업장 분석 조회(목록·상세·주변 분석·육각형·지역 검색).
> **안 잰 것:** 서류 업로드·screening(PDF 분석·OCR·LLM 호출), 보고서 스냅샷 저장·Excel 내보내기, 쓰기 흐름(사업장 생성·수정·삭제, 회원가입), 토큰 갱신, 스파이크(급증)·장시간(소크)·A+B 동시 부하.
> 기능 비중으로 보면 약 35~40% 를 덮은 측정이며, 안 잰 쪽(특히 screening)은 메모리·외부 API 한도처럼 오늘과 다른 종류의 한계를 가질 수 있음. "서비스가 N명까지 버틴다" 는 결론으로 읽지 말 것. 후속은 6-2·6-3 절(BE 업무·미측정 범위, 담당·시점은 합의 전)과 Jira S15P31C107-152 에서 추적. -126 의 본 측정은 -156 재측정으로 이어짐.

## 0. 문제 목록 (심각도 순)

심각도: **5** 서비스 불가 · **4** 에러 발생 · **3** 기준 초과(느림) · **2** 경고 · **1** 영향 없음.
요청 수는 nginx 접근 로그(시나리오별 시간 창) 기준. **실패** = 4xx·5xx 응답, **끊김** = 클라이언트가 기다리다 먼저 끊은 요청(499, 대부분 60초 타임아웃).
**해결 열(둘째 열, 2026-11-05 15:20): 🟢 해결됨 · 🟡 고쳐서 커밋·QA 끝, 배포 전 · 🔴 미해결(BE 몫) · ↳ 다른 행이 해결되면 따라 해결됨.**

| 심각도 | 해결 | 부하 유형 (상세) | 요청 n건 중 실패 | 결과 | 실패한 API (구체) | 원인 | 책임 파트 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| **5** | 🔴 미해결 — BE (6-2) | **B-3. 주변 분석** — 로그인 사용자 50~200명이 사업장 주변 보호구역 조회 | **340건 중 실패 38 (11.2%) + 끊김 97 → 못 받은 응답 135건 (39.7%)** | 5명에서 이미 p95 11.7초(기준 3초), 50명부터 60초 타임아웃 | `GET /api/v1/sites/{id}/nearby` — 500 ×38 | 쿼리 자체가 무거움(인덱스·조회 범위) → DB 연결 1개를 수십 초 점유 → 연결 10개 전부 묶임(`HikariPool … waiting=189`) | **BE** — 1순위 |
| **4** | ↳ B-3 뒤 | **B-2. 사업장 목록·상세** | **795건 중 실패 93 (11.7%) + 끊김 50** | 5명 0.15~0.24초 → 50명 18~50초 | `GET /sites/{id}` 361건 중 500 ×57 (15.8%) / `GET /sites` 434건 중 500 ×22 + 503 ×14 (8.3%) | 쿼리는 가벼운데 B-3 이 연결을 다 잡아 30초 대기 후 실패. 503 은 핸들러가 잡은 것, 500 은 트랜잭션 시작 단계에서 못 잡고 샌 것 | B-3 해결로 소멸. 500 으로 새는 건 **BE** (핸들러에 트랜잭션 예외 추가) |
| **4** | 🟡 -153 (sgg·emd 는 DB 를 안 쓰게 됨, protected 는 그대로) | **B 안의 타일** — 분석 화면 지도(z=11) 타일 | **7,414건 중 실패 226 (3.0%) + 끊김 430** (DEM 2,423건은 실패 0, 끊김 67) | 로그인 없는 A 에서는 0건, B 에서만 503 | `GET /tiles/sgg` 503 ×96 (2,481건) · `/tiles/emd` 503 ×66 (2,443건) · `/tiles/protected` 503 ×64 (2,490건) | 타일 쿼리도 DB 연결이 필요한데 B-3 이 다 잡고 있음 | B-3 해결로 소멸 |
| **4** | ↳ B-3 뒤 | **B-4. 육각형 설정·평가** — ≤3000칸 | **325건 중 실패 6 (1.8%) + 끊김 22** | 5명 0.1초/1.0초 → 50명 32초 | `GET /sites/{id}/hex` 500 ×5 (169건) · `POST /sites/{id}/hex` 500 ×1 (156건) | B-3 과 같은 연결 부족 | B-3 해결로 소멸 |
| **4** | 🟡 -154 헬스체크 분리 / 풀 크기는 ↳ B-3 뒤 | **B 전체 (k6 기준)** — 단계별 합 | **50명 2,961건 중 83 (2.8%) · 100명 5,383건 중 143 (2.7%) · 200명 1,528건 중 158 (10.3%)** → 2분 만에 자동 중단 | 서버 안 죽음, 200명 뒤 79초 만에 회복 | 위 B-2·B-3·B-4·B 타일 합산 | B-3 연쇄 + 헬스체크의 DB 핑이 30초 걸려(`DataSource health check failed` ×5) unhealthy 직전까지 | 헬스체크 분리 **인프라**, 풀 크기(10) **BE+인프라** |
| **3** | 🟡 -153 타일 캐시 — sgg·emd·dem 만, 보호지역 제외(로컬 QA HIT) → 배포 검증·수치는 -156 | **A-3. 벡터 타일** (보호지역·시군구·읍면동) — 로그인 없이 화면당 12장, 줌 7~12, 캐시 없음 | **57,505건 중 실패 0** (끊김 953 = 단계 끝 정리) | 50명 5.5초 → 100명 9초 → 200명 15초. 처리량 초당 ~115건에서 고정 | 없음 (느리기만 함) | 타일을 요청마다 DB 에서 `ST_AsMVT` 로 새로 생성 → **DB CPU 373~398%**(4코어 전부). 서버 캐시 없음(-78 은 브라우저 ETag 만) | **인프라** (nginx proxy_cache) 또는 BE (타일 캐시) — 2순위 |
| **3** | ↳ A-3 뒤 | **A-2. 레이어 목록** — 지도 열 때 1회 | **678건 중 실패 0** | 50명 6.3초 → 200명 11.1초 | 없음 | 가벼운 조회지만 DB CPU 가 타일에 다 쓰여 줄 섬 | A-3 해결로 대부분 소멸. 남으면 BE 응답 캐시 |
| **3** | 🟡 -153 에 포함 | **A-4. 지형 타일 (DEM png)** | **21,690건 중 실패 0** (끊김 162) | 50명 0.5초 → 100명 3.3초 → 200명 10초 | 없음 | 자체는 가벼움. 같은 DB·backend 를 쓰니 뒤늦게 같이 밀림 | A-3 해결로 소멸 |
| **3** | ↳ B-3 뒤 | **B-5. 지역 검색·요약·수종** | **347건 중 실패 0** (끊김 66) | 5명 0.2초(요약만 1.6초) → 50명 9~20초 | 없음 | 연결 부족 + 요약 쿼리 약간 무거움 | B-3 뒤에도 느리면 **BE** |
| **2** | ↳ B-3 뒤 | **B-1. 로그인** — 계정 10개를 돌려 씀 | **366건 중 401 ×11, 실제 실패 1** (10건은 계정 준비 때 "로그인 → 없으면 가입" 순서라 정상) | 200명 때 체크 1/201 실패 | `POST /auth/login` 401 | DB 연결을 못 받은 순간에 걸림 | B-3 해결로 소멸 |
| **1** | 🟢 문제 없음 | **A-1. 지도 첫 화면** — `GET /` | **665건 중 실패 0** | 0.03초 | 없음 | nginx 가 정적 파일을 바로 줌 | — |
| **1** | 🟢 -155 테스트 데이터 정리 완료 | **회복** — 각 단계 뒤 정상 복귀까지 | 해당 없음 | 10~16초 (B 200명만 79초). 재시작·OOM 0 | — | 부하가 끝나면 쌓인 쿼리를 처리하고 바로 정상 | — (EC2 스펙은 당장 문제 아님) |

한 줄 요약: **A(지도 열기)는 실패 0건·느리기만(타일 캐시 없음 → 인프라/BE), B(사업장 분석)는 nearby 쿼리 하나가 DB 연결을 다 잡아 연쇄 실패(BE).** 해결 현황: 🟢 2 · 🟡 5 (-153·-154, 배포 전) · 🔴 1 (B-3, BE) · 나머지는 B-3·-153 뒤 따라옴. 자세한 조치 내용은 6-1.

**결론:** B 사업장 분석: 측정한 최소 단계인 5명부터 지연 기준 초과, 50명부터 오류 발생 / A 지도 열기: 여유 구간 없음, 50명부터 기준 초과 / 가장 먼저 포화된 컨테이너: db (CPU 최고 398%, 메모리 최고 57%)

## 1. 한눈에

| 시나리오 | 50명 | 100명 | 200명 |
|---|---|---|---|
| B 사업장 분석 | 🔴 2.8% | 🔴 2.7% | 🔴 10.3% |
| A 지도 열기 | 🔴 0.0% | 🔴 0.0% | 🔴 0.0% |

🟢 p95 가 기준의 70% 미만·에러율 1% 미만 / 🟡 기준 이내·에러율 10% 미만 / 🔴 기준 초과 또는 에러율 10% 이상 / ⚪ 앞 단계가 무너져 생략. 칸의 숫자는 에러율

## 2. 측정 조건

| 항목 | 값 |
|---|---|
| 대상 | http://k15c107.p.ssafy.io:8088 |
| 배포 이미지 | lab.ssafy.com:5050/s15-final/s15p31c107/backend:ae8358b0 |
| 시작(UTC) | 2026-11-05T03:12:34Z |
| 단계 | 50,100,200명, 단계마다 2m 유지, 순서 b,a |
| 한가할 때 layers 응답 | 154ms |
| 서버 | EC2 t3.xlarge (4 vCPU · 15GB), compose 5개, 메모리 상한 db 2g·backend 2g·screening 1g·redis 512m·web 256m |
| 실행 위치 | 내 PC 의 k6 (브라우저 캐시 없음 = 처음 연 사용자 기준) |

## 3. 단계별 p95 (ms)

### B 사업장 분석

| 단계 | 요청 수 | 초당 요청 | 에러율 | 타일·보호지역 (1000) | 사업장 목록 (1000) | 사업장 상세 (1000) | 주변 분석 (3000) | 육각형 설정 (1000) | 육각형 평가 (3000) | 지역 검색 (1000) | 지역 요약 (1000) | 종 목록 (1000) | 회복 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 🔴 데우기 5명 | 1,405 | 10.5 | 0.00% | 294 | 147 | 243 | **11667** | 115 | 1022 | 219 | **1571** | 213 | - |
| 🔴 50명 | 2,961 | 14.1 | 2.80% | **27199** | **18367** | **50125** | **60001** | **31825** | **31519** | **16853** | **20308** | **17910** | 16초 |
| 🔴 100명 | 5,383 | 25.6 | 2.66% | **28663** | **44625** | **57490** | **58150** | **20155** | **15517** | **18977** | **11790** | **9021** | 10초 |
| 🔴 200명 | 1,528 | 13.2 | 10.34% | **43178** | **45072** | **49709** | **49179** | **44994** | - | - | - | - | 79초 |

굵은 글씨 = 기준 초과. `-` = 그 단계에서 요청이 한 번도 안 감(자동 중단 등). 회복 = 부하가 끝난 뒤 layers 가 3번 연속 정상(한가할 때 ×3 이내)으로 돌아오기까지 걸린 시간

### A 지도 열기

| 단계 | 요청 수 | 초당 요청 | 에러율 | 첫 화면 (1000) | 레이어 목록 (1000) | 타일·보호지역 (1000) | 타일·시군구 (1000) | 타일·읍면동 (1000) | 타일·지형 (1000) | 회복 |
|---|---|---|---|---|---|---|---|---|---|---|
| 🟢 데우기 5명 | 7,954 | 62.6 | 0.00% | 24 | 386 | 504 | 257 | 251 | 72 | - |
| 🔴 50명 | 24,032 | 121.7 | 0.00% | 30 | **6343** | **5662** | **5482** | **5349** | 516 | 10초 |
| 🔴 100명 | 23,380 | 112.0 | 0.00% | 26 | **8165** | **9399** | **9216** | **9087** | **3339** | 10초 |
| 🔴 200명 | 24,028 | 114.4 | 0.00% | 25 | **11109** | **15476** | **15017** | **14406** | **10189** | 10초 |

굵은 글씨 = 기준 초과. `-` = 그 단계에서 요청이 한 번도 안 감(자동 중단 등). 회복 = 부하가 끝난 뒤 layers 가 3번 연속 정상(한가할 때 ×3 이내)으로 돌아오기까지 걸린 시간

## 4. 컨테이너 피크 (단계 동안 최고 CPU% / 메모리% — 메모리는 상한 대비)

| 단계 | db | backend | web | redis | screening | DB 연결 / 실행 중 / 잠금 대기 |
|---|---|---|---|---|---|---|
| B 데우기 | 271 / 27 | 108 / 34 | 3 / 2 | 5 / 1 | 22 / 6 | 15 / 10 / 0 |
| B 50명 | 371 / 39 | 83 / 35 | 5 / 4 | 6 / 1 | 56 / 6 | 18 / 18 / 0 |
| B 100명 | 398 / 51 | 241 / 39 | 7 / 6 | 5 / 2 | 56 / 6 | 18 / 18 / 0 |
| B 200명 | 398 / 57 | 213 / 39 | 4 / 7 | 6 / 1 | 42 / 5 | 19 / 19 / 0 |
| A 데우기 | 356 / 40 | 50 / 39 | 8 / 3 | 5 / 2 | 44 / 6 | 11 / 11 / 0 |
| A 50명 | 373 / 33 | 84 / 40 | 9 / 5 | 5 / 2 | 60 / 6 | 11 / 11 / 0 |
| A 100명 | 375 / 28 | 59 / 40 | 7 / 8 | 5 / 1 | 60 / 6 | 11 / 11 / 0 |
| A 200명 | 374 / 22 | 65 / 40 | 8 / 12 | 5 / 2 | 60 / 6 | 11 / 11 / 0 |

CPU% 는 docker stats 기준(코어 1개 = 100%, 서버 전체 400%). DB 연결은 pg_stat_activity 의 현재 DB 연결 수

### 4-2. 단계별 평균 CPU 와 크레딧 (t3 기준선 160% = 4 vCPU 의 40%)

| 단계 | 전체 CPU 평균 | db 평균 | 초당 요청 | 크레딧 |
|---|---|---|---|---|
| B 데우기 5명 | 148% | 128% | 10 | 안 깎임 ✅ |
| B 50명 | 236% | 217% | 14 | 깎임 (약 0.8크레딧/분) |
| B 100명 | 379% | 353% | 26 | 깎임 (약 2.2크레딧/분) |
| B 200명 | 391% | 362% | 13 | 깎임 (약 2.3크레딧/분) |
| A 데우기 5명 | 191% | 170% | 63 | 깎임 (약 0.3크레딧/분) |
| A 50명 | 380% | 341% | 122 | 깎임 (약 2.2크레딧/분) |
| A 100명 | 385% | 350% | 112 | 깎임 (약 2.3크레딧/분) |
| A 200명 | 385% | 349% | 114 | 깎임 (약 2.3크레딧/분) |

크레딧 1개 = CPU 1개를 1분 동안 100% 쓰는 양. 쉴 때 시간당 96개가 차고 최대 2,304개(24시간분)까지 쌓임. 잔액이 최대치 근처면 4 vCPU 를 꽉 쓰는 측정도 1시간에 144개(6%)만 쓰므로 1~3시간 측정은 낮에 해도 됨. 잔액·Unlimited 모드 여부는 AWS 콘솔 EC2 모니터링의 CPUCreditBalance 에서만 확인 가능

## 5. 상태 변화

| 항목 | 결과 |
|---|---|
| 재시작 횟수 / 메모리 초과 종료 | web-1 0회/false, backend-1 0회/false, screening-1 0회/false, redis-1 0회/false, db-1 0회/false |
| backend 오류 로그 줄 수 | 807 |
| B 50명 뒤 컨테이너 | runner-ttc9zgf1o-project-1456613-concurrent-1-fb2c3332527e9ce9-build=Up 8 minutes runner-ttc9zgf1o-project-1456613-concurrent-1-fb2c3332527e9ce9-redis-1=Up 8 minutes runner-ttc9zgf1o-project-1456613-concurrent-1-fb2c3332527e9ce9-postgis__postgis-0=Up 8 minutes web-1=Up About an hour backend-1=Up About an hour (healthy) screening-1=Up About an hour (healthy) redis-1=Up 6 days (healthy) db-1=Up 6 days (healthy) |
| B 100명 뒤 컨테이너 | web-1=Up About an hour backend-1=Up About an hour (healthy) screening-1=Up About an hour (healthy) redis-1=Up 6 days (healthy) db-1=Up 6 days (healthy) |
| B 200명 뒤 컨테이너 | web-1=Up About an hour backend-1=Up About an hour (healthy) screening-1=Up About an hour (healthy) redis-1=Up 6 days (healthy) db-1=Up 6 days (healthy) |
| A 50명 뒤 컨테이너 | web-1=Up About an hour backend-1=Up About an hour (healthy) screening-1=Up About an hour (healthy) redis-1=Up 6 days (healthy) db-1=Up 6 days (healthy) |
| A 100명 뒤 컨테이너 | web-1=Up About an hour backend-1=Up About an hour (healthy) screening-1=Up About an hour (healthy) redis-1=Up 6 days (healthy) db-1=Up 6 days (healthy) |
| A 200명 뒤 컨테이너 | web-1=Up 2 hours backend-1=Up 2 hours (healthy) screening-1=Up 2 hours (healthy) redis-1=Up 6 days (healthy) db-1=Up 6 days (healthy) |

## 6. 판정과 도입안 (사람이 채움)

- **시연 목표(동시 50명) 충족 여부: ✗** — A 50명 타일 p95 5.5초(기준 1초), B 50명 에러 2.8%·모든 API 17~60초. 5명까지만 기준 안(B 의 nearby 11.7초·지역 요약 1.6초는 5명에서도 초과)
- **병목 컨테이너와 근거: db** — CPU 최고 398%(4코어 전부), 평균 341~362%(50명 이상), 연결 18~19개 전부 active, `HikariPool waiting=189`. backend 는 CPU 241%·메모리 39% 로 여유
- **예상과 맞았는지:** "DB 연결 풀 10개가 막힌다" 는 맞았으나 뿌리는 **DB CPU 포화**(풀을 키워도 해결 안 됨). "EC2 다운 가능성 낮음" 적중(재시작·OOM 0, 회복 10~79초). t3 크레딧은 30분 측정에선 영향 없음(4-2절)

| 우선순위 | 도입안 | 근거(위 표의 수치) | Jira |
|---|---|---|---|
| 1 | 지도 타일 nginx 서버 캐시 | A 50~200명 타일 5.5~15초, DB CPU 373~398%, 요청의 99% 가 타일. 서버 캐시 없음 | S15P31C107-153 (🟡 커밋·QA 끝) |
| 2 | nearby 쿼리 개선 (BE) | 5명에서 p95 11.7초, 340건 중 135건 못 받음, B 실패 전부의 출발점 | BE 에 전달 (6-2) |
| 3 | 도커 헬스체크를 DB 상태와 분리 | `DataSource health check failed` ×5, unhealthy 직전 | S15P31C107-154 (🟡 커밋·QA 끝) |
| 4 | DB 연결 풀 10 → 조정, DB 메모리 설정 | `waiting=189`, shared_buffers 128MB — 1·2 뒤에 효과 | 1·2 적용 뒤 재측정(S15P31C107-156)으로 판단 |

### 6-1. 인프라가 맡을 해결 항목 (오늘 결과 ↔ 설정 확인 결과)

| # | 오늘 나온 문제 (근거) | 지금 설정 | 해결 방법 | 바꿀 곳 | 기대 효과 | 확인 방법 |
|---|---|---|---|---|---|---|
| 1 | **타일을 요청마다 DB 에서 새로 만듦** — A 50명부터 타일 p95 5.5초, DB CPU 373~398%, 처리량 초당 ~115건에 고정 | `frontend/nginx.conf` 의 `/api/` 가 `proxy_cache off`. backend 는 타일에 `Cache-Control: no-cache, public` + ETag → 재검증도 DB 에서 타일을 다시 만들어야 답함 | **nginx 에 타일 전용 캐시 location 추가.** `location ~ ^/api/v1/tiles/` 에 `proxy_cache tiles; proxy_cache_valid 200 1h; proxy_ignore_headers Cache-Control; proxy_cache_key $uri$is_args$args; proxy_cache_lock on; proxy_cache_use_stale updating;`. **보호지역(protected)은 제외** — backend 가 no-store 를 붙이고 비공개 전환 시 옛 revision 주소로도 즉시 빠져야 하는데, 캐시하면 옛 주소로 TTL 동안 재노출됨(!133 리뷰에서 재현). 캐시는 행정경계(sgg·emd)·지형(dem)만. `?v=revision` 은 새 주소를 새로 받게 할 뿐 옛 주소의 캐시를 지우지 않음 | `frontend/nginx.conf` + 캐시 볼륨(compose) | 타일 요청의 약 2/3(sgg·emd·dem)가 2번째부터 DB 를 안 거침. 보호지역은 그대로 DB 생성(수치는 재측정으로) | `run.ps1 -Order a` 로 A 만 재측정, 4절 DB CPU 와 3절 타일 p95 전후 비교 → **-153 커밋됨. 로컬 QA: sgg·emd·dem HIT 0.8ms, protected 비캐시·no-store 전달 확인(0절). 배포 검증·개선 후 실측은 아직** |
| 2 | **헬스체크가 DB 에 묶여 unhealthy 직전** — `DataSource health check failed` ×5, `took 30006ms` ×18 | compose healthcheck 가 `/actuator/health` 호출 → DB 핑 포함. DB 연결 못 받으면 30초, 4번 연속이면 unhealthy | **준비 상태만 보는 주소로 변경**: `/actuator/health/readiness`, 본문 `"UP"` 일 때만 통과. Spring Boot 는 probe 가 기본 활성화라 BE yml 수정 없음(운영에서 두 주소 응답 확인) | `docker-compose.yml` healthcheck 한 줄 | 부하 때 backend 가 괜히 unhealthy·재시작되는 일 방지. "DB 가 바쁨" 과 "backend 죽음" 구분 가능 | B 50명 재측정 때 backend 로그에 `health check failed` 없음 → **-154 커밋됨, QA UP 8ms (0절)** |
| 3 | **측정 중 GitLab 파이프라인이 같은 서버에서 돌았음** — 12:10~12:17 Runner 컨테이너 4개(build ×2 동시) | Runner 가 `concurrent-0`·`concurrent-1` 두 job 동시 실행, CPU 제한 없음 | **Runner 동시 실행 1로 제한**: `/etc/gitlab-runner/config.toml` `concurrent = 1`. docker executor 에 `cpus = "2"` 로 빌드가 서비스 CPU 절반 이상 못 가져가게 | 서버 `/etc/gitlab-runner/config.toml` + `docs/02` | MR 이 겹쳐도 빌드가 서비스를 덜 밀어냄. 다음 측정 결과 오염 방지 | `docker ps` 에 runner 컨테이너 2세트 이상 안 뜸 |
| 4 | **DB 가 기본 메모리 설정** — DB CPU 가 병목인데 `shared_buffers` 기본 128MB | compose db 서비스에 `command` 없음 → 상한 2g 중 128MB 만 캐시 | **상한에 맞춘 설정**: `command: postgres -c shared_buffers=512MB -c effective_cache_size=1536MB -c work_mem=16MB` | `docker-compose.yml` db.command (DB 재시작 필요 → 사람 없는 시간) | 공간 쿼리의 디스크 읽기 감소 → 쿼리당 시간 단축 → 연결 점유 시간 단축 | B 5명 재측정 때 nearby p95(오늘 11.7초) 비교 |
| 5 | **DB 연결 풀 10개 고정** — `HikariPool … total=10, active=10, waiting=189` ×215 | backend yml 에 hikari 설정 없음 → 기본 10. 환경변수 없음 | **환경변수로 빼기**: compose `DB_POOL_SIZE: ${DB_POOL_SIZE:-10}`, BE yml `hikari.maximum-pool-size: ${DB_POOL_SIZE:10}`(BE 협의). 값은 **1·4번과 nearby 개선 뒤** 20 정도로. 지금 올리면 DB CPU 만 더 과열 | `docker-compose.yml` + `.env` + BE yml 한 줄 | 느린 쿼리가 줄어든 뒤 동시 처리 폭 확대 | B 50명 재측정 때 `Connection is not available` 건수 |
| 6 | **nginx 가 큰 응답을 임시 파일에 씀** — DEM png 에서 `upstream response is buffered to a temporary file` 경고 | `proxy_buffers` 기본값(8×4k) | `proxy_buffers 16 64k; proxy_buffer_size 64k;` | `frontend/nginx.conf` | 디스크 쓰기 없이 메모리로 전달(작은 개선) | nginx 로그에 경고 사라짐 |
| 7 | **평소 상태를 볼 수단이 없음** — 측정 때만 `monitor.sh`. nginx 로그에 응답 시간 없음 | 상시 관찰 없음 | ① nginx `log_format` 에 `$request_time $upstream_response_time` 추가 ② AWS 콘솔 `CPUCreditBalance` 확인 가능 여부 확인 ③ 디스크 사용량 알림(cron) | `frontend/nginx.conf`, 서버 cron | 다음 문제를 측정일이 아니라 평소에 알아챔 | — |
| 8 | **테스트 데이터가 운영 DB 에 남음** — `loadtest-01~10@example.com`, 사업장 10개 | — | 그 10개만 삭제, 서버 `~/loadtest/` 정리 | 운영 DB, 서버 홈 | 운영 데이터 깨끗하게 | 계정 목록에 `loadtest-` 0건 → **✅ -155 완료, 잔존 0건 (0절)** |

순서: 1 → 2 → 3 은 설정만 바꾸고 위험이 낮아 바로 가능. 4 는 DB 재시작이 필요. 5 는 BE 의 nearby 개선 뒤.
"꼭 해야 하는 것" 으로 고른 건 1·2·8 과 재측정(-156). 3·4·5·6·7 은 보류(3 은 재측정을 파이프라인 없는 시간에 하면 대신됨, 4·6 은 BE nearby 개선 뒤, 5·7 은 편의).

### 6-2. BE 로 넘길 것 (인프라 책임 아님)

| 문제 | 근거 | 책임 | 후속 업무 |
|---|---|---|---|
| `GET /sites/{id}/nearby` 쿼리가 5명에서 p95 11.7초 — 모든 B 실패의 출발점 | 3절 B 데우기, 7-2 nearby 340건 중 135건 못 받음 | BE (쿼리·인덱스·조회 범위) | **번호 미정 — BE 담당 합의 뒤 생성**, S15P31C107-152 에 연결 예정 |
| 같은 DB 연결 실패가 503(GlobalExceptionHandler)과 500(`CannotCreateTransactionException`, 스택 트레이스)으로 갈림 | 7-2·7-3 | BE (핸들러에 `TransactionException` 추가) | **번호 미정 — 위 업무에 포함할지 BE 와 합의** |
| 6-1 의 5번(DB 풀 환경변수)에 필요한 `application.yml` 한 줄 | — | BE 와 같이 올림 | nearby 개선 뒤, 번호 미정 |

### 6-3. 미측정 범위의 후속 (담당·시점은 합의 전 — 확정값 아님)

| 대상 | 담당 | 관련 기존 QA·업무 | 실행 조건·시점 | 결과 기록 위치 |
|---|---|---|---|---|
| 조회 흐름 A·B 재측정 (캐시·헬스체크 적용 뒤, 같은 스크립트) | 인프라(박한수) | S15P31C107-156, S15P31C107-99(화면·API 성능 QA, 서진) | -153·-154 배포 뒤, 파이프라인 없는 시간 | docs/09 결과 절 전후표 |
| 서류 업로드·screening (PDF 분석·OCR·LLM) | **확정 필요** (인프라 측정 + AI/BE 협의) | 없음 | 동시 1~3건 소규모로. 외부 API 한도·screening 메모리(1g) 관찰 | 새 결과 폴더 + docs/09 |
| 보고서 스냅샷 저장·Excel 내보내기 | **확정 필요** (BE·인프라) | S15P31C107-71(기능), 없음(부하) | 쓰기 트랜잭션이라 테스트 DB 또는 정리 계획 있을 때만 | 같은 곳 |
| 쓰기 흐름 (사업장 생성·수정·삭제, 가입) | **확정 필요** | 없음 | 위와 같음 | 같은 곳 |
| 스파이크(0→150명 급증) | 인프라 | -126 설명의 "시간 남으면 스파이크 1회" | 스크립트 미작성. A 시나리오로 5분 | 같은 곳 |
| A+B 동시 부하·장시간(소크) | 인프라 | 없음 | 크레딧 잔액 확인 뒤(4-2절), 사람 없는 시간 | 같은 곳 |

-126 설명의 "11/12 본 측정 창" 은 **-156 재측정**으로 수행한다(같은 A/B 조회 흐름, 캐시·헬스체크 적용 뒤 전후 비교). 위 표의 미측정 범위는 -156 에 포함되지 않으며, 담당·시점이 합의되면 별도 업무로 만든다. -152 는 그 업무 생성·연결까지 남겨 둔다.

## 7. 에러 상세

### 7-1. 단계별 집계

| 단계 | 실패 요청(k6) | 이름별 실패율 | 체크 실패 | k6 타임아웃·연결 오류 | backend WARN / ERROR 줄 | 가장 많은 backend 메시지 |
|---|---|---|---|---|---|---|
| B 데우기 5명 | 0 / 1,405 (0.00%) | - | 0 / 230 | - | 0 / 0 | - |
| B 50명 | 83 / 2,961 (2.80%) | - | 39 / 458 | Get /api/v1/sites/N/nearby request timeout 11건 | 81 / 7 | 저장소 접근 실패 (65건) |
| B 100명 | 143 / 5,383 (2.66%) | - | 86 / 783 | Get /api/v1/sites/N/nearby request timeout 3건, Get /api/v1/sites request timeout 1건 | 165 / 35 | 저장소 접근 실패 (105건) |
| B 200명 | 158 / 1,528 (10.34%) | - | 97 / 639 | Get /api/v1/sites request timeout 2건, Get /api/v1/sites/N request timeout 2건, Get /api/v1/sites/N/nearby request timeout 1건 | 174 / 89 | HikariPool-1 - Connection is not available, request timed ou (97건) |
| A 데우기 5명 | 0 / 7,954 (0.00%) | - | 0 / 295 | - | 0 / 0 | - |
| A 50명 | 0 / 24,032 (0.00%) | - | 0 / 894 | - | 0 / 0 | - |
| A 100명 | 0 / 23,380 (0.00%) | - | 0 / 909 | - | 0 / 0 | - |
| A 200명 | 0 / 24,028 (0.00%) | - | 0 / 911 | - | 1 / 0 | Health contributor org.springframework.boot.jdbc.health.Data (1건) |

실패 요청 = k6 가 센 http_req_failed(4xx·5xx·타임아웃·연결 오류). 이름별 실패율은 lib.js thresholds() 가 넣는 `http_req_failed{name}` 이 있을 때만 채워짐. 체크 실패 = 스크립트의 check() 가 틀린 횟수(로그인·응답 모양). backend 줄 수는 그 단계 시간 창(UTC) 안의 WARN/ERROR 로그

### 7-2. API 별 실패 응답 (nginx 접근 로그, 전체 측정 시간)

| API | 전체 요청 | 실패(4xx·5xx) | 실패율 | 상태 코드별 | 끊김(499) |
|---|---|---|---|---|---|
| `GET /api/v1/tiles/sgg/N/N/N.mvt` | 24,263 | 96 | 0.4% | 503 96 | 488 |
| `GET /api/v1/tiles/emd/N/N/N.mvt` | 16,347 | 66 | 0.4% | 503 66 | 426 |
| `GET /api/v1/tiles/protected/N/N/N.mvt` | 24,309 | 64 | 0.3% | 503 64 | 469 |
| `GET /api/v1/sites/N` | 361 | 57 | 15.8% | 500 57 | 23 |
| `GET /api/v1/sites/N/nearby` | 340 | 38 | 11.2% | 500 38 | 97 |
| `GET /api/v1/sites` | 434 | 36 | 8.3% | 500 22, 503 14 | 27 |
| `POST /api/v1/auth/login` | 366 | 11 | 3.0% | 401 11 | 0 |
| `GET /api/v1/sites/N/hex` | 169 | 5 | 3.0% | 500 5 | 8 |
| `POST /api/v1/sites/N/hex` | 156 | 1 | 0.6% | 500 1 | 14 |
| `GET /api/v1/tiles/dem/N/N/N.png` | 24,113 | 0 | 0.0% | - | 229 |
| `GET /api/v1/regions/N` | 121 | 0 | 0.0% | - | 36 |
| `GET /api/v1/regions/species` | 85 | 0 | 0.0% | - | 19 |
| `GET /api/v1/regions` | 141 | 0 | 0.0% | - | 11 |
| `GET /api/v1/layers` | 700 | 0 | 0.0% | - | 3 |

| 코드 | 뜻 |
|---|---|
| 401 | 인증 실패(테스트 계정 준비 때 '로그인 → 없으면 가입' 순서라 처음 10건은 정상) |
| 499 | 클라이언트가 먼저 끊음(k6 60초 타임아웃·단계 끝 정리). 서버 잘못 아님 |
| 500 | 서버 내부 오류(트랜잭션 시작에 DB 연결 못 받음 등) |
| 503 | 저장소 접근 실패 — GlobalExceptionHandler 가 DB 연결 실패를 503 으로 답함 |

499 는 k6 의 실패 집계에 타임아웃으로만 일부 들어가고, 단계가 끝나며 끊긴 요청은 들어가지 않음. 전체 요청에는 setup·회복 측정 요청도 포함

### 7-3. backend 메시지 종류별 (전체 측정 시간)

| 건수 | 수준 | 메시지 | 처음 나온 때(UTC) | 뜻 |
|---|---|---|---|---|
| 358 | WARN | `저장소 접근 실패` | 03:16:13 (B 50명) | 위 DB 연결 실패를 GlobalExceptionHandler 가 받아 503 으로 돌려준 기록(같은 사건) |
| 215 | WARN | `HikariPool-1 - Connection is not available, request timed out after Nms (total=N, active=N, idle=N, waiting=N)` | 03:16:24 (B 50명) | DB 연결 풀(10개)이 다 쓰여 30초 기다리다 포기 → 그 요청은 503 또는 500 응답 |
| 126 | ERROR | `Servlet.service() for servlet [dispatcherServlet] in context with path [] threw exception` | 03:16:43 (B 50명) | 요청 처리 중 예외(대부분 위 DB 연결 실패의 스택) → 500 |
| 71 | ERROR | `Servlet.service() for servlet [dispatcherServlet] in context with path [] threw exception [org.springframework.transaction.CannotCreateTrans` | 03:16:24 (B 50명) | 요청 처리 중 예외(대부분 위 DB 연결 실패의 스택) → 500 |
| 18 | WARN | `Health contributor org.springframework.boot.jdbc.health.DataSourceHealthIndicator (db) took Nms to respond` | 03:16:46 (B 50명) | docker 헬스체크의 DB 핑까지 느려짐(수 초). 연속 실패하면 unhealthy |
| 14 | WARN | `Ignoring exception, response committed already: org.springframework.http.converter.HttpMessageNotWritableException: Could not write JSON: Se` | 03:18:08 (B 50명) | 응답을 쓰기 전에 클라이언트가 끊음(k6 60초 타임아웃·브라우저 취소) |
| 5 | WARN | `DataSource health check failed` | 03:16:46 (B 50명) | 헬스체크가 DB 연결을 못 받아 실패. 3번 연속이면 컨테이너가 unhealthy 로 표시됨 |

### 7-4. 분 단위 타임라인 (backend WARN+ERROR 수, 에러가 있던 분만)

| 분(UTC) | 단계 | 건수 | 막대 |
|---|---|---|---|
| 03:16 | B 50명 | 23 | ████ |
| 03:17 | B 50명 | 61 | ████████████ |
| 03:18 | B 50명 | 4 | █ |
| 03:19 | B 100명 | 2 | █ |
| 03:20 | B 100명 | 134 | ██████████████████████████ |
| 03:21 | B 100명 | 53 | ██████████ |
| 03:22 | 회복·사이 | 11 | ██ |
| 03:23 | B 200명 | 34 | ██████ |
| 03:24 | B 200명 | 359 | ████████████████████████████████████████ |
| 03:25 | 회복·사이 | 125 | █████████████████████████ |
| 03:35 | A 200명 | 1 | █ |

### 7-5. 원문 보기

`backend-errors.txt` 에 전체 줄이 있음(시각은 서버 시간 KST). 찾는 법:

```
rg 'Connection is not available' backend-errors.txt        # 종류로
rg '^2026-..-..T12:2[2-4]' backend-errors.txt               # 시간(KST)으로
rg 'ERROR' backend-errors.txt | head                        # ERROR 만
```

종류별 원문 한 줄씩:

```
2026-11-05T12:16:13.557+09:00  WARN 1 --- [terre-backend] [io-8080-exec-81] k.t.g.exception.GlobalExceptionHandler   : 저장소 접근 실패
2026-11-05T12:16:24.528+09:00  WARN 1 --- [terre-backend] [io-8080-exec-94] org.hibernate.orm.jdbc.error             : HikariPool-1 - Connection is not available, request timed out after 30001ms (total=10, active=10, idl
2026-11-05T12:16:43.458+09:00 ERROR 1 --- [terre-backend] [io-8080-exec-44] o.a.c.c.C.[.[.[/].[dispatcherServlet]    : Servlet.service() for servlet [dispatcherServlet] in context with path [] threw exception
2026-11-05T12:16:24.534+09:00 ERROR 1 --- [terre-backend] [io-8080-exec-94] o.a.c.c.C.[.[.[/].[dispatcherServlet]    : Servlet.service() for servlet [dispatcherServlet] in context with path [] threw exception [Request pr
2026-11-05T12:16:46.490+09:00  WARN 1 --- [terre-backend] [o-8080-exec-118] o.s.b.h.a.e.HealthEndpointSupport        : Health contributor org.springframework.boot.jdbc.health.DataSourceHealthIndicator (db) took 30006ms t
2026-11-05T12:18:08.219+09:00  WARN 1 --- [terre-backend] [io-8080-exec-61] .w.s.m.s.DefaultHandlerExceptionResolver : Ignoring exception, response committed already: org.springframework.http.converter.HttpMessageNotWrit
2026-11-05T12:16:46.483+09:00  WARN 1 --- [terre-backend] [o-8080-exec-118] o.s.b.j.h.DataSourceHealthIndicator      : DataSource health check failed
```

원자료: 단계별 `<시나리오>-<단계>-report.html`(k6 그래프), `*-summary.json`, `*-k6.err.log`(k6 쪽 실패), `stats.csv`, `db.csv`, `recovery-probes.csv`, `backend-errors.txt`, `nginx-status.txt`·`nginx-total.txt`(API 별 상태 코드)
