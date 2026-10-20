import os
from dataclasses import dataclass
from pathlib import Path


@dataclass(frozen=True)
class Settings:
    llm_provider: str
    upload_dir: Path


def load_settings() -> Settings:
    provider = os.getenv("LLM_PROVIDER", "rules")
    if provider not in {"rules", "fixture"}:
        raise ValueError("LLM_PROVIDER must be one of: rules, fixture")

    return Settings(
        llm_provider=provider,
        upload_dir=Path(os.getenv("UPLOAD_DIR", "/data/uploads")),
    )
