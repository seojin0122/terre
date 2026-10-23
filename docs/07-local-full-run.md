# 07. 개인 PC에서 Docker Compose 로 전체 띄우기 (S15P31C107-95)

서버에 올리기 전에 서비스 5개(db · redis · backend · screening · web)가 함께 뜨고 서로 연결되는지 개인 PC에서 확인하는 절차. 서버에서도 같은 순서로 띄운다.

## 준비물
- Docker Desktop (Windows 는 WSL 2 또는 Hyper-V 백엔드, 아래 "막힌 곳" 참고)
- 메모리 여유 4GB 이상 (backend 1~2GB, db 0.5~1GB, redis·screening·web 소량)
- 레포 루트의 `.env`

## 1. .env 만들기
```bash
cp .env.example .env
```
반드시 채울 값:

| 키 | 값 |
|---|---|
| `JWT_SECRET` | 32바이트 이상 무작위 문자열. 예: `python -c "import secrets;print(secrets.token_urlsafe(48))"` |
| `POSTGRES_PASSWORD` | 아무 비밀번호 (로컬용) |
| `ADMIN_PASSWORD` | 아직 쓰지 않음 (관리자 자동 생성 전). 비워 둬도 됨 |

`.env` 는 Git 에 올라가지 않는다 (.gitignore).

## 2. 띄우기
```bash
docker compose --env-file .env --profile app up -d --build
docker compose --env-file .env --profile app ps          # 5개 모두 running, db·redis 는 healthy
```
처음은 이미지 빌드 때문에 5~10분 걸린다. 순서는 compose 가 정한다: db·redis 가 healthy 가 된 뒤 backend, 그다음 web. screening 은 독립적으로 뜬다.

## 3. 확인
| 확인 | 명령·주소 | 기대 결과 |
|---|---|---|
| 화면 | 브라우저 `http://localhost:8088` | 로그인 화면 |
| /api 연결 | `curl -i http://localhost:8088/api/v1/ping` (없으면 다른 공개 API) | web 의 nginx 가 backend 로 넘겨 응답 |
| backend 상태 | `docker compose --env-file .env --profile app exec -T screening python -c "import urllib.request;print(urllib.request.urlopen('http://backend:8080/actuator/health',timeout=10).read().decode())"` | HTTP 200, `"status":"UP"` |
| Flyway 적용 | `docker compose --env-file .env logs backend \| grep -i flyway` | `Successfully applied N migrations` 또는 `up to date` |
| DB 접속 | `docker compose --env-file .env exec db psql -U terre -d terre -c "\dt"` | 테이블 목록 |
| Redis 접속 | `docker compose --env-file .env exec redis redis-cli ping` | `PONG` |

`/actuator/health` 는 backend 가 screening 의 `/health` 를 같이 확인한다. screening 이 아직 안 떴으면 503(DOWN)이 정상이고, 잠시 뒤 다시 확인한다.

## 3-1. 로그인해 보기 (테스트 계정)
backend 에는 아직 회원가입·관리자 자동 생성이 없어 member 테이블이 비어 있다. 개발 PC 에서만 아래로 계정을 넣는다 (운영 서버에는 넣지 않는다).

```bash
# 1) 비밀번호 해시 (BCrypt). Python bcrypt 가 없으면: pip install bcrypt
python -c "import bcrypt;print(bcrypt.hashpw(b'<비밀번호>', bcrypt.gensalt(10)).decode())"
# 2) 조직 1개 + 역할별 계정 3개 (:'h' 자리에 위 해시)
docker compose --env-file .env --profile app exec -T db psql -U terre -d terre -v h='<해시>' <<'SQL'
insert into organization (name, plan, contract_status) values ('테스트 기업', 'PRO', 'ACTIVE');
insert into member (org_id, email, password_hash, name, department, role, status, onboarded_at) values
 (null, 'admin@terre.local',      :'h', '테스트 관리자',     '운영',   'ADMIN',      'ACTIVE', now()),
 (null, 'consultant@terre.local', :'h', '테스트 컨설턴트',   '컨설팅', 'CONSULTANT', 'ACTIVE', now()),
 ((select id from organization where name='테스트 기업'), 'corp@terre.local', :'h', '테스트 기업담당자', 'ESG팀', 'CORP', 'ACTIVE', now());
SQL
```
브라우저 `http://localhost:8088` 에서 `admin@terre.local` / 위에서 정한 `<비밀번호>` 로 로그인. 비밀번호는 각자 정하고 문서·채팅에 적지 않는다. 상태가 `DISABLED` 이면 로그인이 거부되므로 `ACTIVE` 로 넣는다.

## 4. 내리기
```bash
docker compose --env-file .env --profile app down        # 컨테이너만 (데이터 볼륨 유지)
docker compose --env-file .env --profile app down -v     # 볼륨까지 삭제 (DB 초기화)
```

## 5. 막힌 곳 · 고친 곳 기록

| 날짜 | 환경 | 막힌 곳 | 원인 | 해결 |
|---|---|---|---|---|
| 2026-10-21 | SSAFY 지급 PC (Windows 11, 관리자 권한 없음) | Docker Desktop 이 시작되지 않음 | WSL 미설치. Hyper-V 엔진으로 바꿔도 `docker-users` 로컬 그룹이 없어 시작 거부 ("No mapping between account names and security IDs") | 둘 다 관리자 권한 필요. 관리자 PowerShell 에서 `wsl --install` 후 재부팅, 또는 `net localgroup docker-users /add` 와 `net localgroup docker-users <계정> /add`. 권한이 없으면 Docker 가 되는 팀원 PC 에서 진행 |
| 2026-10-21 | 같은 PC, 관리자 권한 확보 후 | Docker Desktop 시작 거부 2종 | `docker-users` 그룹 없음 · 권한 서비스(com.docker.service) 미등록 · 그룹 추가 후에도 로그인 토큰에 미반영 | 관리자 PowerShell: `New-LocalGroup docker-users`, `Add-LocalGroupMember docker-users <계정>`, `New-Service com.docker.service -BinaryPathName '"<DockerDesktop 폴더>\com.docker.service"' -StartupType Automatic` → **재부팅**(그룹 반영). WSL 없이 Hyper-V 엔진(`WslEngineEnabled=false`)으로 기동 |
| 2026-10-21 | 같은 PC | Docker VM 메모리 기본 2GB | Hyper-V 백엔드 기본값 | Docker Desktop 설정 Resources 에서 메모리 8GB · CPU 4 로 올림 (settings-store.json `MemoryMiB`, `Cpus`) |
| 2026-10-21 | 같은 PC | backend 첫 기동 로그에 `extension "postgis" already exists` WARN | postgis 이미지가 확장을 미리 만들어 둠, Flyway V1 이 다시 생성 시도 | 무해. 마이그레이션은 정상 적용 |
| 2026-10-21 | 같은 PC | `curl http://localhost:8088/` 가 0B 로 보임 | curl 측정 표시 문제 | `-H 'Accept-Encoding: identity'` 로 확인하면 390B index.html 정상 |

### 실행 결과 (2026-10-21, Windows 11 · Docker Desktop 4.86 Hyper-V · VM 8GB)

| 항목 | 결과 |
|---|---|
| `docker compose --env-file .env --profile app up -d --build` | 성공, 첫 빌드 3분 44초 |
| `ps` | 5개 running. db · redis · screening healthy (backend · web 은 healthcheck 미정의) |
| backend 기동 | 6.3초. Flyway 9개 마이그레이션 적용, `flyway_schema_history` 9행 모두 success, public 테이블 50개 |
| 화면 `http://localhost:8088` | HTTP 200, index.html 390B, `/assets/*`·`maplibre-gl-worker.mjs` 제공 |
| `/api` 프록시 | `GET /api/v1/ping` → HTTP 401 (backend Spring Security 응답. nginx → backend 연결 확인) |
| `/actuator/health` (컨테이너 내부) | HTTP 200 `{"status":"UP"}` (DB·screening 포함) |
| screening `/health` | `{"status":"ok"}` |
| Redis | `PONG` |
| 메모리 (유휴) | backend 439MB · db 54MB · screening 34MB · redis 8MB · web 5MB |

서버 사양 참고: 유휴 상태 합계 약 550MB. 빌드(Gradle·npm)는 별도로 1~2GB 를 쓰므로 Runner 를 같은 서버에 두면 4GB 이상 권장.

## 6. 서버 기동 결과 (2026-10-22, k15c107.p.ssafy.io)

SSAFY EC2: Ubuntu 24.04 · CPU 4 · 메모리 15GB · 디스크 309GB. `scripts/setup-server.sh` 로 Docker 29.9 설치, UFW 에 80·443·8088 추가 (22 는 기본).

| 항목 | 결과 |
|---|---|
| 소스 | `~/app/repo` 에 develop 클론 (읽기 전용 배포 토큰, 12/1 만료). `.env` 는 `~/app/.env` (600) |
| 빌드·기동 | 서버에서 `IMAGE_TAG=<커밋> docker compose --env-file ~/app/.env --profile app up -d --build`, 약 2분 30초 |
| 이미지 | backend 611MB · screening 204MB · web 76MB, 태그 = 커밋 해시 |
| 서비스 | 5개 running, db · redis · screening healthy. Flyway 9개 적용 |
| 확인 | 내부 `/actuator/health` UP, 외부 `http://k15c107.p.ssafy.io:8088` 200, `/api/v1/ping` 401(프록시 정상), Redis PONG |
| 메모리 (유휴) | backend 475MB · db 52MB · screening 34MB · redis 4MB · web 5MB |

**GitLab Container Registry(lab.ssafy.com:5050)는 개인 PC · EC2 어디서도 접속되지 않는다.** 그래서 이미지를 Registry 에 올리지 않고 서버에서 직접 빌드한다. CI 도 같은 방식이다 (docs/05).

## 7. 서버에서 쓸 실행 순서 (요약)
1. `scripts/setup-server.sh` 로 Docker 설치
2. `~/app/.env` 작성 (운영 값, `COOKIE_SECURE`·`WEB_PORT` 포함)
3. `~/app/repo` 에 develop 클론 (배포 토큰)
4. `cd ~/app/repo && IMAGE_TAG=$(git rev-parse --short HEAD) docker compose --env-file ~/app/.env --profile app up -d --build`
5. 3절의 확인 항목을 같은 순서로 점검 (3-1 테스트 계정은 서버에 넣지 않음)
6. 이후 배포는 CI 가 3~4번을 자동으로 수행 (docs/05)
