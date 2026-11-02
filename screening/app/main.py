from contextlib import asynccontextmanager

from fastapi import FastAPI

from app.config import load_settings
from app.pdf_models import ScreenRequest, ScreenResponse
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
