import os
from dataclasses import dataclass
from pathlib import Path


@dataclass(frozen=True)
class Settings:
    llm_provider: str
    upload_dir: Path
    llm_api_base: str = ""
    llm_api_key: str = ""
    llm_model: str = "gpt-6-luna"
    analysis_timeout: int = 120


def load_settings() -> Settings:
    provider = os.getenv("LLM_PROVIDER", "rules")
    if provider not in {"rules", "fixture", "api"}:
        raise ValueError("LLM_PROVIDER must be one of: rules, fixture, api")

    return Settings(
        llm_provider=provider,
        upload_dir=Path(os.getenv("UPLOAD_DIR", "/data/uploads")),
        llm_api_base=os.getenv("LLM_API_BASE", "").strip(),
        llm_api_key=os.getenv("LLM_API_KEY", os.getenv("GMS_KEY", "")).strip(),
        llm_model=os.getenv("LLM_MODEL", "gpt-6-luna").strip() or "gpt-6-luna",
    )
