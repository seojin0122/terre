# Terre screening service (파일 분석, Python 3.12 FastAPI). 참고 코드와 동일.
# 안쪽 전용: 8000 포트를 바깥에 열지 않는다.
# backend 와 같은 경로(UPLOAD_DIR)로 업로드 볼륨을 공유해야 한다 (backend 가 절대경로를 넘김).
FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    UPLOAD_DIR=/data/uploads \
    LLM_PROVIDER=rules \
    APP_ENV=production

WORKDIR /app

COPY requirements.txt .
RUN grep -v '^pytest' requirements.txt > /tmp/requirements.runtime.txt \
    && pip install --no-cache-dir -r /tmp/requirements.runtime.txt \
    && rm /tmp/requirements.runtime.txt

COPY app ./app
COPY fixtures ./fixtures

RUN useradd --create-home --uid 10001 screening
USER screening

EXPOSE 8000
HEALTHCHECK --interval=30s --timeout=3s --retries=3 \
    CMD python -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:8000/health', timeout=2)"

CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000"]
