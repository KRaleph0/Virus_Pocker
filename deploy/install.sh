#!/usr/bin/env bash
# 홈서버 배포: 게임 서버를 systemd 서비스로 등록하고 재부팅 시 자동 시작.
# 외부 공개용 cloudflared 규칙은 cloudflared-ingress.yml 을 /etc/cloudflared/config.yml 에 직접 추가한 뒤
# `sudo systemctl restart cloudflared` 로 적용한다 (같은 터널을 쓰는 다른 서비스 설정을 덮어쓰지 않도록 자동화하지 않음).
set -euo pipefail
cd "$(dirname "$0")"
sudo cp virus-poker.service /etc/systemd/system/virus-poker.service
sudo systemctl daemon-reload
sudo systemctl enable --now virus-poker
sudo systemctl restart virus-poker
sleep 2
curl -fsS http://127.0.0.1:8000/health && echo
systemctl --no-pager --lines=0 status virus-poker
