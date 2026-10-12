#!/usr/bin/env bash
# EC2에 GitLab Runner 설치 + 등록 (docker executor)
# 사용법: bash scripts/install-runner.sh <REGISTRATION_TOKEN>
# 토큰 위치: GitLab 프로젝트 > Settings > CI/CD > Runners > New project runner
set -euo pipefail
TOKEN="${1:?registration token required}"
GITLAB_URL="${GITLAB_URL:-https://lab.ssafy.com/}"

curl -L "https://packages.gitlab.com/install/repositories/runner/gitlab-runner/script.deb.sh" | sudo bash
sudo apt-get install -y gitlab-runner

sudo gitlab-runner register \
  --non-interactive \
  --url "$GITLAB_URL" \
  --token "$TOKEN" \
  --executor docker \
  --docker-image "alpine:3.20" \
  --docker-privileged \
  --docker-volumes "/certs/client" \
  --docker-volumes "/var/run/docker.sock:/var/run/docker.sock" \
  --description "S15P31C107-ec2-runner"

sudo gitlab-runner start
sudo gitlab-runner status
