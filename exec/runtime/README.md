# 제출용 독립 환경 실행

이 폴더는 기존 운영 Compose에 덧붙이는 override가 아니라 **독립 실행 묶음**이다. 운영 `terre-service` 프로젝트·운영 DB·회원·원본 볼륨을 사용하지 않는다. 포팅 설명 전체는 [01번 매뉴얼](../01_빌드_배포_포팅매뉴얼.md), 덤프 현황·실복원 결과는 [03번 문서](../03_DB_덤프_복원_준비.md)를 따른다.

## 파일

| 파일 | 역할 |
|---|---|
| `compose.submission.yml` | 루프백 포트·독립 볼륨의 DB/Redis/RustFS와 동일 소스 앱 |
| `Restore-Submission.ps1` | Windows PowerShell 5.1+/PowerShell 7 실행 진입점 |
| `restore-submission.sh` | Linux Bash 실행 진입점 |
| `restore_submission.py` | Python 3.12 표준 라이브러리 공통 검사·복원·기동 실행기 |
| `source-build-tree.json` | 소스 `ed1a4d38`의 앱 빌드 파일 1,512개 Git blob 지문. 저장소의 공개 예시만 포함하며 실제 환경파일은 허용하지 않음 |

## 준비물

1. Python 3.12, 로컬 Docker Engine/Compose. 기본 이미지가 없으면 Docker Hub와 패키지 저장소에 연결할 수 있어야 한다.
2. 이 `exec/`를 포함한 제출 버전의 깨끗한 clone. 앱 빌드 파일이 `ed1a4d38e29736fcdf9a1bda4aaa61c397fc0715`과 같아야 한다. 해당 앱 SHA의 archive를 쓰는 경우 이 `exec/`는 별도로 보관한다.
3. `exec/db/terre_submission_20261117.dump`와 같은 디렉터리의 `SHA256SUMS`.
4. **exec와 소스 디렉터리 밖**에 만든 새 환경파일. 운영 환경파일은 사용하지 않는다.
5. 쓰지 않는 프로젝트명·네 포트. 프로젝트명은 `terre-submit-` 또는 `terre-restore-`로 시작한다.

## 환경파일 자리표시자

아래는 실제 자격값이 아니다. `<...>`를 별도 생성한 교육용 값으로 채우며 파일은 비공개로 보관한다. Windows 경로는 Compose가 해석할 수 있도록 `/`를 사용한다. Linux에서는 `TERRE_SOURCE_DIR=/srv/terre-source`처럼 변경한다. 환경파일은 자동 생성·덮어쓰기하지 않는다.

```dotenv
TERRE_SOURCE_DIR=C:/Terre/S15P31C107
TERRE_IMAGE_PREFIX=terre-submission
TERRE_SOURCE_TAG=ed1a4d38
POSTGRES_DB=terre_submission_20261117
POSTGRES_USER=<교육용 DB 사용자>
POSTGRES_PASSWORD=<교육용 DB 비밀번호>
JWT_SECRET=<새로 생성한 UTF-8 32바이트 이상 비밀값>
STORAGE_ACCESS_KEY=<교육용 저장소 접근값>
STORAGE_SECRET_KEY=<교육용 저장소 비밀값>
STORAGE_BUCKET=terre-submission-uploads
WEB_PORT=8490
DB_PORT=5499
REDIS_PORT=6499
STORAGE_PORT=9499
```

환경파일에 운영 키를 넣지 않는다. 이 Compose는 GMS·VWorld·OCR를 명시적으로 비활성화하며, 본래 Compose나 환경 전체를 가져오지 않는다. `COOKIE_SECURE=false`는 로컬 HTTP 전용이다. 공개 HTTPS 서비스로 배포하는 설정이 아니다.

## 실행

경로를 맞춘 뒤 먼저 `-PreflightOnly`/`--preflight-only`로 검사하고, 같은 명령에서 검사 전용 옵션을 빼고 실행한다. 전체 예시는 [포팅 매뉴얼 0절](../01_빌드_배포_포팅매뉴얼.md)에 있다. Bash 래퍼는 Python 실행기의 동일한 `--옵션`을 받는다.

동작 순서:

1. 소스 지문, custom dump 헤더·SHA256, 로컬 Docker endpoint를 확인한다.
2. 명시한 프로젝트의 기존 컨테이너·볼륨·네트워크가 없고 네 포트가 비어 있는지 검사한다. 실제 복원은 Docker가 원자적으로 생성하는 프로젝트별 예약 컨테이너로 선점한 뒤 자원·포트를 다시 검사한다. 서로 다른 환경파일·셸에서 같은 프로젝트명으로 실행해도 한 실행만 진행한다. 검사 전용은 선점하지 않는다.
3. 새 DB·Redis·저장소만 기동한다. PostGIS 컨테이너의 초기 DB는 `postgres`로 고정한다. 그 DB에서 대상 `terre_submission_20261117`이 없는지 확인하고 `TEMPLATE template0`로 새 빈 대상 DB를 만든다. 기존 DB를 삭제하거나 초기 확장 스키마를 비우지 않는다.
4. `pg_restore --single-transaction --exit-on-error --no-owner --no-privileges`로 복원한다.
5. 회원 3명·기업 1개·사업장 2개와 역할별 1명을 확인한다.
6. 교육용 3개 계정만 새 비밀번호로 바꾼다. DB명·총 회원 수·정확한 이메일과 역할·활성 상태 가드가 맞아야 진행한다. `pgcrypto`의 bcrypt를 사용하며 비밀번호는 psql 표준입력으로만 전달한다.
7. 검증된 소스에서 세 앱 이미지를 항상 빌드한 뒤 기동한다. 태그만 보고 이미지를 재사용하는 옵션은 제공하지 않는다. Docker의 동일 입력 빌드 캐시는 사용할 수 있다.
8. 기본 HTTP·DB 메타데이터를 대조하고 환경파일 옆 `<프로젝트명>-restore-report.json`에 비밀값 없는 결과를 저장한다. 성공·실패·키보드 중단 시 자신이 생성한 예약 컨테이너만 정확한 ID로 해제한다. 앱·DB·볼륨은 지우지 않는다.

이미 존재하는 프로젝트를 초기화하거나 반복 복원하는 기능은 없다. 중간 실패 시 기존/새 자원을 자동 삭제하지 않는다. 삭제·덮어쓰기·현재 포트 점유 프로세스 종료·원격 Docker 접속은 지원하지 않는다. HTTP 확인은 로그인 화면 200·미인증 API 401까지이며 실제 역할별 로그인과 업무 흐름은 [시연 시나리오](../04_시연_시나리오.md)로 확인한다.

프로젝트 선점에는 공식 `alpine:3.22` 이미지를 사용한다. 예약 컨테이너는 실행하지 않고 포트·환경파일·데이터 볼륨도 연결하지 않는다. 프로세스를 강제 종료하거나 PC가 꺼지면 `terre-submission-lock-<프로젝트명>`이 남을 수 있다. 실행 중인 복원이 없는지 먼저 확인하고 해당 예약만 운영자가 정리한다. 다른 실행의 예약을 자동 탈취하지 않는다.

PostGIS 이미지가 처음부터 만든 DB에는 `tiger`·`topology` 등이 존재할 수 있으므로 여기에 full dump를 바로 복원하지 않는다. 제출 실행기는 확장 없는 `template0`에서 새 대상 DB를 만들고 그곳에만 복원한다. 환경파일의 `POSTGRES_DB`는 backend가 연결할 대상 이름이며 DB 컨테이너의 bootstrap 이름을 바꾸지 않는다.

## 교육용 로그인

계정명은 아래와 같고, 암호는 **복원 실행 때 직접 정한 새 암호**다. 운영 비밀번호를 재사용하지 않는다.

- 관리자: `admin@demo.terre.test`
- 컨설턴트: `consultant@demo.terre.test`
- 기업 담당자: `corp@demo.terre.test`

비대화형 검증은 `-DemoAccessFile`/`--demo-access-file`로 exec·소스 밖 비공개 JSON을 받을 수 있다. 구조는 `password` 문자열과 `accounts` 객체이며, `accounts`에는 `ADMIN`·`CONSULTANT`·`CORP`를 위 계정명에 정확히 연결한다. 실제 암호를 이 폴더에 넣거나 명령 인수·공유 로그에 쓰지 않는다. 대화형 입력이 없는 터미널에서는 안전을 위해 입력 대신 비공개 파일을 요구한다.

## 검증 범위

Python 인수 도움말 실행, PowerShell 문법 분석, Bash `-n`, 소스 archive 1,512개 파일의 지문 대조를 수행했다. 이와 별도로 Windows에서 실제 빌드·DB 복원·역할별 로그인과 업무 흐름까지 검증했다. [실행 결과](../verification/검증결과.md)에 정적 확인과 실제 실행 범위를 구분해 기록했다.
