# 시스템 아키텍처

![Terre 시스템 아키텍처](terre-architecture.png)

그림의 이름표는 세 가지예요.

- **파란 실선 · 확정:** 기능명세(2026-10-14)에 있는 기능이에요.
- **보라 점선 · 구현 제안:** 팀이 제안하는 구현 방법이에요. 의견을 받아 바꿀 수 있어요.
- **회색 점선 · 미정:** 회사와 정해야 하는 것이에요.

## 구성

| 부분 | 하는 일 |
|---|---|
| 화면 (React · TypeScript · MapLibre · h3-js) | 지도 → 진단 → 액션 → 보고서 화면, 사업장 둘레 3D 지도(보호지역까지 거리). 배경 지도는 OpenStreetMap |
| Nginx | 화면 파일을 내보내고 `/api` 요청을 서버로 넘김. 지도 · 고도 타일을 Nginx 에서 바로 내보내는 것은 제안 |
| 서버 (Spring Boot) | API, 로그인 · 권한, 회사 대조표 기준의 진단 판정, 보고서 PDF · Excel |
| DB (PostgreSQL · PostGIS) | 사업장 · 진단 · 근거 · 대조표, 보호지역 레이어 · 종 관측 기록. 거리 · 면적 같은 공간 계산 |
| 파일 분석 (FastAPI) | 컨설턴트가 올린 문서에서 종명 후보 찾기(규칙). AI(LLM) 사용은 미정 |
| 데이터 적재 스크립트 (Python · GDAL) | 받아 둔 공공 데이터를 DB 와 타일로 넣음. 보호지역 레이어는 관리자가 등록 · 공개한 뒤 서비스에 써요(기능명세 33행) |
| GitLab · Jira | 코드 관리, CI/CD 배포, 작업 관리 |

공공 데이터는 국토교통부(보호지역, 브이월드 제공), 국립공원공단, 국립생물자원관, 통계청 SGIS(행정경계), Copernicus DEM(고도), GBIF(종 관측 기록)에서 받고, 보호종 사진은 위키미디어 공용에서 받아요. 화면과 보고서에 출처 · 라이선스를 표시해요.

## 회사와 정해야 할 것 (회색 이름표)

- 운영 서버
- 지도 · 고도 타일 호스팅과 도메인
- 파일 저장소 · 백업 (예: Amazon S3)
- 브이월드 운영 키
- AI(LLM) 사용 여부와 제공자. 지금은 규칙만 써요

구조나 이름표에 대한 의견은 이 저장소의 MR 댓글이나 Mattermost 로 주세요.

## English summary

This is the Terre system architecture, shared for feedback.

**Legend**
- **Solid blue:** confirmed in the feature specification (2026-10-14).
- **Dashed purple:** the team's implementation proposal, open to change.
- **Dashed grey:** to be decided with the company.

**Components**
- **Web client:** React, TypeScript, MapLibre and h3-js. The flow is map → diagnosis → action → report, with a 3D map of distance to protected areas around each site, on an OpenStreetMap base map.
- **Nginx:** serves the web app and forwards `/api` to the backend. Serving map and elevation tiles directly from Nginx is a proposal.
- **Backend (Spring Boot):** API, sign-in and roles, diagnosis rules based on the company's mapping tables, and PDF / Excel reports.
- **Database (PostgreSQL + PostGIS):** sites, diagnoses, evidence, mapping tables, protected-area layers and species observation records, plus spatial calculations such as distance and area.
- **Document screening (FastAPI):** finds species-name candidates in documents uploaded by consultants, using rules. Whether to use an LLM is undecided.
- **Data loading scripts (Python + GDAL):** load downloaded public data into the database and tiles. Protected-area layers go live only after an administrator registers and publishes them.
- **GitLab and Jira:** source control, CI/CD deployment and task tracking.

**Open decisions:** production server; tile hosting and domain; file storage and backups (e.g. Amazon S3); a production VWorld API key; whether to use an LLM and which provider (rules only for now).

Please leave comments on the merge request or in Mattermost.
