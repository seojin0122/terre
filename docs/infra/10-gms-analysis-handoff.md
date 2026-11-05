# GMS PDF 분석 운영 인계

관련 작업은 [S15P31C107-147](https://ssafy.atlassian.net/browse/S15P31C107-147)이다. PDF 근거 분석 계약은 [135번 문서](../pdf-evidence-screening.md), 스캔 PDF의 GPU OCR은 [137번 문서](08-gpu-ocr-deployment-demo.md)를 참고한다.

## 현재 상태와 검증 기록

2026-11-04 KST에 배포 이미지 `ae9a15c6`을 기준으로 확인했다.

| 항목 | 확인 결과 |
|---|---|
| V월드 | 전달받은 `VWORLD_API_KEY`가 지급 서버 환경파일과 실행 중인 Backend의 값에 모두 일치했다. |
| GMS 키 | 전달받은 `GMS_KEY`를 서버 환경파일의 `LLM_API_KEY`에 반영했다. 파일 권한은 `600`이었다. 같은 이미지로 Screening만 재생성한 후 실행 환경의 값이 파일과 일치했다. |
| 운영 모드 | `LLM_PROVIDER=rules`. Screening `/health`와 Web은 HTTP 200, Backend는 UP이었다. |
| GMS 인증 | 실행 중인 Screening에서 짧은 합성 문구로 한 번 요청해 HTTP 200과 `completed`를 확인했다. |
| 격리 분석 | 동일 이미지의 임시 컨테이너에서 합성 PDF 2쪽을 내부 `POST /screen`으로 분석했다. 합성 페이지 이미지 1장을 포함한 GMS 요청 한 건에서 HTTP 200, `SUCCEEDED`, `gms-responses:gpt-6-luna:pdf-evidence-v3`를 확인했다. 5.14초가 걸렸고 근거 문장과 `125 m³`가 원문과 일치했다. 시험 컨테이너는 정리했다. |

실측 범위는 Screening 내부 API다. 운영에서 회사 자료를 쓰는 화면과 저장 흐름은 승인 후 별도로 확인한다.

## 실행 설정 확인

- 서버 환경파일은 `/home/ubuntu/app/.env`다. Compose는 Screening에 `LLM_API_KEY`, Backend에 `VWORLD_API_KEY`를 넘긴다. 전달받은 파일에서 필요한 항목만 반영하고 나머지 값과 파일 권한을 보존한다.
- 키는 승인된 저장 경로에서만 확인한다. 키 값 대신 설정 여부나 일치 여부를 기록한다. 환경 전체를 콘솔이나 로그에 출력하면 키도 함께 노출될 수 있다.
- 작업 전에 배포가 진행 중인지 확인한다. 같은 Compose 프로젝트·설정 파일·이미지를 사용한다. [배포 흐름](../05-deploy-flow.md)

운영 프로젝트가 `terre-service`일 때 아래 명령으로 모드, 키 설정 여부, 이미지와 Compose 경로를 확인한다.

~~~sh
docker exec terre-service-screening-1 python -c 'import os; print("mode=", os.getenv("LLM_PROVIDER")); print("gms_key_set=", bool(os.getenv("LLM_API_KEY", "").strip()))'
docker inspect terre-service-screening-1 --format \
  'image={{.Config.Image}} project={{index .Config.Labels "com.docker.compose.project"}} workdir={{index .Config.Labels "com.docker.compose.project.working_dir"}} compose={{index .Config.Labels "com.docker.compose.project.config_files"}}'
~~~

## 합성 PDF 검증 재현

앞의 실측은 별도 합성 PDF 2쪽으로 했다. 재현에는 저장소의 [합성 테스트 자료 3쪽](../../screening/tests/fixtures/disclosure/README.md)을 사용할 수 있다.

1. 시험할 서버에 `synthetic-report.pdf`와 `indicators.json`만 담은 디렉터리를 준비한다. Screening 컨테이너의 실행 계정이 해당 합성 파일을 읽을 수 있어야 한다. `expected.json`은 응답 대조에만 사용한다.
2. 운영과 같은 Screening 이미지를 임시 컨테이너로 시작한다. 운영 프로젝트의 네트워크·볼륨을 연결하거나 포트를 게시하지 않는다. 아래의 `fixture_dir`에는 합성 파일 디렉터리의 절대 경로를 지정한다. GMS 키는 입력 프롬프트에 넣는다. 키는 터미널에 표시되지 않는다.

~~~sh
fixture_dir=/path/to/synthetic-input
screening_image=$(docker inspect terre-service-screening-1 --format '{{.Image}}')
docker run --rm -it --pull never --name terre-gms-check --network bridge \
  --mount "type=bind,src=$fixture_dir,dst=/test-input,readonly" \
  -e UPLOAD_DIR=/test-input -e LLM_PROVIDER=api \
  -e LLM_API_BASE=https://gms.ssafy.io/gmsapi/api.openai.com/v1 -e LLM_MODEL=gpt-6-luna \
  --entrypoint python "$screening_image" -c 'import getpass, os, sys; os.environ["LLM_API_KEY"] = getpass.getpass("GMS key: "); os.execv(sys.executable, [sys.executable, "-m", "uvicorn", "app.main:app", "--host", "127.0.0.1", "--port", "8000"])'
~~~

3. 서버 기동을 확인하고 다른 터미널에서 아래 요청을 한 번 실행한다. 출력은 합성 자료의 검증에 필요한 항목으로 한정한다. 현재 전체 분석 예산은 `MAX_ANALYSIS_SECONDS=840`이며 Backend의 `HttpPdfScreener`는 900초를 기다린다. 합성 검증 클라이언트는 결과 수신 여유를 포함해 930초를 기다린다. 개별 GMS 호출은 최대 120초이며 사실 추출과 지표 연결을 순차 실행하므로 전체 요청은 120초를 넘길 수 있다.

~~~sh
docker exec -i terre-gms-check python - <<'PY'
import json
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen

indicators = json.loads(Path('/test-input/indicators.json').read_text(encoding='utf-8'))
payload = {'filePath': 'synthetic-report.pdf', 'fileName': 'synthetic-report.pdf', 'indicators': indicators}
request = Request('http://127.0.0.1:8000/screen', data=json.dumps(payload).encode('utf-8'),
                  headers={'Content-Type': 'application/json'}, method='POST')
try:
    with urlopen(request, timeout=930) as response:
        result = json.load(response)
        print('http=', response.status)
except TimeoutError:
    raise SystemExit('CLIENT_WAIT_TIMEOUT')
except HTTPError as error:
    raise SystemExit(f'HTTP_ERROR status={error.code}')
except URLError as error:
    if isinstance(error.reason, TimeoutError):
        raise SystemExit('CLIENT_WAIT_TIMEOUT')
    raise SystemExit('TRANSPORT_ERROR')

print({key: result.get(key) for key in ('status', 'extractor', 'pageCount', 'errorCode')})
if result.get('status') != 'SUCCEEDED':
    raise SystemExit('SCREENING_NOT_SUCCEEDED')
for candidate in result.get('candidates', []):
    print({key: candidate[key] for key in ('indicatorId', 'page', 'quote', 'measurements')})
PY
~~~

4. HTTP 200과 `status=SUCCEEDED`, `extractor=gms-responses:…`를 함께 확인한다. 합성 원문의 페이지·인용·수치·단위를 대조한다. 시험이 끝나면 `docker stop terre-gms-check`로 종료한다. `--rm`으로 컨테이너가 삭제되면 운영 Screening의 `rules` 모드와 헬스체크를 다시 확인한다.

| 결과 또는 `errorCode` | 먼저 확인할 곳 |
|---|---|
| `CLIENT_WAIT_TIMEOUT` | 검증 클라이언트의 응답 대기 시간이 만료됐다. 이 결과만으로 서버의 분석 성공·실패를 판단하지 않고 합성 시험의 처리 상태·로그를 확인한다. |
| `TRANSPORT_ERROR` / `HTTP_ERROR` | 시험 컨테이너의 기동, 접속 주소, HTTP 상태를 확인한다. 분석 결과 JSON의 수신 여부를 구분한다. |
| `ANALYZER_NOT_CONFIGURED` | 시험 프로세스의 모드·키·기본 주소 |
| `UPSTREAM_REJECTED` | 키와 모델 사용 권한, GMS 응답 상태 |
| `ANALYZER_UNAVAILABLE` / `ANALYSIS_TIMEOUT` | 서버가 반환한 분석 실패다. DNS·HTTPS 연결, 개별 GMS 호출과 전체 분석의 시간 예산을 확인한다. 클라이언트 자체의 대기 만료와 구분한다. |
| `NO_EVIDENCE` / `INVALID_ANALYZER_OUTPUT` | 합성 자료의 항목 정의, 응답 구조, 근거 인용과 원문 대조 |

## 운영 활성화와 복귀

운영 전환 전에 자료 제공처와 데이터 담당자를 통해 **GMS 및 연결된 모델 제공자에 전송할 수 있는 문서·페이지와 사전 가림 범위**를 확인한다. 요청에 PDF에서 추출한 텍스트, 항목 정의, 일부 렌더링 페이지 이미지가 포함될 수 있다. 코드에서 `store:false`를 사용한다. 제공자의 보관·접근·학습 사용 조건은 GMS 운영 안내에서 별도로 확인한다. 일부 파일만 승인됐다면 해당 범위로 요청을 제한할 수 있는지 팀장·기능 담당과 확인한다.

승인 후 서버 환경파일에 아래 항목을 반영한다. `LLM_API_KEY`는 확인한 값을 사용한다.

~~~dotenv
LLM_PROVIDER=api
LLM_API_BASE=https://gms.ssafy.io/gmsapi/api.openai.com/v1
LLM_MODEL=gpt-6-luna
~~~

현재 배포와 같은 작업 경로·프로젝트 이름·Compose 파일·환경파일·이미지 태그를 지정한다. `docker compose`에 같은 옵션을 붙여 `config --quiet`로 설정을 확인한 뒤 `up -d --no-deps --no-build --pull never --force-recreate screening`으로 Screening만 재생성한다. 헬스체크와 합성 PDF 1건을 먼저 확인한 뒤 승인된 자료 범위에서 진행한다.

복귀할 때는 `LLM_PROVIDER=rules`로 변경하고 같은 방법으로 Screening만 재생성한다. 실행 모드, Screening과 Web HTTP 200, Backend UP을 확인한다. 확인 시각·이미지 태그·모드·합성 시험 결과를 기록한다.

## 이어서 작업할 때

> 이 운영 인계 문서와 135번 API 계약을 기준으로 작업해 줘. 합성 자료로 먼저 확인하고 키 값과 회사 자료는 읽거나 출력하지 말아 줘. 운영 변경이 필요하면 변경 대상, 검증 방법, 복귀 방법을 적용 전에 알려줘.
