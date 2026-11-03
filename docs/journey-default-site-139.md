# 단계 직접 진입 시 첫 사업장 선택 (S15P31C107-139)

## 기준과 범위

- 기준 develop: `6cdb19b6a79cb3677a136e2a03d76cd52f765623`.
- 완성본 비교: 원격 main `c893701e3a97df524201c342f4a52a82acd377a5`, 로컬 `8762fc48d8c8303c6a22ae515eff955991dbe600`(착수 때 root가 확인한 값).
- 완성본 `AnalysisPage.StepSync`는 진단·액션·보고서의 미선택 URL에 첫 사업장 번호·기업을 넣고, `SitePicker.useSites`와 Scene이 그 선택을 사용한다. 팀 Action의 패널 전용 첫 항목 fallback과 Diagnosis의 미선택 상태를 이 동선에 맞춘다.
- 기존 실제 `/sites` 목록은 `SiteService.list`의 CORP·소속 기업 권한을 따른다. 직원 목록 권한이나 고객사 API는 확대하지 않는다.
- 보고서의 요약·근거·내보내기는 기업 전체 집계를 유지한다. 여기서 `site`는 지도와 단계의 선택 맥락이며 집계 필터가 아니다.

## 처리

| 상태 | 동작 |
|---|---|
| CORP가 `/diagnosis`, `/action`, `/report`에 site 키 없이 진입 | 자기 기업의 서버 목록 첫 사업장을 골라 `site/org`를 URL에 replace한다. 목록 순서를 프런트에서 다시 정하지 않는다. |
| `org`만 지정 | 자기 기업과 일치하는 유효한 번호일 때만 기본 선택한다. 다른 기업·빈 값·잘못된 번호는 유지하며 자동 치환하지 않는다. |
| 명시된 site | 유효한 번호와 소속만 선택한다. 없는 번호·빈 값·잘못된 형식·중복 키·기업 불일치를 다른 사업장으로 바꾸지 않는다. |
| 단계 이동·새로고침 | 이미 지정된 site/org와 공시 기준을 유지한다. 자동으로 다른 첫 항목을 다시 고르지 않는다. |
| 일반 `/map` | 미선택을 유지하며 자동 선택용 API도 호출하지 않는다. |
| 목록 실패·빈 목록 | 기본 사업장을 만들거나 추정하지 않는다. 자동 조회 실패에는 기존 LoadError와 재시도 버튼을 사용한다. |
| 자동 선택 후 | 이전 assessment/issue/activity/evidence를 정리한다. framework와 다른 화면 조건은 보존한다. |
| 수동 선택이 먼저 생김 | 응답 이후와 URL 갱신 함수 안에서 다시 확인해 수동 선택을 덮지 않는다. |
| 계정·기업·역할 또는 단계 변경 | 자동 선택용 useLoad의 조회 키가 바뀌어 이전 응답을 취소·제외한다. 같은 역할 계정 전환에는 기존 지도 목록도 다시 요청한다. |

진단 이후 단계에서 site 키를 지우면 완성본처럼 기본 선택을 다시 수행한다. 미선택 상태로 지도를 보고 싶으면 `/map`으로 이동한다.

`JourneySiteSync`는 자동 선택이 필요한 동안만 별도 `/sites` 조회를 사용한다. 기존 지도 목록에 계정 응답 키가 없으므로 이전 계정의 목록을 새 기본값으로 선택하지 않기 위한 조회다. 저장·진단 API는 호출하지 않는다.

URL만 바꾸면 기존 지도 hook의 이동 의도(`flyTo`)가 설정되지 않는다. 따라서 `useSiteState.chooseDefaultSite`가 URL 재확인과 이동 의도를 함께 처리한다. 138번을 가져오지 않은 현재 기준에서는 기존처럼 주변 집계가 끝난 뒤 카메라를 이동한다.

## 138번과 통합할 때

- 138번 브랜치·커밋을 merge/cherry-pick하거나 복사하지 않았다. 이 작업은 기준 develop만으로 URL·선택·지도 카메라 이동을 검증한다.
- 공통으로 바뀌는 파일은 `analysis/AnalysisPage.tsx`와 `analysis/site/sites.ts`다. 138번 머지 후 rebase할 때 새 JourneySiteSync 배치와 엄격한 site/org 선택, chooseDefaultSite를 보존하고 138번의 즉시 이동·도형 세대 검사도 함께 유지한다.
- 138번이 `flyTo` 의도 ref를 없애므로 rebase할 때 chooseDefaultSite의 ref 설정은 제거하고 URL 선택만 유지해야 한다. 138번의 선택 좌표 effect가 실제 카메라 이동을 맡는지 다시 검사한다.
- 138번의 계정·역할·기업별 MapProvider 재생성은 이 작업에서 복제하지 않았다. 두 변경을 합친 뒤 계정 전환의 전체 지도 초기화와 지역 카드 자동 연결을 추가 회귀한다.
- 지역 요약·보호종 자동 연결, 첫 접속 `/map`의 자동 선택, 공통 종 집계, 보고서 백엔드는 이번 범위가 아니다. 실제 배포 연결은 QA120/109에서 확인한다.

## 검사와 재현

`frontend/tests/journey.default-site.test.mjs`는 실제 helper·JourneySiteSync·useLoad·useSiteState를 실행한다. hook 실행기·라우터·네트워크·지도는 대역이므로 실제 React DOM·HTTP 성공을 뜻하지 않는다. 직접 진입, 유효·잘못된 선택, 일반 지도, 직원, 서버 순서, 기업 범위, 화면 해제, 늦은 응답, 수동 선택, 실패·재시도와 실제 map.flyToSite 호출까지 검사한다.

로컬 명령:

```powershell
cd C:/S15P31C107-139/frontend
npm.cmd ci --no-audit --no-fund
npm.cmd run typecheck
npm.cmd run lint
npm.cmd run build
npm.cmd test
```

브라우저는 root가 별도로 확인했다. 준비 방법:

1. 이 폴더 frontend에서 `$env:VITE_MOCK_API='true'` 후 `npm.cmd run dev -- --host 127.0.0.1 --port 5219 --strictPort`.
2. 새 탭에서 `http://127.0.0.1:5219/tests/journey-default-browser.html`을 연다. DEV와 mock 조건을 확인한 뒤 공개 개발용 mock 계정과 합성 사업장 두 개만 준비한다. 기존 mock 자료를 삭제하지 않는다.
3. 같은 탭의 링크로 실제 `/map`, `/diagnosis?framework=TNFD`, `/action?framework=TNFD`, `/report?framework=TNFD`를 직접 연다. 일반 지도는 미선택, 나머지는 준비 목록 첫 항목의 site/org URL·패널·지도 선택이 기대 결과다.
4. 두 번째 사업장을 명시해 단계 왕복·새로고침한 뒤 동일 선택이 유지되는지 확인한다. 없는 site와 다른 기업 org는 주소가 다른 사업장으로 바뀌지 않아야 한다.
5. 보고서의 기업 전체 안내·집계 범위는 그대로여야 한다. 합성 페이지와 실제 URL 재진입 검사를 구분한다. 새 탭은 sessionStorage가 별도다.

root의 실제 Chrome 실행 결과: 일반 지도 처음 미선택, 진단·액션·보고서의 기본 site=1/org=10와 framework 유지, 지도 마커·반경·패널 일치를 확인했다. 명시 site=2/org=10은 두 번째 사업장으로 유지됐고, site=999999는 대체되지 않았으며, org=20 진단은 미선택이었다. 보고서 기업 전체 2곳·내보내기 범위도 유지됐다. 이는 합성 mock App 확인이며 실제 배포 API 검증이 아니다. 증거는 결과 폴더139의 `diagnosis.png`, `explicit-second.png`, `action.ax.txt`, `report.ax.txt`, `invalid-site.ax.txt`다.

로컬 Node 24.18.0/npm 11.16.0 결과를 팀 CI의 Node 22 성공으로 간주하지 않는다. 실제 API·DB·운영 자료·권한 왕복·배포와 CI는 이 작업의 로컬 검증에 포함하지 않았다. 검사 수와 실행 로그는 지정 결과 폴더의 결과보고에 기록한다.

실행 결과: npm ci·typecheck·lint·build·npm test 성공. 전체357건(신규15건 포함), 실패·취소·skip0이다. 액션의 선택 대기 문구를 정리한 뒤 최종 typecheck·lint·build도 다시 통과했다. 기존 큰 번들 경고만 남았으며 잠금 파일은 변경하지 않았다. 결과 폴더의 `checks.log`, `final-static.log`, `test-summary.json`에 기록했다.
