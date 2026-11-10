from contextlib import asynccontextmanager
from hashlib import sha256
from tempfile import TemporaryFile

from fastapi import FastAPI, Response

from app.config import load_settings
from app.pdf_ocr import OcrRequest, OcrResponse, extract_pdf_region
from app.pdf_models import ScreenRequest, ScreenResponse, PageRequest
from app.pdf_screen import screen_pdf
from app.species_screen import SpeciesRequest, SpeciesResponse, screen_species


@asynccontextmanager
async def lifespan(app: FastAPI):
    app.state.settings = load_settings()
    yield


app = FastAPI(title="Terre screening", lifespan=lifespan)


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "ok"}


@app.post("/screen", response_model=ScreenResponse)
def screen(req: ScreenRequest) -> ScreenResponse:
    return screen_pdf(req, app.state.settings)


@app.post("/species", response_model=SpeciesResponse)
def species(req: SpeciesRequest) -> SpeciesResponse:
    return screen_species(req, app.state.settings.upload_dir)


@app.post("/screen/page")
def page_image(req: PageRequest):
    from fastapi import HTTPException
    from app.pdf_screen import resolve_pdf, AnalysisError, MAX_BYTES
    from app.pdf_vision import images_for_pdf
    try:
        path = resolve_pdf(req.filePath, req.fileName, app.state.settings.upload_dir, max_bytes=MAX_BYTES)
        if req.expectedSha256 is None:
            image = images_for_pdf(path, req.page)[req.page]
        else:
            # 파일이 바뀌어도 검증한 바이트만 렌더링하고, 큰 파일은 디스크에 임시 복사한다.
            with path.open("rb") as stream, TemporaryFile() as snapshot:
                digest, size = sha256(), 0
                while block := stream.read(1024 * 1024):
                    size += len(block)
                    if size > MAX_BYTES:
                        raise AnalysisError("FILE_UNAVAILABLE")
                    digest.update(block)
                    snapshot.write(block)
                if digest.hexdigest() != req.expectedSha256:
                    raise AnalysisError("FILE_UNAVAILABLE")
                snapshot.seek(0)
                image = images_for_pdf(snapshot, req.page)[req.page]
        return Response(content=image, media_type="image/jpeg", headers={"Cache-Control": "no-store"})
    except OSError:
        raise HTTPException(status_code=404, detail="FILE_UNAVAILABLE") from None
    except AnalysisError as e:
        raise HTTPException(status_code=404 if e.code in {"PAGE_NOT_FOUND","FILE_UNAVAILABLE"} else 422, detail=e.code) from None


from app.company_review import ReviewRequest, ReviewResponse, review_company


@app.post("/review", response_model=ReviewResponse)
def company_review(req: ReviewRequest) -> ReviewResponse:
    return review_company(req, app.state.settings)


@app.post("/ocr", response_model=OcrResponse)
def ocr(req: OcrRequest, response: Response) -> OcrResponse:
    response.headers["Cache-Control"] = "no-store"
    return extract_pdf_region(req, app.state.settings.upload_dir)

# Renewal internal document APIs share approved model settings; existing routes remain intact.
from app.renewal_docai.routes import router as renewal_doc_router
app.include_router(renewal_doc_router)
