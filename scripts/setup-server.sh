#!/usr/bin/env bash
# EC2(Ubuntu 22.04/24.04) 최초 1회 세팅 스크립트
# 사용법: ssh ubuntu@EC2 'bash -s' < scripts/setup-server.sh
set -euo pipefail

echo "[1/5] 패키지 업데이트"
sudo apt-get update -y && sudo apt-get upgrade -y
sudo apt-get install -y ca-certificates curl gnupg lsb-release ufw

echo "[2/5] Docker 설치"
if ! command -v docker >/dev/null; then
  curl -fsSL https://get.docker.com | sudo sh
  sudo usermod -aG docker "$USER"
fi

echo "[3/5] 앱 디렉토리 생성"
mkdir -p ~/app/scripts ~/app/data/tiles ~/app/backups
[ -f ~/app/.env ] || echo "# .env.example 참고해서 채우세요" > ~/app/.env

echo "[4/5] 방화벽"
sudo ufw allow OpenSSH
sudo ufw allow 80/tcp
sudo ufw allow 443/tcp
sudo ufw allow 8088/tcp   # web 컨테이너 (HTTPS 앞단을 두면 닫아도 됨)
sudo ufw --force enable

echo "[5/5] certbot (도메인 있을 때)"
sudo apt-get install -y certbot nginx
echo "도메인 연결 후: sudo certbot certonly --standalone -d YOUR_DOMAIN"

echo "완료. 재로그인 후 docker 명령이 sudo 없이 동작합니다."
echo "다음: docs/02-runner-setup.md 참고해서 GitLab Runner 등록"
