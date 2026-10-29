# 바이러스 포커 게임 서버 이미지. 실행은 docker-compose.yml 참고.
FROM python:3.13-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    PIP_DISABLE_PIP_VERSION_CHECK=1

WORKDIR /app

COPY requirements.txt requirements-ai.txt ./
RUN pip install -r requirements.txt -r requirements-ai.txt

COPY app.py PROTOCOL.md ./
COPY virus_poker ./virus_poker
COPY scripts ./scripts

# root가 아닌 사용자로 실행. data/(계정 DB, AI 지갑·사용량)는 볼륨으로 마운트되며 이 사용자 소유로 만들어진다.
RUN useradd --uid 10001 --no-create-home --shell /usr/sbin/nologin app \
    && mkdir -p /app/data && chown app:app /app/data
USER app

EXPOSE 8000
HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
    CMD python -c "import urllib.request,sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8000/health', timeout=4).status == 200 else 1)"

# 방/세션이 메모리에 있으므로 워커는 1개만. 컨테이너 안에서는 0.0.0.0, 호스트 공개 범위는 compose의 ports가 정한다.
CMD ["uvicorn", "app:app", "--host", "0.0.0.0", "--port", "8000", "--proxy-headers", "--forwarded-allow-ips", "*"]
