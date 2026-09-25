from pydantic import BaseModel, Field


class EmbeddingResponse(BaseModel):
    embedding: list[float]
    dimension: int
    detection_score: float = Field(ge=0, le=1)
    model_id: str
    model_digest: str
    preprocessing_version: str


class HealthResponse(BaseModel):
    status: str
    model_id: str | None = None
    provider: str | None = None


class ProblemDetails(BaseModel):
    type: str = "about:blank"
    title: str
    status: int
    detail: str
    instance: str