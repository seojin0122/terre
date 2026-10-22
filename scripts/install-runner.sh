#!/usr/bin/env bash
# EC2 에 GitLab Runner 설치 + 등록 (Runner 2개: 테스트용 docker executor, 배포용 shell executor)
# 사용법: bash scripts/install-runner.sh <DOCKER_RUNNER_TOKEN> <SHELL_RUNNER_TOKEN>
# 토큰: GitLab 프로젝트 > Settings > CI/CD > Runners > New project runner 에서 각각 생성
#   - 테스트용: 태그 docker, "Run untagged" 체크
#   - 배포용:   태그 deploy, "Run untagged" 해제
# Runner 서비스는 ubuntu 계정으로 돌린다 (docker 그룹, ~/app/.env 접근 필요)
set -euo pipefail
TOKEN_DOCKER="${1:?docker runner token required}"
TOKEN_SHELL="${2:?shell runner token required}"
GITLAB_URL="${GITLAB_URL:-https://lab.ssafy.com/}"
RUN_USER="${RUN_USER:-ubuntu}"

if ! command -v gitlab-runner >/dev/null; then
  curl -L "https://packages.gitlab.com/install/repositories/runner/gitlab-runner/script.deb.sh" | sudo bash
  sudo apt-get install -y gitlab-runner
fi

sudo gitlab-runner uninstall >/dev/null 2>&1 || true
sudo -u "$RUN_USER" mkdir -p "/home/$RUN_USER/gitlab-runner"   # 없으면 서비스가 chdir 실패로 바로 죽는다
sudo gitlab-runner install --user "$RUN_USER" --working-directory "/home/$RUN_USER/gitlab-runner"

sudo gitlab-runner register --non-interactive \
  --url "$GITLAB_URL" --token "$TOKEN_DOCKER" \
  --executor docker --docker-image "alpine:3.20" --docker-volumes "/cache" \
  --description "ec2-docker"

sudo gitlab-runner register --non-interactive \
  --url "$GITLAB_URL" --token "$TOKEN_SHELL" \
  --executor shell \
  --description "ec2-shell-deploy"

sudo sed -i 's/^concurrent = .*/concurrent = 2/' /etc/gitlab-runner/config.toml
sudo gitlab-runner restart
sudo gitlab-runner verify
echo "다음: GitLab Settings → CI/CD → Variables 에 CI_RUNNER_READY = true 추가 (docs/02)"
