#!/usr/bin/env bash
# 홈서버 배포 (Docker): 게임 서버를 컨테이너로 실행. 재부팅 시 Docker가 자동으로 다시 띄운다 (restart: unless-stopped).
# - 계정·전적 SQLite DB와 AI 지갑·사용량은 Docker 볼륨 virus-poker_vp-data 에 남는다 (이미지를 다시 빌드해도 유지).
# - 외부 공개용 cloudflared 규칙은 cloudflared-ingress.yml 을 /etc/cloudflared/config.yml 에 직접 추가한다
#   (같은 터널을 쓰는 다른 서비스 설정을 덮어쓰지 않도록 자동화하지 않음).
# - 예전 systemd 방식(virus-poker.service)으로 돌고 있으면 포트 8000이 겹치므로 먼저 멈추고 자동 시작을 끈다.
set -euo pipefail
cd "$(dirname "$0")/.."
if systemctl is-enabled --quiet virus-poker 2>/dev/null || systemctl is-active --quiet virus-poker 2>/dev/null; then
    sudo systemctl disable --now virus-poker
fi
docker compose up -d --build
for _ in $(seq 1 20); do
    curl -fsS http://127.0.0.1:8000/health && echo && break
    sleep 1
done
docker compose ps
