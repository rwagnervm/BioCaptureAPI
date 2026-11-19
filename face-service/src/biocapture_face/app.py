from __future__ import annotations

import base64
import io
import logging
import secrets
import threading
from contextlib import asynccontextmanager
from typing import AsyncIterator, Callable

from fastapi import Depends, FastAPI, File, Header, HTTPException, Request, UploadFile
from fastapi.responses import JSONResponse, Response
from PIL import Image

from .config import Settings
from .engine import FaceCountError, FaceEngine, InsightFaceEngine, InvalidImageError
from .liveness import MODEL_ID as LIVENESS_MODEL_ID
from .liveness import LivenessUnavailableError
from .models import (
    EmbeddingResponse,
    FaceBoxModel,
    FacePoseModel,
    FaceQualityModel,
    HealthResponse,
    ProblemDetails,
)
from .quality import FaceQuality

logger = logging.getLogger(__name__)


class EncoderUnavailableError(RuntimeError):
    """Raised when an optional WSQ encoder (e.g. the v3 SDK) is not usable."""


def _encode_v1(payload: bytes) -> bytes:
    from .fingerprint import preprocess_fingerprint

    return _array_to_wsq(preprocess_fingerprint(payload))


def _encode_v2(payload: bytes) -> bytes:
    from .fingerprint_v2 import preprocess_fingerprint_v2

    return _array_to_wsq(preprocess_fingerprint_v2(payload))


def _encode_v3(payload: bytes) -> bytes:
    from .fingerprint_v3 import preprocess_fingerprint_v3

    try:
        return preprocess_fingerprint_v3(payload)
    except RuntimeError as exception:
        # SDK ausente ou licença indisponível: problema do servidor, não da imagem.
        raise EncoderUnavailableError(str(exception)) from exception


def quality_model(quality: FaceQuality | None) -> FaceQualityModel | None:
    if quality is None:
        return None
    return FaceQualityModel(
        face_box=FaceBoxModel(x=quality.box.x, y=quality.box.y, width=quality.box.width, height=quality.box.height),
        image_width=quality.image_width,
        image_height=quality.image_height,
        pose=FacePoseModel(yaw=quality.pose.yaw, pitch=quality.pose.pitch, roll=quality.pose.roll),
        sharpness=quality.sharpness,
        brightness=quality.brightness,
    )


def log_extraction(liveness: float | None, detection: float, quality: FaceQuality | None) -> None:
    """Registro para calibrar os limites (vivacidade, pose, qualidade) com capturas reais."""
    parts = [f"detection={detection:.3f}"]
    if liveness is not None:
        parts.append(f"liveness={liveness:.4f}")
    if quality is not None:
        pose = quality.pose
        parts.append(
            f"yaw={pose.yaw:.1f} pitch={pose.pitch:.1f} roll={pose.roll:.1f} "
            f"face={quality.box.width}x{quality.box.height} sharpness={quality.sharpness:.1f} "
            f"brightness={quality.brightness:.1f}"
        )
    logger.info("face %s", " ".join(parts))


def _array_to_wsq(processed) -> bytes:
    import wsq.WsqImagePlugin  # noqa: F401  (registra o formato WSQ no Pillow)

    output = io.BytesIO()
    Image.fromarray(processed, mode="L").save(output, format="WSQ")
    return output.getvalue()


WSQ_ENCODERS: dict[str, Callable[[bytes], bytes]] = {
    "v1": _encode_v1,
    "v2": _encode_v2,
    "v3": _encode_v3,
}


def create_app(settings: Settings, engine: FaceEngine | None = None) -> FastAPI:
    face_engine = engine or InsightFaceEngine(settings)
    # Limita o trabalho de CPU simultâneo; os handlers síncronos rodam no threadpool
    # do Starlette (até 40 threads), o que sem limite saturaria CPU e memória.
    workers = threading.BoundedSemaphore(settings.max_concurrency)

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

    @app.exception_handler(LivenessUnavailableError)
    async def liveness_unavailable_handler(request: Request, exception: LivenessUnavailableError) -> JSONResponse:
        return problem(request, 422, "Unprocessable Content", str(exception))

    @app.exception_handler(InvalidImageError)
    async def invalid_image_handler(request: Request, exception: InvalidImageError) -> JSONResponse:
        return problem(request, 400, "Bad Request", str(exception))

    def read_limited(image: UploadFile) -> bytes:
        payload = image.file.read(settings.max_image_bytes + 1)
        if len(payload) > settings.max_image_bytes:
            raise HTTPException(status_code=413, detail="Image exceeds configured byte limit")
        return payload

    def check_pixel_limit(payload: bytes) -> None:
        """Lê apenas o cabeçalho da imagem para barrar bombas de descompressão
        antes que o OpenCV aloque o bitmap completo."""
        try:
            with Image.open(io.BytesIO(payload)) as header:
                width, height = header.size
        except Image.DecompressionBombError as exception:
            raise InvalidImageError("Decoded image exceeds pixel limit") from exception
        except Exception as exception:
            raise InvalidImageError("Image is invalid or corrupted") from exception
        if width * height > settings.max_image_pixels:
            raise InvalidImageError("Decoded image exceeds pixel limit")

    @app.get("/health", response_model=HealthResponse)
    async def health() -> HealthResponse:
        if not face_engine.ready:
            raise HTTPException(status_code=503, detail="Model is not ready")
        return HealthResponse(
            status="ready",
            model_id=settings.model_id,
            provider=settings.provider,
            liveness_model=LIVENESS_MODEL_ID if settings.liveness_enabled else None,
        )

    # Handlers com trabalho de CPU são síncronos (def) para rodarem no threadpool
    # e não bloquearem o event loop (que atende /health e as demais requisições).
    @app.post(
        "/v1/embeddings",
        response_model=EmbeddingResponse,
        dependencies=[Depends(authenticate)],
    )
    def embeddings(image: UploadFile = File(...)) -> EmbeddingResponse:
        payload = read_limited(image)
        check_pixel_limit(payload)
        with workers:
            extraction = face_engine.extract(payload)
        log_extraction(extraction.liveness_score, extraction.detection_score, extraction.quality)
        return EmbeddingResponse(
            embedding=extraction.embedding,
            dimension=len(extraction.embedding),
            detection_score=extraction.detection_score,
            model_id=settings.model_id,
            model_digest=settings.model_sha256.lower(),
            preprocessing_version=settings.preprocessing_version,
            liveness_score=extraction.liveness_score,
            liveness_model=None if extraction.liveness_score is None else LIVENESS_MODEL_ID,
            quality=quality_model(extraction.quality),
            aligned_face=None
            if extraction.aligned_face_png is None
            else base64.b64encode(extraction.aligned_face_png).decode("ascii"),
        )

    def encode_wsq(version: str, image: UploadFile) -> Response:
        payload = read_limited(image)
        check_pixel_limit(payload)
        try:
            with workers:
                wsq_bytes = WSQ_ENCODERS[version](payload)
        except InvalidImageError:
            raise
        except ValueError as exception:
            # Mensagens de ValueError são geradas pelo próprio pipeline e descrevem a imagem.
            raise InvalidImageError(f"Fingerprint preprocessing failed: {exception}") from exception
        except EncoderUnavailableError:
            logger.exception("WSQ encoder %s unavailable", version)
            raise HTTPException(status_code=503, detail=f"WSQ encoder {version} is unavailable")
        except Exception:
            logger.exception("WSQ encoding %s failed", version)
            raise HTTPException(status_code=500, detail="Failed to encode fingerprint to WSQ")
        return Response(content=wsq_bytes, media_type="application/octet-stream")

    @app.post("/v1/wsq/encode", dependencies=[Depends(authenticate)])
    def encode_wsq_v1(image: UploadFile = File(...)) -> Response:
        """Adaptive threshold: detecção de pele, CLAHE, binarização, 500x500."""
        return encode_wsq("v1", image)

    @app.post("/v2/wsq/encode", dependencies=[Depends(authenticate)])
    def encode_wsq_v2(image: UploadFile = File(...)) -> Response:
        """Realce de cristas com filtros de Gabor orientados, 500x500."""
        return encode_wsq("v2", image)

    @app.post("/v3/wsq/encode", dependencies=[Depends(authenticate)])
    def encode_wsq_v3(image: UploadFile = File(...)) -> Response:
        """Neurotechnology VeriFinger SDK (opcional)."""
        return encode_wsq("v3", image)

    return app
