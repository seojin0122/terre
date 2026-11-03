"""기업 PDF 근거 후보 계약. 항목 정의와 원문은 매 요청에서 받는다."""
from typing import Literal
from pydantic import BaseModel, ConfigDict, Field


class StrictModel(BaseModel):
    model_config = ConfigDict(extra="forbid")


class Indicator(StrictModel):
    id: int = Field(gt=0)
    framework: str = Field(min_length=1, max_length=40)
    code: str = Field(min_length=1, max_length=100)
    name: str = Field(min_length=1, max_length=300)
    requirements: str = Field(max_length=8000)
    inputType: str | None
    siteScoped: bool


class ScreenRequest(StrictModel):
    filePath: str = Field(min_length=1, max_length=1000)
    fileName: str = Field(min_length=1, max_length=300)
    indicators: list[Indicator] = Field(min_length=1, max_length=100)


class Measurement(StrictModel):
    sourceQuote: str = Field(min_length=1, max_length=3000)
    metric: str = Field(min_length=1, max_length=200)
    value: str | None = Field(max_length=60)
    unit: str | None = Field(max_length=80)
    period: str | None = Field(max_length=200)
    scope: str | None = Field(max_length=300)
    kind: Literal["ACTUAL", "BASELINE", "TARGET", "PLANNED", "NOT_MEASURED", "UNKNOWN"]
    aggregation: str | None = Field(max_length=300)


class VisualEvidence(StrictModel):
    page: int = Field(gt=0)
    observation: str = Field(min_length=1, max_length=3000)
    transcribedText: str | None = Field(max_length=3000)


class Candidate(StrictModel):
    indicatorId: int = Field(gt=0)
    page: int = Field(gt=0)
    quote: str = Field(max_length=6000)
    valueText: str = Field(min_length=1, max_length=6000)
    statementKind: Literal["DOCUMENTED", "NEGATIVE", "PLANNED", "NOT_MEASURED", "UNCLEAR"]
    period: str | None = Field(max_length=200)
    scope: str | None = Field(max_length=300)
    measurements: list[Measurement] = Field(max_length=50)
    evidenceType: Literal["TEXT", "IMAGE", "MIXED"] = "TEXT"
    visualEvidence: list[VisualEvidence] = Field(default_factory=list, max_length=20)


class Extraction(StrictModel):
    candidates: list[Candidate] = Field(max_length=300)


class ScreenResponse(StrictModel):
    status: Literal["SUCCEEDED", "NO_EVIDENCE", "NO_TEXT", "UNSUPPORTED", "INVALID_FILE", "FAILED"]
    extractor: str
    pageCount: int
    candidates: list[Candidate]
    warnings: list[str]
    errorCode: str | None


class PageRequest(StrictModel):
    filePath: str = Field(min_length=1, max_length=1000)
    fileName: str = Field(min_length=1, max_length=300)
    page: int = Field(gt=0, le=100)
    expectedSha256: str | None = Field(default=None, pattern=r"^[0-9a-f]{64}$")
