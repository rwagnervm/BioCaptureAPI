from pydantic import BaseModel, Field


class FacePoseModel(BaseModel):
    yaw: float
    pitch: float
    roll: float


class FaceBoxModel(BaseModel):
    x: int
    y: int
    width: int
    height: int


class FaceQualityModel(BaseModel):
    face_box: FaceBoxModel
    image_width: int
    image_height: int
    pose: FacePoseModel
    sharpness: float
    brightness: float


class EmbeddingResponse(BaseModel):
    embedding: list[float]
    dimension: int
    detection_score: float = Field(ge=0, le=1)
    model_id: str
    model_digest: str
    preprocessing_version: str
    liveness_score: float | None = Field(default=None, ge=0, le=1)
    """Probabilidade de rosto real (prova de vida passiva); ``None`` quando desligada."""
    liveness_model: str | None = None
    quality: FaceQualityModel | None = None
    aligned_face: str | None = None
    """Rosto normalizado (alinhamento ArcFace) em PNG, base64."""


class HealthResponse(BaseModel):
    status: str
    model_id: str | None = None
    provider: str | None = None
    liveness_model: str | None = None


class ProblemDetails(BaseModel):
    type: str = "about:blank"
    title: str
    status: int
    detail: str
    instance: str