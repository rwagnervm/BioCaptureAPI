from __future__ import annotations

import secrets
from contextlib import asynccontextmanager
from typing import AsyncIterator

from fastapi import Depends, FastAPI, File, Header, HTTPException, Request, UploadFile
from fastapi.responses import JSONResponse

from .config import Settings
from .engine import FaceCountError, FaceEngine, InsightFaceEngine, InvalidImageError
from .models import EmbeddingResponse, HealthResponse, ProblemDetails


def create_app(settings: Settings, engine: FaceEngine | None = None) -> FastAPI:
    face_engine = engine or InsightFaceEngine(settings)

    @asynccontextmanager
    async def lifespan(_: FastAPI) -> AsyncIterator[None]:
        face_engine.start()
        yield

    app = FastAPI(title="BioCapture Face Service", version="0.1.0", lifespan=lifespan)

    async def authenticate(authorization: str | None = Header(default=None)) -> None:
        expected = f"Bearer {settings.api_key}"
        if authorization is None or not secrets.compare_digest(authorization, expected):
            raise HTTPException(status_code=401, detail="Authentication required")

    def problem(request: Request, status: int, title: str, detail: str) -> JSONResponse:
        body = ProblemDetails(title=title, status=status, detail=detail, instance=request.url.path)
        return JSONResponse(status_code=status, content=body.model_dump())

    @app.exception_handler(FaceCountError)
    async def face_count_handler(request: Request, exception: FaceCountError) -> JSONResponse:
        return problem(request, 400, "Bad Request", f"Expected exactly one face, found {exception.count}")

    @app.exception_handler(InvalidImageError)
    async def invalid_image_handler(request: Request, exception: InvalidImageError) -> JSONResponse:
        return problem(request, 400, "Bad Request", str(exception))

    @app.get("/health", response_model=HealthResponse)
    async def health() -> HealthResponse:
        if not face_engine.ready:
            raise HTTPException(status_code=503, detail="Model is not ready")
        return HealthResponse(status="ready", model_id=settings.model_id, provider=settings.provider)

    @app.post(
        "/v1/embeddings",
        response_model=EmbeddingResponse,
        dependencies=[Depends(authenticate)],
    )
    async def embeddings(image: UploadFile = File(...)) -> EmbeddingResponse:
        payload = await image.read(settings.max_image_bytes + 1)
        if len(payload) > settings.max_image_bytes:
            raise HTTPException(status_code=413, detail="Image exceeds configured byte limit")
        extraction = face_engine.extract(payload)
        return EmbeddingResponse(
            embedding=extraction.embedding,
            dimension=len(extraction.embedding),
            detection_score=extraction.detection_score,
            model_id=settings.model_id,
            model_digest=settings.model_sha256.lower(),
            preprocessing_version=settings.preprocessing_version,
        )

    return app