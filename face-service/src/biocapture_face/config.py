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
    provider: str = "CPUExecutionProvider"