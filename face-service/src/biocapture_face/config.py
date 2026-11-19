from pathlib import Path

from pydantic import Field
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_prefix="FACE_", extra="ignore")

    api_key: str = Field(min_length=16)
    model_id: str = Field(min_length=1)
    model_root: Path
    model_file: Path
    model_sha256: str = Field(pattern=r"^[a-fA-F0-9]{64}$")
    preprocessing_version: str = Field(min_length=1)
    embedding_dimension: int = Field(default=512, ge=1)
    max_image_bytes: int = Field(default=5_242_880, ge=1)
    max_image_pixels: int = Field(default=40_000_000, ge=1)
    detection_width: int = Field(default=640, ge=1)
    detection_height: int = Field(default=640, ge=1)
    max_concurrency: int = Field(default=4, ge=1)
    provider: str = "auto"
    # Lado (px) do rosto normalizado (alinhamento ArcFace) devolvido em PNG; múltiplo de 112.
    aligned_face_size: int = Field(default=224, ge=112, le=1120, multiple_of=112)
    # Prova de vida passiva (MiniFASNet) calculada junto com cada embedding.
    liveness_enabled: bool = True
    liveness_model_dir: Path | None = None
    """Pasta com os modelos de vivacidade; padrão: ``<FACE_MODEL_ROOT>/anti_spoof``."""

    @property
    def resolved_liveness_model_dir(self) -> Path:
        return self.liveness_model_dir or self.model_root / "anti_spoof"