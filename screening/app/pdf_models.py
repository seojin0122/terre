"""기업 PDF 근거 후보 계약. 항목 정의와 원문은 매 요청에서 받는다."""
from decimal import Decimal
from typing import Literal
from pydantic import BaseModel, ConfigDict, Field


MAX_PDF_PAGES = 500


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


class EvidenceFact(StrictModel):
    page: int = Field(gt=0)
    quote: str = Field(max_length=6000)
    valueText: str = Field(min_length=1, max_length=6000)
    statementKind: Literal["DOCUMENTED", "NEGATIVE", "PLANNED", "NOT_MEASURED", "UNCLEAR"]
    period: str | None = Field(max_length=200)
    scope: str | None = Field(max_length=300)
    measurements: list[Measurement] = Field(max_length=50)
    evidenceType: Literal["TEXT", "OCR", "IMAGE", "MIXED"] = "TEXT"
    visualEvidence: list[VisualEvidence] = Field(default_factory=list, max_length=20)


class Candidate(EvidenceFact):
    indicatorId: int = Field(gt=0)


class SourceFact(EvidenceFact):
    quote: str = Field(max_length=1800)
    visualEvidence: list[VisualEvidence] = Field(default_factory=list, max_length=4)
    measurements: list[Measurement] = Field(max_length=20)


class FactExtraction(StrictModel):
    facts: list[SourceFact] = Field(max_length=100)


class FactLink(StrictModel):
    factIndex: int = Field(ge=0)
    indicatorId: int = Field(gt=0)


class FactLinks(StrictModel):
    links: list[FactLink] = Field(max_length=300)


class VisualRange(StrictModel):
    metric: str
    lowerBound: Decimal
    upperBound: Decimal
    unit: str
    period: str | None
    page: int
    region: tuple[float, float, float, float] | None
    status: Literal["OCR_MATCHED", "REVIEW_REQUIRED"]


class ScreenCandidate(Candidate):
    visualRanges: list[VisualRange] = Field(default_factory=list, max_length=50)
    ocrRegions: list[tuple[float, float, float, float]] = Field(default_factory=list, max_length=200)


class Extraction(StrictModel):
    candidates: list[Candidate] = Field(max_length=300)
    errorCode: str | None = None


class AnalysisUnit(StrictModel):
    firstPage: int = Field(gt=0, le=MAX_PDF_PAGES)
    lastPage: int = Field(gt=0, le=MAX_PDF_PAGES)
    indicatorIds: list[int] = Field(min_length=1, max_length=100)
    status: Literal["SUCCEEDED", "NO_EVIDENCE", "FAILED"]
    errorCode: str | None
    attempts: int = Field(default=0, ge=0, le=2_147_483_647, exclude_if=lambda value: value == 0)


class Resume(StrictModel):
    candidates: list[ScreenCandidate] = Field(max_length=300)
    units: list[AnalysisUnit] = Field(max_length=10000)


class ScreenRequest(StrictModel):
    filePath: str = Field(min_length=1, max_length=1000)
    fileName: str = Field(min_length=1, max_length=300)
    indicators: list[Indicator] = Field(min_length=1, max_length=100)
    resume: Resume | None = None


class ScreenResponse(StrictModel):
    status: Literal["SUCCEEDED", "PARTIAL", "NO_EVIDENCE", "NO_TEXT", "UNSUPPORTED", "INVALID_FILE", "FAILED"]
    extractor: str
    pageCount: int
    candidates: list[ScreenCandidate]
    warnings: list[str]
    errorCode: str | None
    units: list[AnalysisUnit] = Field(default_factory=list)


class PageRequest(StrictModel):
    filePath: str = Field(min_length=1, max_length=1000)
    fileName: str = Field(min_length=1, max_length=300)
    page: int = Field(gt=0, le=MAX_PDF_PAGES)
    expectedSha256: str | None = Field(default=None, pattern=r"^[0-9a-f]{64}$")
