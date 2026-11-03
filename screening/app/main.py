from contextlib import asynccontextmanager

from fastapi import FastAPI

from app.config import load_settings
from app.pdf_models import ScreenRequest, ScreenResponse, PageRequest
from app.pdf_screen import screen_pdf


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


@app.post("/screen/page")
def page_image(req: PageRequest):
    from fastapi import HTTPException
    from fastapi.responses import Response
    from app.pdf_screen import resolve_pdf, AnalysisError
    from app.pdf_vision import images_for_pdf
    try:
        path = resolve_pdf(req.filePath, req.fileName, app.state.settings.upload_dir)
        image = images_for_pdf(path, req.page)[req.page]
        return Response(content=image, media_type="image/jpeg", headers={"Cache-Control": "no-store"})
    except AnalysisError as e:
        raise HTTPException(status_code=404 if e.code in {"PAGE_NOT_FOUND","FILE_UNAVAILABLE"} else 422, detail=e.code) from None


from app.company_review import ReviewRequest, ReviewResponse, review_company


@app.post("/review", response_model=ReviewResponse)
def company_review(req: ReviewRequest) -> ReviewResponse:
    return review_company(req, app.state.settings)
