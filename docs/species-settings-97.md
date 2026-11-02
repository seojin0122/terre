# 종 원본 전체 항목 보존·표시 설정 (S15P31C107-97)

## 구현 전 계획

기준 develop은 `f4307f0a3f9c08f643b925819a41d5ece2fe6926`이다. 국가생물종목록의 모든 열을 저장하면서 기존 KTSN·사진·보호등급·관측 참조를 유지한다. 기존 Python 적재기, `species`, `app_setting`, 지역 종 조회 정책을 확장한다. 회사 원본과 운영 DB는 구현·테스트에 사용하지 않는다.

1. 새 Flyway에서 `species.source_fields` JSONB와 표시용 열 메타데이터를 추가한다. 헤더 두 행·열 위치·셀 값·빈 값·중복 제목·파일 지문을 보존한다. 기존 종 행과 식별자를 재생성하지 않는다.
2. 기존 공개 적재기를 재사용한다. 최초 생물종+보호등급 적재와 원본 보완 적재를 구분해, 원본 보완 작업은 보호등급·적색목록·고유종·사진을 갱신하지 않는다. 한 명령의 원본 행·열 메타데이터는 원자적으로 적용한다.
3. 표시 열에는 안정적인 키를 부여한다. 원본 전체 저장과 표시 허용 목록은 별개이며, 좌표·위치·관측 정보는 표시 목록에 넣지 않는다. 일반 업무 API에 원본 JSON 전체를 반환하지 않는다.
4. 관리자 전용 설정 조회·변경 API와 역할별 표시를 기존 설정 저장소에 연결한다. 기본 표시 항목은 종 번호·국명·학명·분류군 4개, 기본은 전체 무료다. 기존 사진 검증·기업별 접근·자료 없음/실제 0종 계약을 유지한다.
5. 합성 XLSX와 격리 PostGIS에서 모든 열·빈 값·중복 헤더·재적용·실패 롤백을 검증한다. 기존 종의 KTSN·사진·보호등급·관측 FK가 유지되는지 확인한다. 관리자 외 변경 거절, 설정 즉시 반영, 숨긴 항목·잠긴 정보의 서버 제외를 검증한다.
6. `C:/SSAFY/terre-complete`의 원본 저장·표시 정책·관리자 API와 결과 계약을 대조한다. 내부 표/코드 수의 일치를 강제하지 않으며 실제 원본 보완 적재와 서버 배포는 별도로 기록한다.

작업 경로는 `C:/Users/SSAFY/.codex/worktrees/species-settings-97/S15P31C107`, 브랜치는 `feature/S15P31C107-97-species-settings`다. 푸시·MR 생성은 요청받은 뒤 진행한다.

## 관리자 API·조회 계약

`GET /api/v1/admin/service-settings`, `PUT /api/v1/admin/service-settings`는 ADMIN 전용이며 응답은 `Cache-Control: no-store`다. 관리자 외에는 403, 로그인하지 않으면 401이다. PUT은 전체 설정 한 묶음을 한 트랜잭션으로 저장한다.

```json
{
  "speciesFreeAccess": true,
  "speciesFieldsByRole": {
    "CORP": ["ktsn", "koreanName", "scientificName", "taxonGroup"],
    "CONSULTANT": ["ktsn", "koreanName", "scientificName", "taxonGroup"],
    "ADMIN": ["ktsn", "koreanName", "scientificName", "taxonGroup"]
  }
}
```

GET·PUT 응답에는 위 두 항목과 `availableSpeciesFields: [{key,label}]`, `status: "AVAILABLE" | "INVALID"`가 있다. 표시 후보는 기본 4개와 `species_source_column`에서 활성·표시 허용인 `source.<20자리 hex>` 열뿐이다. 역할 세 개가 모두 필요하며, 중복·알 수 없는 키·비공개·비활성 열은 400으로 거절한다. 역할의 빈 배열은 분류 정보 숨김이다. 사진·보호등급 표시는 기존 카드 정책과 별개로 유지한다.

저장 키는 `species.free_access`와 `species.display_fields.CORP/CONSULTANT/ADMIN`이다. 후자는 JSON 배열이다. 설정이 없으면 기본 4개·전체 무료이며, 손상되거나 이제 허용되지 않는 열을 선택한 설정은 카드 전체를 숨기고 `INVALID`로 알린다. 열 정의·설정·관측은 지역 조회의 같은 반복 가능 읽기 스냅샷으로 읽는다. 별도 메모리 캐시가 없어 저장 후 다음 요청에 반영된다.

`speciesFreeAccess=false`이면 FREE 기업의 지역 종 요약과 카드를 서버에서 제거하고 `LOCKED`로 반환한다. PRO 기업·직원 권한은 기존대로다. 진단 이슈 그룹·추천 결과의 유료화 산식은 이번 API의 범위가 아니다. 따라서 레퍼런스 관리자 화면의 `paywallEnabled/freeIssueGroups/freeIssueLimit` 요청을 그대로 보내지 않으며, 98번 화면은 위 `speciesFreeAccess` 계약을 사용해야 한다.

지역 종 카드 GET에는 선택 순서를 유지한 `displayFields: [{key,label,value}]`를 추가한다. 선택하지 않은 기본 분류 정보는 기존 평면 필드에서도 제외한다. 숫자·날짜는 원본 표현의 문자열, 빈 값은 null이며, `source_fields` 전체·원본 헤더·파일명·지문·행 번호와 표시 금지 열은 반환하지 않는다. 사진은 기존 HTTPS·촬영자·허용 라이선스·출처 세 필드 동시 노출 검증을 유지한다.

기존 `species.card_fields.<역할>`의 숨김 정책은 계속 적용한다. 새 표시 설정이 없는 기존 명시적 카드 설정에는 `displayFields`를 추가하지 않아 기존 응답 모양을 보존하며, 그 정책에서 숨긴 기본 필드는 새 목록으로 복구하지 않는다. 새 역할별 표시 설정이 있거나 기존 카드 설정도 없으면 `displayFields`를 제공한다.

## 원본 보완 적용 절차

V20은 기존 종 행을 수정하지 않고 nullable `source_fields`와 `species_source_column`을 추가한다. 엔티티도 JSONB로 매핑하며 기존 KTSN PK와 관측 외래키는 유지한다. 기존 DB에는 `species-source` 명령을 사용한다. 이 명령은 `source_fields`만 UPDATE하며 검색용 네 열·사진·보호등급·적색목록·IUCN·고유종·기존 출처를 변경하지 않는다. DB에 없는 KTSN이 입력에 있으면 전체를 거절한다. 신규 DB의 기존 `species` 명령은 종 목록·보호속성 최초 적재와 원본 보관을 함께 수행한다.

```powershell
# V20 적용 완료 후, 승인된 공개 원본과 대상 DB 환경파일을 지정한다.
.\.venv\Scripts\python.exe scripts\load_data.py species-source --raw-dir <공개 원본 폴더> --env-file <대상 DB 환경파일>
```

원본 보완과 최초 적재는 같은 순서로 종·열 메타데이터 표를 잠근다. 두 명령이 동시에 실행돼도 서로 다른 열 목록을 섞어 활성화하지 않는다. 한 명령에서 앞선 다른 단계가 성공했더라도 뒤에서 오류가 발생하면 해당 명령 전체가 롤백된다. 원본 XLSX를 수정하거나 수식·외부 링크를 실행하지 않는다.

`source_fields`에는 `headers`(원래 두 행), `fieldKeys`(열별 키), `values`(전체 셀), `fileName`, `sheetName`, `fileSha256`, `sourceRow`, `cellTypes`, `numberFormats`, `hyperlinks`를 보관한다. 원본 빈 셀은 null, 명시적 빈 문자열은 빈 문자열로 유지한다. 날짜는 ISO 값과 원래 숫자 형식을 함께 보관한다. 동일 KTSN의 추가 열만 달라도 충돌을 거절한다.

기존 129번 공개 반입 v2 묶음에는 이 새 JSON과 열 목록이 없다. 기존 묶음을 다시 반입하는 것으로 원본 보완을 대신하지 않는다. 이 구현은 운영 DB 보완 실행·배포 완료를 뜻하지 않는다.

## 레퍼런스 대조·보완

`terre-complete`의 `species_catalog.py`, 원본 보관 마이그레이션, `SpeciesDisplayPolicy`, `SpeciesDisplayRepository`, 관리자 설정 API를 대조했다. 원본 전체 보존과 표시 허용 목록을 구분하고 기본 네 항목·역할별 선택·설정 즉시 반영을 따른다. 팀 저장소에서는 기존 DDD 구조·카드 사진 검증·`Settings.get`을 유지한다. 관리자 API의 무료 열람 요청 이름 차이는 위 계약과 98번 인계 범위에 명시했다.

검토 중 병합된 민감 상단 헤더 아래 `year` 같은 하위 열이 표시 허용 목록에 들어가던 문제를 보완했다. 원본 헤더는 수정하지 않고 표시 판정에 부모 문맥을 유지한다. 실제 병합 셀을 만든 관측/year·관측위치/국명·location/name·coordinate/author 회귀를 추가했고 별도 검토에서도 4/4 차단을 확인했다.

## 자체 검증 (2026-11-02)

JDK 17·Python 3.12·별도 로컬 PostgreSQL 17/PostGIS 3.5·Redis를 사용했다. 운영 DB·회사 원본·실제 배포는 사용하지 않았다.

| 검증 | 결과 |
| --- | --- |
| 전체 적재 스크립트 테스트 | 382/382 통과, 실패·오류·건너뜀 0 |
| 위 검사 중 신규 원본 보관 회귀 | 24개, 기존 `load_data` 65개와 합계 89/89 통과 |
| 백엔드 전체 단위 | 801개 중 798개 통과, 실패·오류 0, 기존 3개 건너뜀 |
| 설정·지역·사업장·프로젝트 관련 PostGIS 통합 | 157/157 통과, 실패·오류·건너뜀 0 |
| 위 검사 중 신규 관리자 API 통합 | 8/8 통과 |
| 실제 JAR·로그인 쿠키·Redis HTTP | 17/17 기대 상태·본문·DB 결과 통과 |
| `bootJar`, `git diff --check` | 통과 |

기존 단위 건너뜀은 Windows 심볼릭 링크 권한 조건 2개와 기존 비활성 `SiteNearbyControllerTest` 1개다. HTTP 검사는 합성 계정·공간 도형·종 원본으로 관리자 외 권한 거절, 기본값, 역할별 선택과 즉시 반영, 원본 비노출, 비허용 열 거절, FREE 잠금·PRO 열람 유지와 메타데이터 비공개 전환을 확인했다. 실제 화면 연결은 98·120·109의 QA 범위다.

### 실제 공개 원본 대조

기존 129번 공개 반입 종 파일의 SHA256을 대조한 뒤 별도 로컬 임시 스키마에 종 62,604행을 넣었다. 합성 프로젝트·관측 참조를 추가하고 V20 전후의 기존 컬럼 해시를 비교했다. 이어서 내려받아 둔 공개 국가생물종목록 2025 v1.0을 `load_species_source`에 적용하고, 별도로 원본을 다시 읽어 저장 JSON의 모든 행·열·헤더·파일 지문·엑셀 행 위치와 비교했다. 회사 파일과 운영 DB는 사용하지 않았다.

| 대조 | 결과 |
| --- | --- |
| 전체 행·열 | 62,604행 × 31열 모두 일치 |
| 빈 셀 | null 65,631칸 보존 |
| 기존 종 컬럼 | `source_fields`를 제외한 전체 행 해시 일치 |
| 기존 보호등급·사진 | 265종·165종 유지 |
| 관측 참조 | 합성 관측의 기존 행 해시·KTSN 참조 유지 |
| 같은 원본 재적용 | 원본 포함 전체 종 행 해시와 관측 행 해시 유지 |
| 보완 실행 시간 | 47.94초, 재적용 53.11초 — 이 로컬 환경의 측정값 |

검증 후 해당 임시 스키마와 실제 HTTP용 합성 스키마를 정리했다. 원본과 실행 환경·접속값·상세 결과는 Git 제외 경로에만 두었다. 운영에 전체 원본이 저장됐다는 결과로 해석하지 않으며, 운영 반영은 V20 배포와 별도 `species-source` 실행 후 다시 확인해야 한다.
