# OCR 작업자 운영 (S15P31C107-120)

배포 API 이미지에는 Paddle이 없다. 이미지 업로드가 성공해도 글자 읽기는 별도 OCR 작업자가 있어야 완료된다. `docker-compose.ocr.yml`은 서버 CPU에서 작업자 한 개를 계속 실행하는 묶음이다. 개발 PC가 꺼져도 서버 작업자는 유지된다.

## 구성

- 메인 앱과 다른 Compose 프로젝트 `terre-ocr`, 별도 `ocr` 프로필을 사용한다. 앱의 평소 배포와 `--remove-orphans`가 이 작업자를 지우지 않는다.
- 공개 HTTPS의 기존 임대 기반 OCR API만 사용한다. DB·Redis·오브젝트 저장소에 직접 접속하거나 원본 볼륨을 공유하지 않는다. 파일은 유효한 임대가 있을 때만 받고 지문을 검사하며, 처리 뒤 임시 파일을 지운다.
- 동시 처리 한 건, CPU 1.5개, Paddle 추론 스레드 2개, 메모리 상한 4GiB다. 모델 캐시는 `terre-ocr_ocr-models` 볼륨에 보존하고 원본은 메모리 임시 파일시스템에만 둔다.
- PaddlePaddle CPU `3.2.2`, PaddleOCR `3.7.0`을 사용한다. 기존 한국어 `PP-OCRv5_server_det`와 `korean_PP-OCRv5_mobile_rec` 모델을 유지한다. 사진의 의미 해석이나 외부 LLM 호출은 하지 않는다.
- 컨테이너가 비정상 종료되면 다시 실행된다. 운영자가 명시적으로 중지한 컨테이너는 그대로 중지된다. 서버가 재부팅되면 Docker의 재시작 정책에 따라 다시 켜진다.

## 준비와 연결

1. 메인 앱의 보관 중인 환경 파일에 충분히 긴 임의의 `OCR_WORKER_TOKEN`을 준비한다. 백엔드와 작업자가 같은 값을 사용해야 한다. 비밀값은 명령행 인수·로그·Git에 넣지 않는다. 이 문서에는 실제 값을 적지 않는다.
2. 백엔드는 시작할 때 토큰을 읽는다. 코드 배포 때 동일 환경 파일을 전달하거나, 현재 실행 이미지 태그를 확인한 후 백엔드만 재생성한다. DB·Redis·원본 볼륨은 초기화하지 않는다.
3. 저장소 루트에서 작업자 이미지를 빌드한다. 빌드에는 토큰이나 고객 파일을 전달하지 않는다. 모델 준비도 빌드 중 수행한다.

```sh
docker compose -f docker-compose.ocr.yml --env-file /home/ubuntu/app/.env --profile ocr build ocr-worker
```

4. 같은 환경 파일로 작업자를 실행한다. `RENEWAL_OCR_BASE_URL`은 인증서 검증이 가능한 Terre의 HTTPS 원점이어야 한다. 포트나 경로만 다른 임의 주소, 평문 HTTP, 인증서 검증 우회는 사용하지 않는다.

```sh
docker compose -f docker-compose.ocr.yml --env-file /home/ubuntu/app/.env --profile ocr up -d --no-build ocr-worker
docker compose -f docker-compose.ocr.yml --env-file /home/ubuntu/app/.env --profile ocr ps
```

`OCR_WORKER_IMAGE`로 사전에 검증한 이미지 태그를 지정할 수 있다. 환경 파일의 나머지 앱 설정은 작업자 컨테이너에 전달되지 않는다. 작업자에는 원점과 OCR 전용 토큰만 전달된다.

## 동작 검증

1. 새 검증용 문서로 실제 JPG·PNG를 업로드하고 공시 기준을 골라 AI 근거 찾기를 한 번 요청한다. 작업자는 내부 단계로 글자를 읽는다. 완료 상태뿐 아니라 후보 인용문, 좌표, 원본 지문과 페이지, 공시 항목 연결 및 OCR 대조 상태를 확인한다. 예전 글자 읽기 이력도 계속 열리는지 확인한다.
2. 글자층이 없는 PDF도 분석한다. AI 후보 추출의 완료와 OCR 원문 대조 완료를 구분하고, 원문에 있는 인용은 `OCR_MATCHED`가 되는지 확인한다. OCR로 확인하지 못한 후보를 검증 완료나 승인으로 바꾸지 않는다.
3. 정상 텍스트 PDF는 기존 방식대로 분석되는지 확인한다. 예전 근거와 승인은 바꾸지 않는다.
4. 시작한 컨테이너가 실제로 작업을 완료했는지 구조화된 작업 번호/완료 로그와 API 결과를 대조한다. 단순 `running`은 인증·모델·원문 대조의 성공을 뜻하지 않는다.

토큰이 없으면 작업자는 시작하지 않는다. 토큰이 맞지 않거나 HTTPS에 연결할 수 없으면 원문을 받지 못하고 재접속한다. 새 토큰을 넣었더라도 백엔드를 재생성하지 않으면 적용되지 않는다. 원문이나 키가 들어갈 수 있으므로 환경 전체·원시 HTTP·판독 텍스트 로그를 공유하지 않는다.

작업자는 한 번에 한 쪽씩 처리한다. CPU 처리 시간은 문서·해상도·쪽 수에 따라 늘어나며 대용량 스캔 문서는 GPU보다 오래 걸릴 수 있다. GPU 서버를 배정받으면 기존 임대 프로토콜과 모델을 유지하며 실행 환경을 교체할 수 있다.

## 중지와 복구

```sh
docker compose -f docker-compose.ocr.yml --env-file /home/ubuntu/app/.env --profile ocr stop ocr-worker
docker compose -f docker-compose.ocr.yml --env-file /home/ubuntu/app/.env --profile ocr start ocr-worker
```

실행 중 임대가 만료되거나 취소되면 늦은 결과는 기존 결과를 덮지 않는다. 실패한 이전 문서는 사용자가 해당 분석에서 재시도해야 한다. 환경 연결만으로 모든 과거 실패 분석을 자동 재실행하지 않는다. 모델 캐시 볼륨을 지우는 명령이나 앱 전체 종료 명령은 복구 절차에 필요하지 않다.

## 설치 근거

- [PaddlePaddle 3.2.2 공식 PyPI 배포](https://pypi.org/project/paddlepaddle/3.2.2/): Python 3.12용 Linux x86-64 CPU 휠.
- [PaddleOCR 3.7.0 공식 PyPI 배포](https://pypi.org/project/paddleocr/3.7.0/).
- [PaddleOCR 공식 OCR 실행 인자](https://www.paddleocr.ai/latest/en/version3.x/pipeline_usage/OCR.html): CPU 장치와 `cpu_threads` 설정.
