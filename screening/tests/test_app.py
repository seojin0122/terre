from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from app.config import load_settings
from app.main import app


@pytest.fixture(autouse=True)
def clean_environment(monkeypatch):
    monkeypatch.delenv("LLM_PROVIDER", raising=False)
    monkeypatch.delenv("UPLOAD_DIR", raising=False)


def test_default_settings():
    settings = load_settings()

    assert settings.llm_provider == "rules"
    assert settings.upload_dir == Path("/data/uploads")


def test_startup_reads_environment(monkeypatch, tmp_path):
    upload_dir = tmp_path / "uploads"
    monkeypatch.setenv("LLM_PROVIDER", "fixture")
    monkeypatch.setenv("UPLOAD_DIR", str(upload_dir))

    with TestClient(app) as client:
        assert app.state.settings.llm_provider == "fixture"
        assert app.state.settings.upload_dir == upload_dir
        response = client.get("/health")

    assert response.status_code == 200
    assert response.json() == {"status": "ok"}
    assert not upload_dir.exists()


def test_health_with_default_provider():
    with TestClient(app) as client:
        response = client.get("/health")

    assert response.status_code == 200
    assert response.json() == {"status": "ok"}


@pytest.mark.parametrize("provider", ["api", "unknown", ""])
def test_invalid_provider_prevents_startup(monkeypatch, provider):
    monkeypatch.setenv("LLM_PROVIDER", provider)

    with pytest.raises(ValueError, match="LLM_PROVIDER must be one of: rules, fixture"):
        with TestClient(app):
            pytest.fail("잘못된 설정으로 앱이 시작됨")
