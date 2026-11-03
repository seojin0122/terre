# SSAFY GPU 서버 연동 및 OCR 배포 시연 (S15P31C107-137)

## 1. 확인 결과

| 항목 | 상태 | 근거 |
|---|---|---|
| Terre 배포 서버 접근 | 확인 | 2026-11-03 17:17~17:18 KST에 SSH 접속 성공. Web·Backend·Screening 배포 이미지 태그는 `6cdb19b6`이다. |
| Screening 경계 | 확인 | Screening 내부 헬스체크 HTTP 200. 외부에 게시된 Screening 포트가 없으며 Backend가 Compose 내부 주소 `http://screening:8000`으로 호출한다. |
| 136번 OCR 실행 계약 | 구현 진행 중 | 현재 배포된 Screening에 등록된 경로는 `/health`, `/review`, `/screen`, `/screen/page`, `/species`이다. |
| Device1·CUDA·추론 권한 | 배정 확인, 실측 대기 | SSAFY 안내에서 C107의 Device1 배정을 확인했다. 팀 Jupyter에 접속해 CUDA와 실행 권한을 검증해야 한다. |
| Jupyter 세션·실행 제한 | 운영 안내 확인 | VPN 접속 후 HTTP Jupyter를 사용한다. 터미널은 Jupyter Hub에서 제공하며 직접 SSH와 sudo는 제공하지 않는다. 세션 제한은 24시간이고 세션 만료 시 `nohup`·`tmux`로 실행한 프로세스도 종료된다. 팀 패키지는 Conda 환경을 사용한다. |
| PC·Terre→Jupyter 기본 연결 | 직접 접속 시간 초과 | 2026-11-03 17:20 KST 전후, 두 출발점에서 안내받은 Jupyter HTTP 주소의 80번 포트에 각 1회 HEAD 연결을 시도했다. 모두 5초 연결 제한 내 TCP 연결을 맺지 못했다. |
| Terre↔GPU 인증 요청·응답 | 미검증 | 승인된 서비스 간 통신 방향, 목적지 및 인증 방식은 별도 확인 대상이다. Jupyter 기본 주소의 접속 결과만으로 OCR 서비스 경로의 허용 여부를 판정할 수 없다. |
| 대표 페이지 배포 시연 | 미검증 | 승인된 스캔 PDF와 136번 배포 버전이 필요하다. 합성 PNG 두 장은 연결 시험용으로 준비했다. |

운영 근거는 SSAFY Help의 자율PJT GPU 사용 안내와 팀의 배포 문서다. [SSAFY GPU 운영 안내](https://project.ssafy.com/manual/view/BD20261022032743549752278704?rowNum=1), [인프라 요구사항](01-service-flow-analysis.md), [배포 흐름](../05-deploy-flow.md)

## 2. 배정 GPU 추론 검증

1. SSAFY VPN 연결 후 팀 계정으로 Jupyter Hub에 접속해 터미널을 연다. `nvidia-smi -i 1 --query-gpu=index,uuid,name,driver_version --format=csv`로 운영 안내에 배정된 Device1을 확인한다. 공유 호스트 인덱스가 안내와 일치하면 새 프로세스에서 `CUDA_DEVICE_ORDER=PCI_BUS_ID`와 `CUDA_VISIBLE_DEVICES=1`로 배정 장치만 노출한다. 이미 Device1만 노출하는 세션이라면 세션 설정과 UUID를 대조해 사용한다. 배정 장치 한 장이 프로세스에 노출되면 Paddle에서는 `gpu:0`으로 지정한다.
2. 배정된 GPU 한 장만 보이는 환경에서 Python, PaddlePaddle GPU 빌드, PaddleOCR 버전을 기록한다. 설치가 필요하면 사용 정책과 드라이버에 맞는 GPU 패키지를 승인된 팀 환경에 설치한다. [PaddleOCR 공식 설치 안내](https://www.paddleocr.ai/v3.3.1/en/quick_start.html)
3. 팀 환경에서 배정 장치가 한 장만 노출된 새 커널을 열거나 아래 코드를 파일로 저장해 새 프로세스에서 실행한다. `tree-summary.png`는 같은 작업 디렉터리에 둔다. 이 코드는 인프라 확인용이며 연동에는 136번이 정의한 모델과 실행 계약을 사용한다.

```python
from importlib.metadata import version
from pathlib import Path
from time import perf_counter
import os

import paddle
from paddleocr import PaddleOCR

assert paddle.is_compiled_with_cuda(), "CUDA 지원 PaddlePaddle 환경을 확인하세요."
assert paddle.device.cuda.device_count() == 1, "Device1만 노출된 환경에서 실행하세요."
paddle.set_device("gpu:0")
print("PID", os.getpid(), "device", paddle.device.get_device())
print("PaddlePaddle", paddle.__version__, "PaddleOCR", version("paddleocr"))

image = Path("tree-summary.png")
assert image.is_file()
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

started = perf_counter()
results = list(ocr.predict(str(image)))
paddle.device.cuda.synchronize()
print("inference_ms", round((perf_counter() - started) * 1000))
assert results and any(result["rec_texts"] for result in results)
for result in results:
    result.save_to_json(str(output))
    result.save_to_img(str(output))
```

같은 커널이 실행 중일 때 배정 GPU의 계산 프로세스를 확인한다. `nvidia-smi`의 계산 프로세스 조회에서 배정 GPU UUID, 실행 PID와 사용 메모리를 대조해 자신의 행만 기록한다. 컨테이너 PID와 호스트 PID가 다르면 운영 환경이 제공하는 매핑이나 GPU 모니터의 실행 기록을 근거로 남긴다. `rec_texts`, `rec_polys` 및 이미지 오버레이를 합성 원본과 대조한다. [PP-OCRv5 모델과 결과 필드](https://www.paddleocr.ai/v3.3.1/en/version3.x/pipeline_usage/OCR.html)

합성 입력의 대표 대조값은 이식수목의 `느티나무 12주`, `소나무 8주`, `합계 20주`와 수질의 `수온 19.4 C`, `pH 7.2`, `용존산소 8.1 mg/L`이다. 추론 증거는 KST 시각·장치 매핑·실행 버전·자신의 프로세스 증거·텍스트와 좌표·초기화 및 추론 시간으로 구성한다.

## 3. 인증 통신과 배포 시연

- 승인된 통신 방향이 Terre→GPU이면 Terre의 실제 호출 컨테이너에서 GPU의 승인된 내부 주소로 요청한다. GPU→Terre만 허용되면 승인된 큐나 공유 저장소를 통한 작업 수신과 결과 회신을 검토한다. 운영 측에서 허용한 방향, 목적지, 인증 방식 및 세션·프로세스 제한을 먼저 기록한다.
- 합성 PNG로 인증 없는 요청의 거절과 인증된 요청의 성공을 확인한다. 테스트 시각, 배포 커밋과 모델 버전, 호출 방향, 상태 코드·작업 상태, 동일 작업의 요청 ID와 결과 ID, 처리 시간을 남긴다. 오류는 DNS·연결·TLS·인증·입력 검증·추론 단계로 나눠 실제 실패 위치를 확인한다. 인증값과 원문은 검증 기록에서 제외한다.
- 136번 구현이 준비되면 해당 요청 계약에 맞춰 승인된 스캔 PDF의 페이지 또는 영역 이미지를 전달한다. 두 대표 페이지 각각의 작업 상태를 조회하고, 결과에 연결된 원본 페이지와 선택 영역이 맞는지 확인한다. 영역 이미지의 좌표는 원본 페이지의 좌표계와 렌더 크기, 영역 원점 및 확대 비율을 기준으로 대조한다. 선택한 영역이 아닌 페이지에 표시되거나 회전·잘라내기 때문에 위치가 어긋나는지도 확인한다.
- 두 대표 페이지의 판독 텍스트와 좌표를 원문 화면에서 대조하고 요청부터 결과 조회까지 걸린 시간을 남긴다. 초기 모델 로딩과 추론 시간은 별도로 기록한다.

## 4. 실시간 경로가 제한될 때의 시연

Jupyter의 24시간 세션 제한을 고려해 배치 시연은 VPN과 팀 세션을 시작한 후 수행한다. 승인된 전송 경로로 선택 영역 이미지를 팀 Jupyter 세션에 전달하고 추론 결과 JSON과 오버레이를 회수한다. 문서·페이지·영역 식별자를 함께 보관해 Terre에서 조회한 원본과 연결한다. 배치 결과와 인증된 실시간 연동 결과는 별도 항목으로 기록한다. 현재 상태는 **실시간 연동 미검증**이다. 직접 연결 시간 초과, Jupyter 운영 제한, OCR 서비스에 대한 승인 여부를 구분해 기록한다.
