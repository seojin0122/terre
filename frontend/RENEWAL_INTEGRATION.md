# 리뉴얼 화면 연결

- 화면 기준: `terre-remodel`의 `69921fc0621b62ebd67c9b2f7de9bae0dc7e7ff5`.
- 진입은 `src/renewal/RenewalApp.tsx`이며 기존 팀 화면·API·검사 코드는 남겨 둔다.
- 업무 API는 `/api/v1/renewal`의 호환 계약을 사용한다. 로그인·가입·로그아웃·재발급은 기존 `/api/v1/auth`를 사용하여 재발급 쿠키의 Path와 기존 인증 정책을 유지한다.
- 벡터·고도 타일은 같은 데이터를 제공하는 기존 `/api/v1/tiles/*`를 사용한다. 기존 nginx의 시군구·읍면동·DEM 캐시와 보호지역 no-store 정책, 만료 쿠키 예외를 그대로 유지한다.
- 로그인·가입 후 `/api/v1/renewal/me`로 역할, 공시 기준, 이용 범위를 조회한다.
- 신규 문서 분석은 **사업장 문서(`/materials`) → 문서(`/materials/:id`) → 분석(`/analyses/:id`) → 원문 대조·근거 저장** 흐름으로 연결한다. 등록이나 조회만으로 분석을 요청하지 않는다.
- 옛 `VITE_DOCUMENT_ANALYSIS=server/fixture` 값은 현재 보고서 문서 입구를 바꾸지 않는다. `/report?view=documents`도 실제 사업장 문서 흐름으로 안내한다. 합성 분석 결과를 실제 결과처럼 표시하거나 옛 `/screenings` 경로로 신규 자료 번호를 보내지 않는다.
- 이전 팀의 근거 첨부·분석 이력은 자료 목록 아래 **기존 근거 파일**에서 별도로 연다. 원본 다운로드와 `PdfAnalysisPanel`은 기존 native API와 기존 파일 번호를 사용한다. 신규 자료 번호와 혼용하지 않는다.
- 관리자 ISIC5 연계, 공시 기준, 서비스 설정과 관리자 프로젝트 접근은 기존 팀 화면·정책을 유지한다.
- 개발 서버만 별도 백엔드가 필요하면 `VITE_API_PROXY_TARGET`을 지정할 수 있다. 기본값은 `http://localhost:8080`이다. 운영 라우팅은 기존 nginx 설정을 따른다.

## 검사

`npm run typecheck`, `npm run lint`, `npm run build`, `npm test`를 사용한다. `test:renewal`은 업무·인증 경로, 재발급, 파일 다운로드, 선택 PDF 전달, 문서 입구의 역할과 사업장 범위를 검사한다. 이 검사는 실제 서버·외부 모델 호출의 성공을 대신하지 않는다.
