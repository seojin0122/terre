# Screening 서비스 실행과 연결 확인

S15P31C107-33에서 FastAPI와 백엔드의 연결을 구성했어요. 기업 PDF 공시 후보 분석은 [135번 계약](pdf-evidence-screening.md), 고객 프로젝트 문서에서 종명 후보를 찾는 기능은 아래 48번 계약을 따릅니다.

## 고객 프로젝트의 문서 종 후보 (S15P31C107-48)

- 컨설턴트와 관리자가 `POST /api/v1/projects/{id}/candidates/document`에 multipart 필드 `file`로 PDF·DOCX를 올려요. 백엔드는 프로젝트의 읍면동과 보호등급이 있는 국가생물종 국명·KTSN을 읽고 내부 FastAPI `POST /species`에 파일과 종 목록을 넘겨요. 규칙 추출에는 모델 설정이나 API 키가 필요 없어요.
- 내부 요청은 `{filePath, fileName, species: [{ktsn, name, grade}]}`예요. 내부 응답은 `{fileKind, units, extractor, mentions: [{ktsn, name, grade, page, count, quote}], warnings}`예요. `extractor`는 `rules:species-name-match/1`이고 출처 위치는 PDF의 `p.3`, DOCX의 `단락 1` 또는 `단락 1-4` 형식이에요.
- 프로젝트 API는 201과 `{fileName, fileKind, units, extractor, mentions, created, duplicates, warnings}`를 반환해요. `units`는 PDF 전체 쪽 수 또는 DOCX의 비어 있지 않은 본문 문단과 표 행의 수예요. 표는 한 행의 셀에 문단이 여러 개 있어도 한 단위로 세고, 완성본과 같이 약 3,000자씩 묶어 출처 범위를 표시해요.
- 문서의 언급은 관측 여부와 별개예요. ‘수달이 발견되지 않았다’도 직원이 판단할 후보예요. 숫자, 좌표 표지, Geohash나 Plus Code 형식이 포함된 인용문은 생략하고, 그런 정보가 있는 파일 이름은 일반 이름으로 표시해요. 후보에는 종명·읍면동 코드와 페이지 또는 문단 위치를 남겨요. 원본은 기존 직원 전용 후보 파일 API에서 확인할 수 있어요.
- 새 후보는 `DOCUMENT / UNREVIEWED`로 저장해 [61번 후보 검토](candidate-review.md)에 연결해요. 프로젝트·파일 SHA-256·KTSN·출처 위치가 같은 후보는 기존 검토 상태를 보존해요. 파일 이름이 같아도 파일 내용이나 프로젝트가 다르면 별개예요. 후보가 생기지 않은 업로드는 요약 로그만 남기고 파일을 정리해요.
- PDF는 앞에서부터 최대 500쪽·텍스트 160,000자를 읽어요. 일부만 읽은 경우에도 그 범위의 후보를 반환하며, 내부 경고 `PDF_PARTIAL:<읽은 쪽 수>`는 프로젝트 응답에서 전체 쪽 수와 읽은 쪽 수를 안내하는 문장으로 표시해요. 문서를 전부 읽고 텍스트가 없으면 `NO_TEXT`를 표시하고, 텍스트가 있으나 후보가 없으면 빈 경고와 0건을 반환해요.
- 파일은 30MiB 이하, DOCX 본문 XML 4MiB·텍스트 160,000자, 결과 2,000건까지 처리해요. 이 상한을 초과하면 413, 지원하지 않는 형식은 415, 손상·암호화 문서는 422, 분석 서비스 장애는 503이에요.

## API와 설정

`GET /health`는 HTTP 200과 `{"status":"ok"}`를 반환해요. DB·업로드 폴더·외부 API 없이 동작해요.

| 환경변수 | 기본값 | 설명 |
| --- | --- | --- |
| `LLM_PROVIDER` | `rules` | `rules`·CI용 `fixture`는 기존 건강 점검을 유지해요. PDF 분석은 `api`와 승인된 키를 설정해요. 다른 값은 시작 시 거절해요. |
| `UPLOAD_DIR` | `/data/uploads` | backend와 공유할 업로드 경로예요. 시작할 때 읽되 폴더를 만들거나 파일에 접근하지 않아요. |

`fixtures/.gitkeep`은 기존 Dockerfile의 복사 경로를 유지해요. 원본·회사 자료는 넣지 않아요.

## 로컬 실행 (Windows PowerShell)

저장소 루트에서 Python 3.12 가상환경을 준비해요.

```powershell
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r screening\requirements.txt
.\.venv\Scripts\python.exe -m uvicorn app.main:app --app-dir screening --host 127.0.0.1 --port 8000
```

다른 터미널에서 확인해요.

```powershell
Invoke-RestMethod http://127.0.0.1:8000/health
```

단위 테스트는 `screening` 폴더에서 실행해요.

```powershell
cd screening
..\.venv\Scripts\python.exe -m pytest -q
```

## 백엔드 연결

백엔드의 `ScreeningHealthIndicator`가 Actuator 상태 조회 시 screening의 `/health`를 호출해요. 업무 도메인과 무관한 서비스 상태 점검이므로 `global.screening`에 둬요.

| 백엔드 설정 | 환경변수 | 기본값 |
| --- | --- | --- |
| `terre.screening-url` | `SCREENING_URL` | `http://localhost:8000` |
| `terre.screening-connect-timeout` | `SCREENING_CONNECT_TIMEOUT` | `2s` |
| `terre.screening-read-timeout` | `SCREENING_READ_TIMEOUT` | `2s` |

제한시간은 0보다 커야 해요. HTTP 200과 JSON의 `status=ok`를 모두 확인해야 UP이에요. 연결 실패·시간 초과·HTTP 오류·잘못된 응답은 DOWN이에요. 내부 주소와 응답 원문은 상태 상세에 싣지 않아요.

backend의 `/actuator/health`는 DB 상태와 screening 상태를 함께 반영해요. screening이 꺼져 있으면 backend 자체는 시작할 수 있지만 전체 상태는 DOWN, HTTP 503이 돼요. Compose에서는 두 서비스가 동시에 시작하므로 screening 준비 전에는 잠시 DOWN일 수 있어요.

JDK 17을 준비하고 `backend` 폴더에서 테스트해요.

```powershell
.\gradlew.bat test
```

실제 FastAPI를 위 명령으로 실행해 둔 다음 같은 폴더에서 통합 테스트해요. DB 없이 설정 바인딩과 실제 HTTP 호출, 지연 서버의 응답 제한시간을 확인해요.

```powershell
$env:SCREENING_INTEGRATION_URL = 'http://127.0.0.1:8000'
.\gradlew.bat integrationTest --tests '*ScreeningHealthIndicatorIntegrationTest'
Remove-Item Env:SCREENING_INTEGRATION_URL
```

`SCREENING_INTEGRATION_URL`을 생략하면 실제 FastAPI 연결 테스트만 건너뛰어요. 로컬 지연 서버를 사용하는 제한시간 테스트는 실행해요.

## Docker 실행

기존 `.env`를 준비한 뒤 저장소 루트에서 DB·backend·screening을 실행해요.

```powershell
docker compose --env-file .env --profile app up -d --build db screening backend
docker compose --env-file .env --profile app ps
```

Compose는 backend에 `SCREENING_URL=http://screening:8000`을 주입하고 두 서비스에 같은 업로드 볼륨을 연결해요. screening의 8000 포트는 호스트에 공개하지 않아요. 컨테이너 간 호출에는 `localhost` 대신 서비스 이름을 사용해요.

백엔드 연결·응답 제한시간은 Compose에서도 기본 2초예요. 바꾸려면 Compose override의 backend `environment`에 해당 변수를 추가해요.

컨테이너 내부에서 실제 backend 상태 응답을 확인하려면 같은 네트워크의 screening 컨테이너를 사용해요.

```powershell
docker compose --env-file .env --profile app exec -T screening python -c "import urllib.request; print(urllib.request.urlopen('http://backend:8080/actuator/health', timeout=10).read().decode())"
```

DB와 screening이 준비된 뒤 HTTP 200과 `status` 필드의 `UP`을 확인하면 backend의 상태 점검을 통한 내부 호출까지 확인된 거예요. 기존 업무 API에서 문서 분석을 호출하는 기능은 후속 티켓에서 연결해요.
