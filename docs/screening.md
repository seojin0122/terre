# Screening 서비스 실행과 연결 확인

S15P31C107-33은 FastAPI 서비스의 실행 골격과 백엔드 연결을 구성해요. 135번에서 추가한 PDF 공시 근거 추출·GMS Responses 연결·후보 저장 API는 [기업 PDF 분석](pdf-evidence-screening.md)을 참고해요. 종명 추출은 별도 범위예요.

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
