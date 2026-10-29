# 데이터 적재·재배포 준비 기록

- 관련 작업: **S15P31C107-53 후속 준비**
- 기준: [머지된 설계·비용 초안](04-final-infra-design-cost.md), 팀 `develop`의 `dbe9d763a7e0785effa657be7ce27d14a928bf32`
- 확인일: **2026-10-29 KST**. 서버 집계 시각은 **11:05:27**, 준비용 백업 시작 시각은 **11:07:24**다.
- 상태: **배포 확인·기존 자료 점검·백업·반입 폴더 준비 완료. 누락 자료의 실제 적재와 설정 변경 후 재배포는 미실행.**

## 1. 배포 결과

| 확인 대상 | 결과 |
|---|---|
| 병합 후 파이프라인 | [#249510](https://lab.ssafy.com/s15-final/S15P31C107/-/pipelines/249510) |
| 자동 코드 검사 | backend-test·backend-integration-test·frontend-test·scripts-test·screening-test 모두 성공 |
| 배포 작업 | [deploy-dev #743116](https://lab.ssafy.com/s15-final/S15P31C107/-/jobs/743116) 성공 |
| 수동 작업 | rollback은 수동 실행 대기. 배포 실패나 추가 실행 필요를 뜻하지 않음 |
| 실제 실행 이미지 | Web·Backend·Screening 모두 태그 `dbe9d763` |
| 내부 상태 | Backend `/actuator/health`는 `UP`, Screening `/health`는 HTTP 200 |
| 외부 진입점 | `http://k15c107.p.ssafy.io:8088/` HTTP 200 |
| 기존 지도 자료 | 같은 서버의 읽기 전용 DB 보고서와 외부 API를 대조한 `check_map_deployment.py` **24/24 통과**, `ready=true` |

위 결과는 기본 배포와 공개 지도 자료의 확인이다. 로그인부터 진단·보고서까지 전체 업무 흐름의 성공으로 확대하지 않는다. 현재 코드가 이미 배포됐으므로 같은 커밋을 즉시 다시 배포할 필요는 없다.

## 2. 실제 저장 위치·여유 자원

| 대상 | 확인 결과 |
|---|---|
| 디스크 | 사용률 9%, 여유 **303,346,606,080바이트**, 약 303.3GB |
| 메모리 | 총 16,550,277,120바이트, available 14,288,121,856바이트. 확인 시점 값이며 부하 시험 결과는 아님 |
| DB 크기 | 107,179,155바이트, 약 102.2MiB |
| DB 구조 | Flyway **V1~V15 모두 성공** |
| DB 저장 | `terre-service_dbdata` → DB 컨테이너 `/var/lib/postgresql/data` |
| Redis 저장 | `terre-service_redisdata` → Redis 컨테이너 `/data` |
| 공유 파일 | `terre-service_files` → Backend·Screening `/data`, 읽기·쓰기 연결 |
| 업로드·내보내기 | `/data/uploads`, `/data/exports`는 존재하며 확인 시 사용량은 각각 0바이트 |
| 고도 타일 연결 | 호스트 `/home/ubuntu/app/data/tiles` → Backend `/tiles`, **읽기 전용** |
| 고도 타일 실물 | 위 경로 아래 `dem` 폴더 없음 |
| 회사 대조표 공급 | 실행 컨테이너에 별도 회사 자료 마운트와 명시적 `COMPANY_DIR` 설정이 확인되지 않음 |

DB·Redis·공유 파일 볼륨과 Compose 프로젝트 이름 `terre-service`를 유지한다. 가공 타일의 운영 위치는 `/home/ubuntu/app/data/tiles/dem/{z}/{x}/{y}.png`다.

## 3. 데이터별 준비 상태와 다음 처리

건수는 원본 레코드 열람 없이 운영 DB를 **읽기 전용 트랜잭션**으로 집계한 값이다. 과거 개발 PC의 적재 기록과 구분한다.

| 구분 | 서버 확인 | 준비·적재 방향 |
|---|---|---|
| 행정경계 | `admin_region` **3,830건** | 보존. 전체 재적재 대상에서 제외 |
| 보호지역 | `protected_area` **19,986건**, `protected_kind` **10건** | 보존. 기존 ID·공개 설정·팔레트를 유지 |
| 출처 | `data_source` **3건** | 기존 출처 보존. 추가 자료의 출처만 담당 절차로 반영 |
| 해안선 근사 | `coastline` **0건** | 기존 행정경계로 산출 가능한 단계. `load_data.py coast`의 대상 출처 교체 범위를 확인 후 별도 실행 |
| 국가생물종·멸종위기 속성 | `species` **0건** | 34번의 검증된 입력·가공본을 데이터 담당자가 확보하고 팀 스키마에 맞게 적용 |
| 종 사진 | 사진 URL 보유 종 **0건** | 생물종 적용 뒤 사진 URL·출처·라이선스 메타데이터 적용. 사진 파일 일괄 복사는 계획하지 않음 |
| GBIF 후보 | `species_candidate` **0건** | 행정경계·보호종 목록 뒤 적용. DOI·수집일·자료 버전 확인, 실제 관측과 구분 |
| 지역 고도 통계 | `region_elevation` **0건** | 49번 가공 통계를 팀 DB에 적용. 고도 PNG만 복사해서 완료로 처리하지 않음 |
| 고도 PNG | 운영 `dem` 폴더 없음 | 49번 완료 명세가 있는 가공 타일을 반입·검증한 뒤 운영 경로에 배치 |
| 업종·국제 업종·연결 | `industry`·`isic`·`industry_isic` 모두 **0건** | 대조표의 적용 시점·권한·공급 방법을 개발·자료 담당자와 확인 |
| 판단 기준 | `table_version`·`industry_pressure`·`priority_matrix`·`indicator` 등 **0건** | 업종 이름뿐 아니라 점수·연결·활성 버전까지 함께 준비 |
| 공시 기준 표시 코드 | `framework` **4건** | V13의 표시용 코드. 전체 판단 기준 적재 완료를 뜻하지 않음 |
| 실제 관측·프로젝트 | `species_observation`·`customer_project` **0건** | 업무 API로 담당자가 등록할 자료. 공개 후보나 테스트 fixture로 채우지 않음 |
| 기존 업무 자료 | 기존 회원·기업·사업장 행 존재 | 보존. 메인 DB 전체 복원, 전체 초기화, 운영 DB에 합성 테스트 자료 삽입은 준비 절차에 포함하지 않음 |

현재 이 컴퓨터의 메인·팀 저장소에는 `data/processed`와 `data/tiles` 가공본 폴더가 없었다. **가공본은 다른 팀원 PC에 있으며, 백승학 팀원이 보유할 것으로 사용자가 추정했다. 실제 보유 여부·로컬 경로·자료 버전은 아직 확인되지 않았다.** 아래 전달 절차는 백승학 팀원에게 인계할 지시안이며, 연락·전달·실행 완료 기록은 아니다. 저장소의 과거 개발 DB·고도 생성 기록을 현재 보유 자료로 취급하지 않는다. 국가생물종 전체 항목 보존 등 적재기의 저장 범위를 넘는 사항은 [기존 적재 계약](../data-load.md)의 후속 개발 범위와 구분한다.

## 4. 준비한 백업·반입 공간

### 준비용 기준 백업

- 서버 위치: `/home/ubuntu/app/backups/infra-prep-20261029T020724Z/db-before-data-load.dump`
- 형식: `pg_dump -Fc --no-owner`, 크기 **64,628,945바이트**, 파일 권한 `600`.
- SHA256: `8a731692709bf3160db935ea461f8949c4858ff3597478437afd3b230e95567c`
- `pg_restore --list`로 아카이브 목록 판독 성공. **별도 DB에 실제 복원한 검증은 하지 않았다.**
- 같은 백업 폴더에 실행 이미지 태그 목록 `running-images.txt`를 보관했다.
- 백업 내용은 서버 안에 보관하며 Git에 넣지 않는다. 데이터 적용 직전에는 이후 업무 변경 유무를 확인하고 필요한 최신 백업을 다시 확보한다.

### 가공본 반입 공간

서버에 다음 빈 폴더를 생성했다. 소유자는 `ubuntu`, 권한은 `700`이다.

```text
/home/ubuntu/app/data/staging/infra-prep-20261029/
├── public-db/       # 팀 스키마와 호환되는 선별 공개 데이터 적용 묶음
└── tiles/dem/       # 완료 명세와 검증 결과가 있는 고도 PNG
```

준비 폴더는 운영 경로와 분리했다. 원본 전체나 회사 대조표를 여기에 임의로 수집하지 않았으며, 실제 데이터 반입·운영 반영도 아직 하지 않았다.

## 5. 회사 기준 자료에서 먼저 확인할 차이

- 메인 기준 커밋 `a0e7c519`의 `CompanyTablesBootstrap`은 시작 시 형식을 검증하고, DB 적용·버전 활성화는 관리자 요청으로 구분한다.
- 팀 `CompanyWorkbookStartupLoader`는 검증 성공 시 `applyService.apply(...)`를 호출한다. **회사 자료 폴더 연결 후 Backend 재기동이 DB 쓰기와 버전 활성화를 일으킬 수 있다.**
- 따라서 `COMPANY_DIR` 환경변수·읽기 전용 마운트 경로와 함께, 적용 시점·담당자·정책을 개발 담당자와 먼저 맞춘다. `.env`에 값만 넣는 것으로는 현재 Compose의 컨테이너 환경·마운트가 자동 추가되지 않는다.
- 회사 원문은 AI가 읽거나 요청하지 않는다. 승인된 자료 관리자가 직접 준비·검증·적용하며, 준비 확인에는 원문 대신 성공 여부·건수·버전 등 필요한 결과만 사용한다.

이 차이를 설계 담당자가 임의로 코드 수정하거나, 기동만 하면 되는 설정으로 처리하지 않는다.

## 6. 다음 실행 순서

1. **가공본 공급 확인:** 공개 자료 담당자에게 34·49·50번 검증 산출물의 위치·버전·해시·용량·팀 DB와의 호환 여부를 확인한다. 생물종 62,604건·고도 PNG 4,249장이라는 과거 기록은 참고값이며 반입 파일의 현재 합격 기준을 대신하지 않는다.
2. **적용 묶음 검토:** 기존 지도·업무 자료를 보존하고 누락 공개 자료만 대상으로 삼는다. 메인 전체 DB 덤프를 팀 DB에 복원하지 않는다. 지역 코드·KTSN·외래키·출처 충돌과 재실행 보존을 별도 DB에서 확인한다.
3. **적용 직전 백업·시간 확보:** 현재 백업 이후 변경을 확인하고, 시연·업무 이용과 겹치지 않는 적용 시간을 잡는다. 같은 서버의 테스트·빌드와 대량 적재를 동시에 실행하지 않는다.
4. **공개 자료 적용:** 해안선 근사, 생물종·멸종위기 속성, 사진·GBIF 후보, 지역 고도 통계를 의존 순서에 맞춰 선별 적용한다. 각 묶음의 건수·출처·실패 시 롤백 결과를 남긴다.
5. **고도 타일 반영:** 준비 폴더에서 완료 명세·해시·PNG 수·용량·크기를 확인한 뒤 운영 `data/tiles/dem`에 배치한다. 기존 읽기 전용 연결은 유지한다. 실패한 생성 실행의 부분 결과를 배치하지 않는다.
6. **회사 자료 적용:** 5절의 정책·공급 경로가 합의된 뒤 담당자가 수행한다. 단순 재배포와 업무 기준 데이터 적용을 구분한다.
7. **필요할 때 재배포:** 코드·Compose·마운트·환경 설정이 바뀌면 검토된 커밋으로 기존 파이프라인을 사용한다. DB 자료나 이미 연결된 고도 파일 공급만으로 해결되는 변경에는 같은 코드의 반복 빌드를 먼저 요구하지 않는다.
8. **적용 후 확인:** 같은 서버의 DB 집계, 기존 지도 24개 검사, 고도 실제 타일의 `X-Terre-DEM: data`, 지역 고도 통계, 업종 검색·활성 기준 버전을 확인한다. 이후 로그인→지도→진단→보고서 업무 연결은 개발·QA와 확인한다.

### 재사용할 기존 도구

| 목적 | 도구·실행 위치 | 선행 조건 |
|---|---|---|
| 해안선 근사 | 데이터 작업 PC의 `python scripts/load_data.py coast` | 서버와 연결된 담당자 전용 DB 설정, 기존 행정경계. 기존 출처 교체 범위 확인 |
| 생물종·공개 자료 | [공개 적재 안내](../data-load.md)의 선별 대상 실행 | 승인된 공개 입력과 팀 스키마·실제 DB 연결 확인. `all` 일괄 실행을 기본으로 삼지 않음 |
| GBIF 후보 | `scripts/load_gbif.py --dry-run` 후 적용 | 보호종·행정경계, 실제 DOI·수집일. dry-run도 DB 연결·계산이 필요 |
| 사진 메타데이터 | `scripts/load_photos.py --dry-run` 후 적용 | 보호종·학명. 보고서와 출처·라이선스 검토 |
| 고도 통계·PNG | [고도 안내](../dem-tiles.md)의 기존 산출물 활용 | 가공본 공급 우선. 원본 재다운로드·전국 재생성을 서버 기동 조건으로 추가하지 않음 |
| 지도 DB·API 대조 | `scripts/check_map_data.sql`, `scripts/check_map_deployment.py` | 같은 서버·같은 시점의 DB 보고서 사용 |
| 재배포·롤백 | [기존 배포 흐름](../05-deploy-flow.md), GitLab의 deploy-dev·rollback | 검토된 대상 커밋·이미지·DB 호환성. 이미지 롤백은 데이터 복원을 대신하지 않음 |

## 7. 백승학 팀원에게 전달할 가공 데이터 요청·업로드 지시안

### 7-1. 먼저 회신할 항목

1. 실제 보유자와 작업 PC의 가공본 폴더 또는 개발 DB 위치를 확인한다. 원본 회사 자료·계정·비밀번호·키 내용은 회신에 넣지 않는다.
2. 각 자료를 **준비됨 / 미보유 / 재생성 필요**로 구분하고, 아래 묶음별 실제 건수·버전·검증 결과를 회신한다. 없는 자료를 빈 CSV로 만들어 준비 완료로 표시하지 않는다.
3. 가공에 사용한 저장소·커밋·Flyway 버전을 확인한다. 운영 기준은 팀 V1~V15다. 메인 DB나 다른 스키마의 결과만 있다면 컬럼·자료형·지역 코드·KTSN 매핑을 먼저 검토하며, 그대로 복원하지 않는다.

### 7-2. 전달할 목록

CSV는 UTF-8·헤더 포함·빈 값은 CSV NULL 처리 규칙과 함께 전달한다. 컬럼 순서를 매니페스트에 명시한다. **아래 CSV는 반입 계약이며, 이를 운영 DB에 적용하는 범용 CSV 적재기가 이미 있다는 뜻은 아니다.** 운영 담당자가 별도 DB에서 확인한 선별 적용 절차를 마련한 뒤 반영한다.

| 전달 묶음 | 파일·형식 | 포함·확인할 내용 |
|---|---|---|
| 생물종·보호 속성 | `public-db/species-public.csv` | `ktsn,korean_name,scientific_name,taxon_group,endangered_grade,red_list,iucn,endemic,photo_url,photo_credit,source,photo_page`. KTSN 유일성, 국명·출처, 미연결 멸종위기종 처리 결과. 과거 62,604종은 참고값 |
| 사진 메타데이터 | 위 생물종 파일의 사진 3개 필드. 별도 보완이면 `species-photos.csv` | 별도 파일은 `ktsn,photo_url,photo_credit,photo_page`. 실제 사진 보유 건수·출처·라이선스 검증 결과·버전 확인. 사진 바이너리 일괄 전송 불필요 |
| GBIF 공개 후보 | `public-db/gbif-candidates.csv` | `region_code,ktsn,species_name,grade,source_kind,source_label,source_ref,mention_count,observed_year,license,extractor`. 기존 적재기의 `PUBLIC_RECORD`·`GBIF 공개 관측 자료`·`public-record:gbif/2`에 해당하고 `project_id IS NULL`인 공개 묶음만 선별. 실제 DOI·수집일·입력 지문·허용 이용조건 확인 |
| 지역 고도 통계 | `public-db/region-elevation.csv` | `region_code,min_m,max_m,mean_m,cells,source`. 운영 지역 코드와의 일치, `min≤mean≤max`, 양의 칸 수 확인. 타일과 별개로 필요 |
| 추가 자료 출처 | `public-db/data-source-public.csv` | `code,name,provider,license,as_of,used_for,url,sort`. 이번 누락 자료의 출처만 선별하고 기존 지도 출처 3건을 교체하지 않음 |
| 고도 PNG | `tiles/dem/{z}/{x}/{y}.png`와 `tiles/dem/latest-build.json` | Terrarium RGB·256×256·줌 5~12, 실제 파일 수·총용량·자료 버전·범위·생성 시각·원본 지문·완료 명세. 과거 4,249장·417,998,728바이트는 참고값 |
| 해안선 근사 | 기본 전달 대상 아님 | 서버에 행정경계가 있어 재산출 가능. 이미 검증된 가공본을 제공하려면 EPSG:5179 MultiLineString·출처·검증 방법을 별도 협의 |

GBIF 묶음에는 정확 관측 좌표, 회사 문서에서 추출한 후보, 프로젝트 연결, 사용자 ID·검토 이력·파일 경로·자유 입력 문장을 넣지 않는다. 운영 반영 시 신규 공개 후보의 검토 상태를 정하고 기존 검토 상태는 보존한다. 기존 지도·회원·기업·사업장·프로젝트·관측·보고서 테이블 전체 덤프와 회사 대조표 원문은 이 공개 반입 묶음에 포함하지 않는다.

생물종·지역 통계·PNG는 각각 독립된 산출물이다. GBIF나 사진 묶음이 아직 없으면 미준비로 표시하고, 실제 적용 범위와 시연 제한을 별도로 결정한다. 원본 ZIP·XLSX·GeoTIFF나 개발 PC의 `.env`·키 파일은 가공본과 함께 복사하지 않는다.

### 7-3. 전달 폴더·매니페스트·해시

작업 PC에서 별도 `terre-public-handoff` 폴더를 만들고 준비된 가공본만 아래처럼 담는다. 폴더 `public-db`·`tiles/dem`는 항상 만들되 누락 산출물은 매니페스트에 명시한다.

```text
terre-public-handoff/
├── handoff-manifest.json
├── SHA256SUMS
├── public-db/
│   ├── species-public.csv
│   ├── gbif-candidates.csv          # 준비된 경우
│   ├── region-elevation.csv
│   └── data-source-public.csv
└── tiles/dem/
    ├── latest-build.json
    └── {z}/{x}/{y}.png
```

`handoff-manifest.json`에 다음 항목을 실제 값으로 작성한다.

- 묶음 ID·준비 시각·자료 보유/검증 담당자, 소스 저장소 커밋·Flyway 버전.
- 각 묶음의 준비 상태, 상대 파일 경로, CSV 컬럼 순서·NULL 표현, 행 수 또는 PNG 수·바이트 합계.
- 자료 기준일·출처·라이선스·GBIF DOI/수집일, 고도 생성 범위·줌·인코딩·완료 명세 위치.
- 지역 코드·KTSN·사진 출처·고도 수치 검증 결과, 누락 범위와 미해결 사항. 미확인 값은 추정으로 채우지 않는다.

파일을 다 준비한 뒤 PowerShell에서 해시 목록을 만든다. `$BundlePath`만 실제 가공본 폴더로 바꾼다. 해시 생성 이후 파일이 바뀌면 다시 생성한다.

```powershell
$BundlePath = 'C:\가공본경로\terre-public-handoff'
$bundleRoot = (Resolve-Path -LiteralPath $BundlePath).Path.TrimEnd('\')
$checksumPath = Join-Path $bundleRoot 'SHA256SUMS'
$sumLines = @(Get-ChildItem -LiteralPath $bundleRoot -Recurse -File |
    Where-Object { $_.FullName -ne $checksumPath } |
    Sort-Object FullName |
    ForEach-Object {
        $relativePath = $_.FullName.Substring($bundleRoot.Length + 1).Replace('\', '/')
        $fileHash = (Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
        "$fileHash  $relativePath"
    })
[IO.File]::WriteAllText($checksumPath, (($sumLines -join [char]10) + [char]10), [Text.UTF8Encoding]::new($false))
```

### 7-4. 서버에 업로드만 수행

본인에게 승인된 SSH 키를 사용한다. 키 파일을 전달 묶음이나 Git에 넣지 않는다. SSH 22번을 사용하므로 새 포트 개방은 필요 없다. 준비된 반입 루트 아래에 **매번 새로운 전달 폴더**를 만들며, 같은 이름이 이미 있으면 중단한다.

```powershell
$KeyPath = 'C:\본인키경로\K15C107T.pem'
$BundlePath = 'C:\가공본경로\terre-public-handoff'
$ServerTarget = 'ubuntu@k15c107.p.ssafy.io'
$RemoteBatch = '/home/ubuntu/app/data/staging/infra-prep-20261029/delivery-' + (Get-Date -Format 'yyyyMMddTHHmmss')
ssh -i $KeyPath $ServerTarget "mkdir -m 700 -- '$RemoteBatch'"
if ($LASTEXITCODE -ne 0) { throw '전달 폴더 생성 실패: 접속·경로 또는 중복 이름 확인' }
$RemoteDestination = $ServerTarget + ':' + $RemoteBatch + '/'
scp -i $KeyPath -r (Join-Path $BundlePath 'public-db') (Join-Path $BundlePath 'tiles') (Join-Path $BundlePath 'handoff-manifest.json') (Join-Path $BundlePath 'SHA256SUMS') $RemoteDestination
if ($LASTEXITCODE -ne 0) { throw '업로드 실패: 일부 전달 상태이므로 운영 반영 금지' }
ssh -i $KeyPath $ServerTarget "cd -- '$RemoteBatch' && sha256sum -c SHA256SUMS"
if ($LASTEXITCODE -ne 0) { throw '해시 검사 실패: 운영 반영 금지' }
Write-Output "업로드·해시 검사 완료. 운영 반영 전 검토 위치: $RemoteBatch"
```

첫 접속의 서버 호스트 키는 기존에 확인한 정보로 검증하며 호스트 키 검증을 끄지 않는다. `SHA256SUMS`는 생성한 상대 경로만 사용하고 경로 이탈이나 의심스러운 경로가 없는지 전송 담당자가 확인한다. 업로드가 중단되면 새 전달 폴더로 다시 수행한다.

업로드 완료 후 문서 검토자에게 **전달 폴더·매니페스트·해시 확인 결과·건수·누락 사항**을 전달한다. 이 단계에서는 운영 `data/tiles/dem` 복사·DB 적용·서비스 재시작·Compose 실행·UFW/권한 변경을 하지 않는다. 운영 반영 담당자는 6절 순서로 별도 검증하고 적용한다. 회사 기준 자료는 5절의 정책 합의와 담당자의 직접 적용 대상으로 남긴다.

## 8. 지급 서버 주의사항 재확인

사용자가 제공한 안내와 **2026-10-29 11:15:47 KST** 서버 읽기 전용 조회를 대조했다. 별도 웹 콘솔은 사용하지 않았으며, 이 점검에서 UFW·SSH·시스템 디렉토리 권한을 변경하지 않았다.

| 안내 항목 | 실제 확인 | 판정·남은 확인 |
|---|---|---|
| 원격 터미널·SSH 접속 유지 | 승인된 키로 `ubuntu`의 22번 접속 성공. 공개키 인증 활성, SSH 비밀번호 인증 비활성 | 확인. SSH 포트 차단·공개키 삭제·SSH 설정 변경을 수행하지 않음 |
| UFW 활성 필수 | `active`, 기본 incoming deny·outgoing allow·routed deny | 확인. 초기화·비활성화하지 않음 |
| 필요한 데몬 포트 허용 | 기존 UFW는 IPv4/IPv6 모두 22·80/tcp·443/tcp·8088/tcp 허용 | 현재값 확인. 초기 22번만 허용 상태와 구분. 8989 규칙·리스너는 없고 Terre에서 사용하지 않음 |
| 실제 외부 진입점 | Web만 `0.0.0.0/[::]:8088→80`. SSH는 22번. 80·443은 UFW 허용은 있으나 현재 호스트 리스너 없음 | 초기 가동은 HTTP 8088. HTTPS 제공 완료로 표시하지 않음 |
| 내부 서비스 노출 | DB `127.0.0.1:5440→5432`, Redis `127.0.0.1:6379→6379`. Backend 8080·Screening 8000은 호스트 포트 미게시 | 호스트 포트 매핑 확인. UFW 목록만으로 Docker 노출을 판정하지 않음 |
| 기본 포트 변경 지침 | 외부 Web은 8088, 호스트 DB는 5440 사용. 컨테이너 내부 기본 포트와 로컬 Redis 6379는 유지 | **부분 확인.** 기본 포트 변경 요구가 내부·로컬 통신에도 적용되는지는 제공 주체/배포 담당자 확인 필요. 전체 준수 완료로 선언하지 않음 |
| 클라우드 방화벽 허용 목록 | 사용자가 제공한 22·80·443·TCP/UDP 1024~65535 안내를 근거로 사용 | 실제 계정의 클라우드 방화벽 설정·UDP 접근은 독립 확인하지 못함. 서버 UFW를 이 전체 범위로 열지 않음 |
| `/home`·시스템 권한 임의 변경 금지 | `/`·`/home`·`/etc`·`/usr`·`/var`는 root 소유 755, `/home/ubuntu`는 ubuntu 소유 750 | 현재값 기록. 이번 작업에서 chmod/chown하지 않음. 과거 변경 이력 전체 확인은 아님 |
| SSH·설정 파일 취급 | `.ssh` 700, `authorized_keys` 600, 앱 `.env` 600 | 권한 확인만 수행. 키·환경 파일 내용은 출력·커밋하지 않음 |
| 계정·DB 비밀번호 주의 | DB 비밀번호가 비어 있지 않고 알려진 예시값이 아닌지, JWT가 32자 이상인지 값 미출력 검사 통과 | 최소 설정 확인. 비밀번호 강도·회전·계정 전체 감사 완료를 뜻하지 않음 |
| 반입·백업 폴더 | 새 준비 폴더 700, 준비 백업 파일 600 | 앱 하위에 새 폴더·백업 파일만 생성. 상위 시스템 디렉토리 권한은 유지 |
| 접속 불가·보안 사고의 복구 제약 | 제공 안내는 복구 지원 대신 초기화 요청만 가능한 경우를 경고함 | SSH·공개키·시스템 권한을 임의로 바꾸지 않음. 현재 백업은 같은 서버에 있어 서버 초기화·디스크 유실까지 복구하는 수단은 아님. 별도 승인된 보관처와 복원 시험은 후속 확인 |

Docker의 게시 포트 트래픽은 UFW 규칙 처리 전에 전달될 수 있으므로, 위 점검은 `ufw status`뿐 아니라 `ss`·`docker ps`의 호스트 바인딩도 함께 확인했다. [Docker 공식 방화벽 안내](https://docs.docker.com/engine/network/packet-filtering-firewalls/) 참고. 새로운 포트·데몬이 필요하면 사용 목적·외부 노출 범위를 먼저 정하고 SSH 접속을 유지한 상태에서 담당자가 변경한다.

## 9. 아직 필요한 정보

- 백승학 팀원의 실제 보유 여부·가공본 경로·공급 가능 묶음과 버전. 7절 매니페스트·업로드 결과로 확인한다.
- 회사 대조표의 실제 원문 대신, 담당자가 확인할 공급 경로·적용 정책·버전·검증 결과.
- 데이터 반영 시간과 최종 시연 대상으로 확인할 업무 흐름.
- 별도 DB 복원 시험과 보관 주기는 후속 확인 사항. 이번 준비 백업의 아카이브 판독 성공을 복원 성공으로 표현하지 않는다.
- 기본 포트 변경 지침의 내부·로컬 포트 적용 범위와 클라우드 방화벽의 실제 설정. 8절의 부분 확인을 전체 준수로 바꾸지 않는다.

로컬 상세 점검 결과는 Git 제외 `.run/infra-prep-20261029/`에 보관했다. SSH 키·환경 파일·원본·백업 본문은 이 문서나 Git에 포함하지 않는다. 이 기록은 데이터 적재 완료·최종 설계 확정·전체 서비스 QA 완료를 선언하지 않는다.
