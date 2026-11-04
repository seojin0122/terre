# SSAFY GPU 서버 연동 및 OCR 배포 시연 (S15P31C107-137)

## 1. 확인 결과

| 항목 | 상태 | 근거 |
|---|---|---|
| Terre 배포 서버 접근 | 확인 | 2026-11-03 17:17~17:18 KST에 SSH 접속 성공. Web·Backend·Screening 배포 이미지 태그는 `6cdb19b6`이다. |
| Screening 경계 | 확인 | Screening 내부 헬스체크 HTTP 200. 외부에 게시된 Screening 포트가 없으며 Backend가 Compose 내부 주소 `http://screening:8000`으로 호출한다. |
| 136번 OCR 실행 계약 | 배포에서 미확인 | 2026-11-03 21:55 KST에 팀 저장소 `develop`과 실행 중인 Screening 이미지가 `6cdb19b6`임을 확인했다. Screening에 등록된 경로는 `/health`, `/review`, `/screen`, `/screen/page`, `/species`이다. |
| Device1·CUDA·추론 권한 | 합성 입력 추론 확인 | 2026-11-03 21:52 KST에 팀 Jupyter에서 NVIDIA H200 NVL Device1로 PP-OCRv5 추론을 실행했다. OCR PID의 UUID와 Device1 UUID가 일치했다. |
| Jupyter 세션·실행 제한 | 운영 안내 확인 | VPN 접속 후 HTTP Jupyter를 사용한다. 터미널은 Jupyter Hub에서 제공하며 직접 SSH와 sudo는 제공하지 않는다. 세션 제한은 24시간이고 세션 만료 시 `nohup`·`tmux`로 실행한 프로세스도 종료된다. 팀 패키지는 Conda 환경을 사용한다. |
| PC→Jupyter 기본 연결 | VPN으로 접속 확인 | 2026-11-03 17:20 KST 전후 VPN 연결 전 직접 접속은 5초 이내에 연결되지 않았다. 같은 날 21:43 KST 이후 SSAFY VPN을 통해 로그인 화면을 열고 팀 계정으로 JupyterLab에 접속했다. |
| Terre→Jupyter 기본 연결 | 직접 접속 시간 초과 | 2026-11-03 17:20 KST 전후 Terre 호스트에서, 21:55 KST에는 Screening 컨테이너에서 Jupyter의 HTTP 주소로 HEAD를 1회씩 시도했다. 각 시도는 5초 이내에 연결되지 않았다. |
| GPU→Terre Web `8088/tcp` | 직접 접속 시간 초과 | 2026-11-03 21:54:53 KST에 GPU의 Jupyter 터미널에서 보낸 HEAD 요청이 5초 후 시간 초과됐다. 같은 시간대 PC는 같은 주소에서 HTTP 200을 받았다. GPU 측 로그는 `~/ocr137-smoke/gpu-to-terre.log`에 있다. |
| GPU→Terre EC2 `443/tcp` | 임시 HTTPS·토큰 검증 통과 | 2026-11-03 22:29~22:33 KST에 합성 요청과 응답을 TLS 1.3으로 확인했다. 테스트 토큰 없음·오류·일치 순으로 HTTP `401·401·200`을 확인했다. |
| 136번 배포 API | 내부 `/ocr` 등록 확인 | 11/4 `41a2470`에서 합성 텍스트 PDF는 `200 PDF_TEXT`, 합성 스캔 PDF는 `503 OCR_UNAVAILABLE`이었다. 실행 중인 Screening 컨테이너에 PaddleOCR과 GPU 장치가 없었다. |
| GPU가 작업을 가져오는 HTTPS 연동 | 합성 PDF 격리 시험 통과 | 11/4 EC2 `443`에서 등록한 작업을 Device1에서 가져가 136번 판독기로 처리하고, 같은 ID로 결과를 조회했다. 운영 연결과 실제 대표 페이지 시연은 별도 확인 대상이다. |
| 대표 페이지 배포 시연 | 미검증 | 승인된 스캔 PDF와 136번 배포 버전이 필요하다. 합성 PNG 두 장으로 GPU 단독 추론을 검증했다. |

운영 근거는 SSAFY Help의 자율PJT GPU 사용 안내와 팀의 배포 문서다. [SSAFY GPU 운영 안내](https://project.ssafy.com/manual/view/BD20261022032743549752278704?rowNum=1), [인프라 요구사항](01-service-flow-analysis.md), [배포 흐름](../05-deploy-flow.md)

## 2. 배정 GPU 추론 검증

2026-11-03 21:52 KST에 팀 계정으로 PP-OCRv5의 `PP-OCRv5_server_det`과 `korean_PP-OCRv5_mobile_rec` 모델을 실행했다. PaddlePaddle GPU `3.2.1`(CUDA 12.6), PaddleOCR `3.3.1`, PaddleX `3.3.13`, NVIDIA 드라이버 `570.211.01`을 사용했다. `nvidia-smi`에서 OCR PID `3873539`의 GPU UUID `GPU-89dd9164-7185-2e43-2228-459e2f13b5c3`과 메모리 `1,796 MiB`를 확인했다. Device1만 노출했으므로 프로그램의 논리 장치명은 `gpu:0`이다.

| 합성 입력 | 추론 시간 | 텍스트 일치 | 좌표 대조 |
|---|---:|---:|---:|
| 이식수목 집계 `tree-summary.png` | 631 ms | 5/5줄 | 5/5줄 |
| 수질 요약 `water-summary.png` | 66 ms | 5/5줄 | 5/5줄 |

초기 모델 준비에는 8,338 ms가 걸렸다. 같은 프로세스에서 위 순서대로 한 번씩 측정했다. 텍스트는 공백을 제외하고 비교했고, 좌표는 이미지 경계와 원본 텍스트의 줄 위치를 대조했다. 실행 로그 `ocr-run.log`, 텍스트·좌표 JSON과 오버레이는 팀 Jupyter의 `~/ocr137-smoke`와 그 아래 `ocr137-output`에 있다.

1. SSAFY VPN 연결 후 팀 계정으로 JupyterHub에 접속해 터미널을 연다. `nvidia-smi -i 1 --query-gpu=index,uuid,name,driver_version --format=csv`로 운영 안내에 배정된 Device1을 확인한다. 새 프로세스의 `CUDA_VISIBLE_DEVICES`를 확인한 GPU UUID로 설정해 배정 장치 한 장만 노출한다. 세션에서 이미 장치를 제한하는 경우 세션 설정과 UUID를 대조한다. Paddle에서는 노출된 한 장을 `gpu:0`으로 지정한다.
2. 배정된 GPU 한 장만 보이는 환경에서 Python, PaddlePaddle GPU 빌드, PaddleOCR 버전을 기록한다. 설치가 필요하면 사용 정책과 드라이버에 맞는 GPU 패키지를 승인된 팀 환경에 설치한다. [PaddleOCR 공식 설치 안내](https://www.paddleocr.ai/v3.3.1/en/quick_start.html)
3. 아래 코드를 `gpu_probe137.py`로 저장하고 합성 PNG 두 장을 같은 작업 디렉터리에 둔다. 이 코드는 인프라 확인용이며 연동에는 136번이 정의한 모델과 실행 계약을 사용한다.

실측에는 팀 홈의 `~/ocr137-smoke`에서 Python 3.12.6 기반 검증용 가상 환경을 만들었다. PaddlePaddle GPU `3.2.1`은 CUDA 12.6용 공식 인덱스에서, PaddleOCR `3.3.1`은 PyPI에서 설치했다. 기존 Jupyter 기본 환경과 분리했다.

```bash
python -m venv .venv
.venv/bin/python -m pip install paddlepaddle-gpu==3.2.1 \
  -i https://www.paddlepaddle.org.cn/packages/stable/cu126/
.venv/bin/python -m pip install paddleocr==3.3.1 -i https://pypi.org/simple
.venv/bin/python -m pip check
gpu_uuid=$(nvidia-smi -i 1 --query-gpu=uuid --format=csv,noheader)
test -n "$gpu_uuid" && CUDA_DEVICE_ORDER=PCI_BUS_ID CUDA_VISIBLE_DEVICES="$gpu_uuid" \
  .venv/bin/python -u gpu_probe137.py
```

```python
from importlib.metadata import version
from pathlib import Path
from time import perf_counter
import os
import subprocess

import paddle
from paddleocr import PaddleOCR

assert paddle.is_compiled_with_cuda(), "CUDA 지원 PaddlePaddle 환경을 확인하세요."
assert paddle.device.cuda.device_count() == 1, "Device1만 노출된 환경에서 실행하세요."
paddle.set_device("gpu:0")
print("PID", os.getpid(), "device", paddle.device.get_device())
print("PaddlePaddle", paddle.__version__, "PaddleOCR", version("paddleocr"))

images = [Path("tree-summary.png"), Path("water-summary.png")]
assert all(image.is_file() for image in images)
output = Path("ocr137-output")
output.mkdir(exist_ok=True)

started = perf_counter()
ocr = PaddleOCR(
    ocr_version="PP-OCRv5",
    lang="korean",
    device="gpu:0",
    use_doc_orientation_classify=False,
    use_doc_unwarping=False,
    use_textline_orientation=False,
)
print("init_ms", round((perf_counter() - started) * 1000))

for image in images:
    started = perf_counter()
    results = list(ocr.predict(str(image)))
    paddle.device.cuda.synchronize()
    elapsed_ms = round((perf_counter() - started) * 1000)
    print(image.name, "inference_ms", elapsed_ms)
    assert results and any(result["rec_texts"] for result in results)
    for result in results:
        texts, polygons = result["rec_texts"], result["rec_polys"]
        assert len(texts) == len(polygons)
        for text, polygon in zip(texts, polygons, strict=True):
            print(text, polygon.tolist())
        result.save_to_json(str(output))
        result.save_to_img(str(output))

processes = subprocess.check_output(
    ["nvidia-smi", "--query-compute-apps=pid,gpu_uuid,used_gpu_memory", "--format=csv,noheader"],
    text=True,
)
own_gpu_rows = [row for row in processes.splitlines() if row.split(",", 1)[0].strip() == str(os.getpid())]
assert own_gpu_rows, "nvidia-smi did not report the OCR process."
for row in own_gpu_rows:
    print("OCR GPU process", row)
```

같은 커널이 실행 중일 때 배정 GPU의 계산 프로세스를 확인한다. `nvidia-smi`의 계산 프로세스 조회에서 배정 GPU UUID, 실행 PID와 사용 메모리를 대조해 자신의 행만 기록한다. 컨테이너 PID와 호스트 PID가 다르면 운영 환경이 제공하는 매핑이나 GPU 모니터의 실행 기록을 근거로 남긴다. `rec_texts`, `rec_polys` 및 이미지 오버레이를 합성 원본과 대조한다. [PP-OCRv5 모델과 결과 필드](https://www.paddleocr.ai/v3.3.1/en/version3.x/pipeline_usage/OCR.html)

합성 입력의 대표 대조값은 이식수목의 `느티나무 12주`, `소나무 8주`, `합계 20주`와 수질의 `수온 19.4 C`, `pH 7.2`, `용존산소 8.1 mg/L`이다. 추론 증거는 KST 시각·장치 매핑·실행 버전·자신의 프로세스 증거·텍스트와 좌표·초기화 및 추론 시간으로 구성한다.

## 3. 인증 통신과 배포 시연

### 포트 비교와 `443` 시험 결과

2026-11-03 22:04 KST에 EC2에서 UFW가 활성 상태이고 `8088/tcp` 인바운드가 IPv4·IPv6 모든 출발지에 허용됨을 확인했다. Docker는 호스트 `8088`을 Web 컨테이너 `80`에 게시하며 호스트에서 HTTP 200을 받았다. 22:06~22:07 KST에 EC2에서 `8088` 연결 시작 패킷의 시각만 확인했다. PC 요청은 22:06:45에 관측됐고 HTTP 200을 받았다. GPU 요청은 같은 도메인과 IPv4 목적지로 22:06:55~22:07:00에 시도했으나 시간 초과됐으며 이 구간에 EC2에서 해당 연결 시작 패킷이 관측되지 않았다. 확인 범위는 EC2에서 관측한 지점까지이며 GPU 측 송신 정책, 중간 경로, EC2 앞단 중 어느 곳에서 제한되는지는 운영 담당 확인이 필요하다. GPU 측 실행 기록은 `~/ocr137-smoke/gpu-to-terre-trace.log`에 있다.

22:22~22:23 KST에 같은 EC2의 포트 세 개를 비교했다. GPU가 보낸 `80/tcp`와 `443/tcp` 연결은 EC2에 도착했고, 리스너가 없어 EC2가 연결을 거절했다. `8088/tcp`는 GPU 요청이 관측되지 않았고 PC에서는 연결에 성공했다.

22:29~22:30 KST에 확인한 GPU 출발지만 받는 임시 응답기를 EC2 `443`에 실행했다. GPU에서 임시 서버 인증서와 호스트 이름을 검증하고 합성 JSON을 `POST`로 전송했다. TLS 1.3에서 HTTP `200`을 받았고, 응답에 포함된 SHA-256이 GPU에서 계산한 요청 본문 해시와 일치했다.

22:32~22:33 KST에는 같은 방향에서 임시 Bearer 토큰 검증을 시험했다. GPU와 EC2에서 아래 상태 코드가 일치했다. 세 요청 모두 TLS 1.3을 사용했다.

| 요청 조건 | HTTP 응답 |
|---|---|
| 토큰 없음 | `401 Unauthorized` |
| 틀린 토큰 | `401 Unauthorized` |
| 올바른 토큰 | `200 OK` |

시험 후 EC2의 `443` 리스너와 임시 인증서·키·응답기 파일, GPU의 임시 토큰이 정리됐다. UFW·Compose 등 운영 설정 변경 없이 시험했고, 기존 `8088` Web은 HTTP `200`을 반환했다.

### GPU가 먼저 연결하는 OCR 경로

[`scripts/ocr_bridge.py`](../../scripts/ocr_bridge.py)는 EC2 `443`에 임시 작업 대기열을 띄우고, GPU 작업자가 같은 주소에 HTTPS로 접속해 작업을 가져오도록 한다. GPU 작업자는 136번 `extract_pdf_region`을 호출하므로 파일 해시·원본 페이지·전체 페이지 기준 좌표를 기존 계약대로 반환한다. 현재 운영 Compose와 기존 Screening API 설정은 이 시험에서 그대로 사용한다.

| 호출 주체 | 요청 | 결과 |
|---|---|---|
| Terre 측 시험 클라이언트 | `PUT /jobs/<UUID 32자리 hex>`에 `application/pdf` 본문과 `X-OCR-Page`, `X-OCR-Region` 전달 | `202`. 같은 ID와 내용으로 재시도할 수 있으며 내용이 다르면 `409` |
| GPU 작업자 | `POST /worker/claim` | `200`이면 PDF와 페이지·영역·파일 지문·임대 키를 반환하고, 대기 작업이 없으면 `204` |
| GPU 작업자 | `PUT /worker/<UUID>`와 `X-OCR-Lease`로 판독 결과 또는 오류 제출 | `200`. 임대가 만료되면 다음 작업자가 다시 가져갈 수 있고 이전 임대의 결과는 `409` |
| Terre 측 시험 클라이언트 | `GET /jobs/<UUID>` | `queued`, `running`, `completed` 또는 `failed`. 완료 시 136번 응답 반환 |

작업자는 결과를 UTF-8 JSON으로 직렬화한 뒤 바이트 수를 확인한다. `1 MiB`를 넘으면 같은 작업 ID와 임대 키로 `failed`와 `OCR_RESULT_TOO_LARGE`를 제출한다. 서버는 실패 상태를 저장하면서 대기열에서 PDF 본문을 지운다. 상시 작업자는 다음 작업을 가져오며, `--once`는 완료 `0`, 서버에 기록된 작업 실패 `2`, 통신 실패나 임대 만료 `1`로 종료한다. 결과 전송 중 통신 오류는 같은 본문과 임대로 최대 두 번 재시도하고, 서버의 `409`를 받으면 해당 임대로 더 제출하지 않는다.

리뷰 반영 후 실제 136번 `PDF_TEXT` 판독과 로컬 TLS 작업자로 검증했다. 이전 직렬화에서 1,219,384바이트였던 비ASCII 결과는 UTF-8 직렬화 후 407,366바이트로 완료됐다. UTF-8로도 1,193,606바이트인 결과는 같은 작업 ID에서 `OCR_RESULT_TOO_LARGE`로 종결됐다. 대기열의 원본이 지워지고 재임대되지 않았으며, 같은 상시 작업자가 다음 PDF의 2페이지·선택 영역·파일 지문·텍스트를 반환했다. 이 회귀 검증은 PDFium 텍스트 판독으로 수행했다.

**2026-11-04 09:43~09:45 KST 격리 시험.** 136번 배포 기준 `41a2470`, Python 3.12.6, PaddlePaddle GPU 3.2.1과 PaddleOCR 3.7.0을 사용했다. EC2 `443`에서 TLS 1.3으로 작업을 등록(`202`)하고 Device1에서 결과를 제출(`200`)했다. 토큰 없이 조회하면 `401`이었고, 클라이언트 토큰으로 같은 작업 ID `1a86921f50ea4405b48bd1fdef4ae608`를 조회하면 `200`과 함께 `queued → running → completed`를 확인할 수 있었다.

두 장짜리 합성 스캔 PDF의 2페이지 `[0.04, 0.22, 0.60, 0.93]` 영역에서 `source=OCR`, 원본 해시 일치, 영역 안의 판독 블록 7개를 확인했다. `19.4 C`, `pH 7.2`, `8.1 mg/L`는 합성 원본과 일치했다. GPU 작업자 실행은 4.34초였고, 등록 뒤 결과 조회까지 43.2초에는 작업자를 수동으로 시작한 대기 시간도 포함됐다. `nvidia-smi`에서 해당 PID가 Device1에 3,538 MiB를 사용했다. 시험 후 EC2의 리스너와 임시 DB, GPU의 시험 작업자와 임시 인증값을 정리했다.

1. EC2에서 HTTPS 인증서와 키, 시험 전용 SQLite 경로를 준비한다. 등록·조회용과 작업자용 토큰은 서로 다르게 발급하고, EC2에는 비교용 SHA-256만 전달한다. `python scripts/ocr_bridge.py serve --help`에 따라 `443`과 허용 출발지를 명시한다. 시험 후 임시 프로세스와 파일을 정리한다.
2. GPU에서는 `screening`을 `PYTHONPATH`에 넣고 136번 의존성과 Paddle GPU 환경을 준비한다. `CUDA_VISIBLE_DEVICES`에는 배정된 Device1의 UUID를 지정한다. `python scripts/ocr_bridge.py worker --url https://<EC2-도메인> --ca-file <시험-인증서> --token-file <작업자-토큰-파일> --once`로 등록된 작업을 1건 처리한다. 임시 인증서는 시험 프로세스에서만 신뢰한다.
3. 합성 PDF를 등록하고 같은 작업 ID로 상태를 조회한다. 판독 결과의 파일 지문·페이지·좌표·텍스트를 원본과 대조한다. 입력은 기존 Terre 업로드 상한에 맞춰 30 MiB로 제한한다. 인증값과 PDF 원문은 로그·저장소에서 제외한다.

운영에서는 승인된 수신 주소와 인증 방식, 토큰 관리 주체, Jupyter 세션 밖 실행 가능 여부, Terre의 등록·조회 호출부를 확정한다. 이후 승인된 이식수목 집계·수질 요약 페이지로 작업 상태·텍스트·좌표·처리 시간을 검증한다. 30 MiB를 넘는 원본은 승인된 방식으로 페이지 또는 영역을 공급할 수 있는지 별도로 확인한다.

## 4. 실시간 경로가 제한될 때의 시연

Jupyter의 24시간 세션 제한을 고려해 배치 시연은 VPN과 팀 세션을 시작한 후 수행한다. 승인된 전송 경로로 선택 영역 이미지를 팀 Jupyter 세션에 전달하고 추론 결과 JSON과 오버레이를 회수한다. 문서·페이지·영역 식별자를 함께 보관해 Terre에서 조회한 원본과 연결한다. 배치 결과, `443` 합성 스캔 PDF 시험, 운영 화면에서 실제 시연 자료를 사용하는 검증은 구분해 기록한다.

합성 입력으로 수동 배치 절차를 준비했다. PC에서 올린 두 이미지를 Device1에서 처리한 뒤 `~/ocr137-smoke/ocr137-synthetic-batch.zip`에 원본 이미지, 결과 JSON, 오버레이와 `manifest.json`을 담았다. 매니페스트는 합성 페이지 번호, 1100×600 이미지 좌표계, 파일별 SHA-256을 연결한다. Jupyter에서 ZIP 무결성과 파일별 체크섬을 확인했고, 각 결과에 텍스트 5줄과 좌표 5개가 있었다. 로컬 PC에서 ZIP을 수신했는지는 미확인이다.

- ZIP SHA-256 `cd462b7cd65588dba05be2eed4cb1ef7151f4e124324dbaa09ca6c52cb5c6472`
- 실제 스캔 PDF로 시연할 때는 승인된 대표 페이지를 사용하고, 선택 영역의 원점과 렌더 배율을 결과에 함께 기록한다.
