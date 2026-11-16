"""Resource settings must reach Paddle; GPU deployments keep existing defaults."""
from types import SimpleNamespace
import sys

import pytest

from app.renewal_docai.engine import pdf_ocr


@pytest.fixture
def engine_kwargs(monkeypatch):
    seen = []
    monkeypatch.setitem(sys.modules, "paddleocr", SimpleNamespace(PaddleOCR=lambda **kwargs: seen.append(kwargs)))
    pdf_ocr.paddle_engine.cache_clear()
    yield seen
    pdf_ocr.paddle_engine.cache_clear()


def test_cpu_worker_explicitly_limits_paddle_threads(monkeypatch, engine_kwargs):
    monkeypatch.setenv("OCR_DEVICE", "cpu")
    monkeypatch.setenv("OCR_CPU_THREADS", "2")
    pdf_ocr.paddle_engine()
    assert engine_kwargs[0]["device"] == "cpu"
    assert engine_kwargs[0]["cpu_threads"] == 2


@pytest.mark.parametrize("value", ["0", "9", "invalid"])
def test_invalid_cpu_thread_setting_does_not_initialize_model(monkeypatch, engine_kwargs, value):
    monkeypatch.setenv("OCR_DEVICE", "cpu")
    monkeypatch.setenv("OCR_CPU_THREADS", value)
    with pytest.raises(ValueError):
        pdf_ocr.paddle_engine()
    assert engine_kwargs == []


def test_gpu_worker_keeps_existing_paddle_options(monkeypatch, engine_kwargs):
    monkeypatch.setenv("OCR_DEVICE", "gpu:0")
    monkeypatch.setenv("OCR_CPU_THREADS", "invalid")
    pdf_ocr.paddle_engine()
    assert engine_kwargs[0]["device"] == "gpu:0"
    assert "cpu_threads" not in engine_kwargs[0]
