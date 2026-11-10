"""Settings read from environment variables.

Settings are read on every call (cheap) so tests can change env vars with monkeypatch.
Secret values (LLM_API_KEY) are never logged or included in repr().
"""
from __future__ import annotations

import logging
import os
import re
from dataclasses import dataclass, field
from pathlib import Path

log = logging.getLogger("screening")

SERVICE_ROOT = Path(__file__).resolve().parents[2]  # .../screening

# rules: 키워드 규칙(기본) · api: 승인된 AI API(운영) · cli: 개발 PC의 AI CLI(개발 전용) · fixture: 저장해 둔 결과(테스트)
VALID_PROVIDERS = ("rules", "api", "cli", "fixture")
VALID_CLIS = ("claude", "codex")


def _int_env(name: str, default: int) -> int:
    raw = os.environ.get(name, "").strip()
    if not raw:
        return default
    try:
        return int(raw)
    except ValueError:
        log.warning("env %s is not an integer, using default %s", name, default)
        return default


@dataclass(frozen=True)
class Settings:
    upload_dir: Path
    max_file_bytes: int
    llm_provider: str
    llm_cli: str
    app_env: str
    llm_api_base: str
    llm_api_key: str = field(repr=False)
    llm_model: str
    llm_timeout_s: int
    llm_chunk_chars: int
    llm_max_chunks: int
    fixture_dir: Path
    # cli 모드에서 개발자 CLI 설정 대신 쓸 모델·추론 강도(비우면 CLI 자기 설정을 그대로 씀)
    llm_cli_model: str = ""
    llm_cli_effort: str = ""

    @property
    def is_production(self) -> bool:
        return self.app_env.lower() in ("production", "prod")


def _safe_arg(value: str, pattern: str) -> str:
    """명령줄 인자로 넘길 값은 정해진 모양만 받는다(아니면 비우고 경고)"""
    value = value.strip()
    if value and not re.fullmatch(pattern, value):
        log.warning("ignored unsafe CLI option value")
        return ""
    return value


def get_settings() -> Settings:
    provider = os.environ.get("LLM_PROVIDER", "rules").strip().lower() or "rules"
    if provider not in VALID_PROVIDERS:
        log.warning("unknown LLM_PROVIDER, falling back to rules")
        provider = "rules"
    cli = os.environ.get("LLM_CLI", "claude").strip().lower() or "claude"
    if cli not in VALID_CLIS:
        log.warning("unknown LLM_CLI, falling back to claude")
        cli = "claude"
    return Settings(
        upload_dir=Path(os.environ.get("UPLOAD_DIR", str(SERVICE_ROOT.parent / "uploads"))),
        max_file_bytes=_int_env("MAX_FILE_MB", 30) * 1024 * 1024,
        llm_provider=provider,
        llm_cli=cli,
        app_env=os.environ.get("APP_ENV", "development").strip(),
        llm_api_base=os.environ.get("LLM_API_BASE", "").strip(),
        llm_api_key=os.environ.get("LLM_API_KEY", os.environ.get("GMS_KEY", "")).strip(),
        llm_model=os.environ.get("LLM_MODEL", "gpt-6-luna").strip() or "gpt-6-luna",
        llm_timeout_s=_int_env("LLM_TIMEOUT_S", 120),
        llm_chunk_chars=_int_env("LLM_CHUNK_CHARS", 24000),
        llm_max_chunks=_int_env("LLM_MAX_CHUNKS", 3),
        fixture_dir=Path(os.environ.get("FIXTURE_DIR", str(SERVICE_ROOT / "fixtures"))),
        llm_cli_model=_safe_arg(os.environ.get("LLM_CLI_MODEL", ""), r"[A-Za-z0-9._:-]{1,60}"),
        llm_cli_effort=_safe_arg(os.environ.get("LLM_CLI_EFFORT", ""), r"minimal|low|medium|high|xhigh"),
    )
