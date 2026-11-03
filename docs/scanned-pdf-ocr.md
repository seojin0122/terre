# 스캔 PDF 영역 OCR (S15P31C107-136)

Screening의 내부 `POST /ocr`가 PDF의 한 페이지 또는 지정 영역에서 텍스트를 읽는다. 텍스트 레이어에 해당 영역의 글자가 있으면 직접 읽고, 비어 있으면 PDFium으로 렌더링해 로컬 PP-OCRv5에서 판독한다. 숫자·단위·표의 행과 열을 공시 측정값으로 확정하는 작업은 검토 단계에 둔다. 기존 `/species`와 `/screen`은 각각 기존 추출 경로를 사용한다.

## 실행

기본 Screening 테스트와 CPU 배포에는 Paddle을 설치할 필요가 없다. GPU용 별도 Python 환경에 `screening/requirements.txt`, `screening/requirements-ocr.txt`와 OS·드라이버에 맞는 PaddlePaddle GPU 패키지를 설치한다. 로컬 검증에는 Windows Python 3.13, PaddleOCR 3.7.0, PaddlePaddle GPU 3.2.2와 CUDA 런타임 12.9를 사용했다. GPU 런타임 설치는 [공식 설치 안내](https://www.paddleocr.ai/main/en/version3.x/installation.html)를 따른다.

OCR은 기본적으로 `OCR_DEVICE=gpu:0`에 모델을 올린다. 다른 장치를 배정받으면 환경변수에 해당 장치를 지정한다. 모델은 첫 OCR 요청에 준비되며 PaddleOCR의 모델 캐시를 재사용한다. 글자 탐지 모델은 `PP-OCRv5_server_det`, 인식 모델은 `korean_PP-OCRv5_mobile_rec`이다. GPU 실행은 별도 환경에서 검증하며 SSAFY 서버 연결과 배포 시연은 [137번](https://ssafy.atlassian.net/browse/S15P31C107-137)에서 다룬다.

저장소 루트에서 GPU 환경을 활성화하고 실행한다.

```powershell
python -m pip install -r screening/requirements.txt -r screening/requirements-ocr.txt
$env:OCR_DEVICE = "gpu:0"
$env:UPLOAD_DIR = "C:/path/to/approved-pdfs"
python -m uvicorn app.main:app --app-dir screening --host 127.0.0.1 --port 8000
```

`/ocr`는 PDF와 실행 프로세스가 같은 파일시스템을 사용하는 내부 경로다. 분리된 GPU 서버에서 연동할 때는 137번에서 선택 영역 이미지와 작업 식별자를 전달하는 경로를 구성한다.

## 내부 요청과 응답

`UPLOAD_DIR` 아래에 서비스가 읽을 수 있는 파일을 두고 아래처럼 호출한다. 원본 페이지는 1부터 센다. `region`은 화면에 보이는 전체 페이지의 왼쪽 위를 기준으로 한 `[왼쪽, 위, 오른쪽, 아래]` 순서의 0~1 좌표다. 생략하면 전체 페이지를 읽는다. `expectedSha256`을 주면 일치하는 파일만 처리한다.

```json
{"filePath":"sample.pdf","fileName":"sample.pdf","page":25,"region":[0.1,0.35,0.9,0.48]}
```

`fileSha256`, `page`, `source`, `blocks`를 반환한다. `blocks`에는 `text`, 전체 페이지 기준 `region`, `confidence`가 있다. `source=PDF_TEXT`는 지정 영역의 원문 텍스트이며 영역 전체를 한 블록으로 반환한다. 이때 `confidence`는 null이다. `source=OCR`은 줄 단위 검토용 판독이며 읽힌 글자가 없으면 빈 배열이다. 사진의 의미나 표 셀의 관계는 이 API의 출력 범위에 포함하지 않는다.

OCR 내부 경로는 최대 512 MiB 원본에서 한 페이지만 읽고, 렌더링의 긴 변은 최대 약 2,400px다. 기존 Java 업로드 제한은 30 MiB다. 큰 원본 검증은 승인된 로컬 폴더를 `UPLOAD_DIR`로 지정해 파일을 분할하지 않고 수행한다. 공유 폴더 밖 파일이나 지문이 다른 파일은 404, 잘못된 범위나 미적용 가림 주석은 422, 모델이 없거나 추론에 실패하면 503이다. 프로세스당 OCR 추론은 한 번에 한 건이다. 다른 OCR 요청은 `OCR_BUSY`로 재시도할 수 있다.

## 검증

- 합성 PDF로 선택 영역과 원본 페이지 번호, 좌표 환산, 네이티브 텍스트 우회, 기존 종 후보 추출, 미적용 가림, 경로와 지문 검사, GPU 런타임 부재를 확인한다.
- 승인된 로컬 대표 페이지에서 이식수목 집계와 수질 요약의 한글·수치·범위·단위를 사람이 읽은 값과 대조한다. 결과는 판독 정확도와 처리 시간만 기록하고 원문이나 판독 덤프는 저장소에 넣지 않는다.

2026-11-03에 RTX 4070 Laptop GPU 8GB에서 두 원본의 지정 영역을 내부 API로 각각 6회 읽었다. 07의 약 363 MiB 원본을 분할하지 않고 25쪽을 직접 열었으며, 10은 원본 3쪽을 읽었다. 두 입력 모두 원본 지문과 페이지 번호를 반환했고 판독 블록의 좌표가 요청 영역에 대응하는지 확인했다.

| 대상 | 원문 대조 | API 응답 시간 |
|---|---|---|
| 07 25쪽 이식수목 집계 | 표 제목과 수량 대조 4건 일치 | 두 프로세스의 첫 요청 2.14~2.18초. 이후 0.78~1.05초 |
| 10 3쪽 수질 요약 | 범위·단위·불검출 3건 일치. 항목명 `BOD`를 `B0D`로 판독 | 0.59~1.02초 |

캐시에서 GPU 모델을 올리는 데 6.47~14.35초가 걸렸다. 위 응답 시간은 모델을 올린 뒤 측정했다. 실제 페이지 두 쪽에 대한 대조이며 문서 전체 정확도를 의미하지 않는다. 판독 텍스트의 항목명이나 수치를 자동 보정하지 않는다.
