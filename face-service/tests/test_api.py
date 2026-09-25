from dataclasses import dataclass
from pathlib import Path

from fastapi.testclient import TestClient

from biocapture_face.app import create_app
from biocapture_face.config import Settings
from biocapture_face.engine import Extraction, FaceCountError


@dataclass
class FakeEngine:
    face_count: int = 1
    _ready: bool = False

    @property
    def ready(self) -> bool:
        return self._ready

    def start(self) -> None:
        self._ready = True

    def extract(self, image: bytes) -> Extraction:
        if self.face_count != 1:
            raise FaceCountError(self.face_count)
        return Extraction(embedding=[1.0, 0.0, 0.0, 0.0], detection_score=0.99)


def settings() -> Settings:
    return Settings(
        api_key="0123456789abcdef",
        model_id="test-model",
        model_root=Path("/models"),
        model_file=Path("/models/test.onnx"),
        model_sha256="a" * 64,
        preprocessing_version="test-v1",
        embedding_dimension=4,
        max_image_bytes=8,
    )


def test_health_and_embedding_contract() -> None:
    app = create_app(settings(), FakeEngine())
    with TestClient(app) as client:
        health = client.get("/health")
        assert health.status_code == 200
        assert health.json()["status"] == "ready"

        response = client.post(
            "/v1/embeddings",
            headers={"Authorization": "Bearer 0123456789abcdef"},
            files={"image": ("face.png", b"image", "image/png")},
        )
        assert response.status_code == 200
        assert response.json()["dimension"] == 4
        assert response.json()["model_digest"] == "a" * 64


def test_auth_limit_and_face_count() -> None:
    engine = FakeEngine(face_count=2)
    app = create_app(settings(), engine)
    with TestClient(app) as client:
        unauthorized = client.post(
            "/v1/embeddings",
            files={"image": ("face.png", b"image", "image/png")},
        )
        assert unauthorized.status_code == 401

        too_large = client.post(
            "/v1/embeddings",
            headers={"Authorization": "Bearer 0123456789abcdef"},
            files={"image": ("face.png", b"123456789", "image/png")},
        )
        assert too_large.status_code == 413

        multiple = client.post(
            "/v1/embeddings",
            headers={"Authorization": "Bearer 0123456789abcdef"},
            files={"image": ("face.png", b"image", "image/png")},
        )
        assert multiple.status_code == 400
        assert multiple.json()["status"] == 400