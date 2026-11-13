# 관리자 고객 조회와 계정 관리

S15P31C107-109의 이번 변경은 기업 추가 요청 1-1~1-3에 한정한다.

## 제공하는 기능

- 관리자가 고객 업무 메뉴와 운영 관리 메뉴를 한 계정에서 사용한다.
- 고객사를 선택해 해당 기업의 사업장·지도·진단·액션·보고서를 확인한다.
- 고객사 전환 시 이전 기업의 사업장·진단·활동·보고서 선택을 지운다.
- 기존 계정 관리 화면에서 역할·가입 승인·정지, 기업 계약·플랜을 관리한다.
- 본인 관리자 권한 회수와 정지를 막고, 동시 권한 회수 중에도 활성 관리자가 남도록 처리한다.
- 소속 기업이 없는 계정을 기업 담당자로 변경하는 요청을 거절한다.

고객사 선택은 조회 대상만 바꾼다. 로그인 계정의 역할·소속을 변경하거나 기업 담당자로 가장하지 않는다. 기업 담당자의 입력 권한과 관리자의 조회 권한을 구분한다. 기존 컨설턴트 업무 권한은 유지한다.

## 이번 변경에서 제외한 범위

문서 AI 위치 변경, 사업장 기본자료와 공시 자동 입력, 컨설턴트 자료 업로드 확대, 신규 OCR·가림·이미지 처리, 위성지도와 보호종 등급 변경은 포함하지 않는다. 기존 develop의 자료·AI 기능은 유지한다. 새 테이블이나 DB 마이그레이션은 필요하지 않다.

## 확인 순서

1. 로컬 관리자 계정으로 로그인해 고객 업무와 운영 관리 메뉴를 확인한다.
2. 고객사 A를 선택해 지도·진단·액션·보고서로 이동한다. 다른 고객사 B로 전환해 A의 사업장과 결과가 남지 않는지 확인한다.
3. 고객사 URL에 다른 기업의 사업장을 지정해도 선택한 고객사 자료로 섞이지 않는지 확인한다.
4. 계정 관리에서 본인 역할·정지 변경이 차단되는지 확인한다. 역할·가입·정지 변경 시험은 격리 시험 계정에만 수행한다.
5. 관리자 전용 단위·동시 권한 회수·접근 제어 검사와 프런트 검사를 실행한다. 실제 배포 확인은 별도 QA로 기록한다.

검사 명령:

```powershell
# frontend
npm.cmd run test:admin
npm.cmd run typecheck
npm.cmd run lint
npm.cmd run build

# backend
.\gradlew.bat test --tests "kr.terre.renewal.admin.AdminAccountServiceTest" --tests "kr.terre.global.security.config.RoleAccessTest"
.\gradlew.bat integrationTest --tests "kr.terre.renewal.admin.AdminAccountIntegrationTest" --tests "kr.terre.renewal.RenewalCoreIntegrationTest"
```

통합 검사는 검사 코드가 허용하는 별도 `terre_renewal_test` 또는 `terre_tiles_test` DB를 사용한다. 기존 회원·사업장·문서·진단·보고서를 검사를 위해 삭제하거나 공유 배포 환경에 시험 자료를 넣지 않는다. 관리자 비밀번호와 접속 비밀값은 저장소에 기록하지 않는다.
