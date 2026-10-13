# 02. GitLab Runner 설정

SSAFY GitLab(lab.ssafy.com)은 공용 Shared Runner가 없거나 제한적이므로 **팀 EC2에 직접 Runner를 설치**한다.

## 1. EC2 기본 세팅
```bash
# 로컬에서
ssh -i key.pem ubuntu@<EC2_IP> 'bash -s' < scripts/setup-server.sh
```
Docker 설치, 방화벽(22/80/443/8088), `~/app` 디렉토리 생성까지 수행.

## 2. Runner 등록 토큰 발급
GitLab 프로젝트 → **Settings → CI/CD → Runners → New project runner**
- Tags: 비워두고 "Run untagged jobs" 체크
- 생성 후 나오는 `glrt-...` 토큰 복사

## 3. Runner 설치/등록
```bash
scp -i key.pem scripts/install-runner.sh ubuntu@<EC2_IP>:~/
ssh -i key.pem ubuntu@<EC2_IP> 'bash ~/install-runner.sh glrt-xxxxxxxx'
```
GitLab Runners 화면에 초록불 뜨면 완료.

그 다음 **Settings → CI/CD → Variables** 에 `CI_RUNNER_READY` = `true` 추가. 이 변수가 없으면 파이프라인이 생성되지 않도록 .gitlab-ci.yml 에 게이트가 걸려 있다. 그리고 **Settings → Merge requests → "Pipelines must succeed"** 를 다시 켠다 (Runner 없는 동안은 꺼 둬야 머지 가능).

## 4. docker:dind 동작 확인
`/etc/gitlab-runner/config.toml` 에서 아래 값 확인:
```toml
[runners.docker]
  privileged = true
  volumes = ["/certs/client", "/var/run/docker.sock:/var/run/docker.sock", "/cache"]
```
변경했으면 `sudo gitlab-runner restart`.

## 5. EC2 사양 참고
- t3.medium(2vCPU/4GB) 이상 권장. t2.micro 는 Gradle 빌드 중 OOM 난다.
- 메모리 부족하면 스왑 추가:
```bash
sudo fallocate -l 4G /swapfile && sudo chmod 600 /swapfile
sudo mkswap /swapfile && sudo swapon /swapfile
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
```

## 6. 자주 나는 문제
| 증상 | 원인 / 해결 |
|------|-------------|
| `Cannot connect to the Docker daemon` | privileged=true 누락, 또는 dind 서비스 미기동 |
| `permission denied ... id_rsa` | `EC2_SSH_KEY` 변수에 줄바꿈 깨짐 → Type Variable, 값 그대로 붙여넣기 |
| `Host key verification failed` | ssh-keyscan 단계에서 `EC2_HOST` 오타 |
| Gradle 빌드 Killed | 메모리 부족 → 스왑 또는 인스턴스 업그레이드 |
