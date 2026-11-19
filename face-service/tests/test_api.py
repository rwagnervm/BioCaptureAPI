import io
import threading
from dataclasses import dataclass, field
from pathlib import Path

import pytest
from fastapi.testclient import TestClient
from PIL import Image

import biocapture_face.app as app_module
from biocapture_face.app import EncoderUnavailableError, create_app
from biocapture_face.config import Settings
from biocapture_face.engine import Extraction, FaceCountError
from biocapture_face.liveness import LivenessUnavailableError

AUTH = {"Authorization": "Bearer 0123456789abcdef"}


def png(width: int = 4, height: int = 4) -> bytes:
    output = io.BytesIO()
    Image.new("L", (width, height), color=128).save(output, format="PNG")
    return output.getvalue()


@dataclass
class FakeEngine:
    face_count: int = 1
    liveness_score: float | None = 0.87
    liveness_error: bool = False
    _ready: bool = False
    gate: threading.Event | None = None
    entered: threading.Event = field(default_factory=threading.Event)

    @property
    def ready(self) -> bool:
        return self._ready

    def start(self) -> None:
        self._ready = True

    def extract(self, image: bytes) -> Extraction:
        self.entered.set()
        if self.gate is not None:
            self.gate.wait(timeout=5)
        if self.face_count != 1:
            raise FaceCountError(self.face_count)
        if self.liveness_error:
            raise LivenessUnavailableError("Face not found by the liveness detector")
        return Extraction(embedding=[1.0, 0.0, 0.0, 0.0], detection_score=0.99, liveness_score=self.liveness_score)


def settings(**overrides) -> Settings:
    values = dict(
        api_key="0123456789abcdef",
        model_id="test-model",
        model_root=Path("/models"),
        model_file=Path("/models/test.onnx"),
        model_sha256="a" * 64,
        preprocessing_version="test-v1",
        embedding_dimension=4,
        max_image_bytes=1024,
    )
    values.update(overrides)
    return Settings(**values)


def test_health_and_embedding_contract() -> None:
    app = create_app(settings(), FakeEngine())
    with TestClient(app) as client:
        health = client.get("/health")
        assert health.status_code == 200
        assert health.json()["status"] == "ready"

        response = client.post("/v1/embeddings", headers=AUTH, files={"image": ("face.png", png(), "image/png")})
        assert response.status_code == 200
        assert response.json()["dimension"] == 4
        assert response.json()["model_digest"] == "a" * 64
        assert response.json()["liveness_score"] == pytest.approx(0.87)
        assert response.json()["liveness_model"] == "minifasnet-v2+v1se-80x80"
        assert health.json()["liveness_model"] == "minifasnet-v2+v1se-80x80"


def test_liveness_disabled_and_unavailable() -> None:
    app = create_app(settings(liveness_enabled=False), FakeEngine(liveness_score=None))
    with TestClient(app) as client:
        assert client.get("/health").json()["liveness_model"] is None
        response = client.post("/v1/embeddings", headers=AUTH, files={"image": ("face.png", png(), "image/png")})
        assert response.status_code == 200
        assert response.json()["liveness_score"] is None
        assert response.json()["liveness_model"] is None

    app = create_app(settings(), FakeEngine(liveness_error=True))
    with TestClient(app) as client:
        response = client.post("/v1/embeddings", headers=AUTH, files={"image": ("face.png", png(), "image/png")})
        assert response.status_code == 422
        assert response.json()["detail"] == "Face not found by the liveness detector"


def test_auth_limit_and_face_count() -> None:
    engine = FakeEngine(face_count=2)
    app = create_app(settings(max_image_bytes=len(png())), engine)
    with TestClient(app) as client:
        unauthorized = client.post("/v1/embeddings", files={"image": ("face.png", png(), "image/png")})
        assert unauthorized.status_code == 401

        too_large = client.post(
            "/v1/embeddings", headers=AUTH, files={"image": ("face.png", png() + b"x", "image/png")}
        )
        assert too_large.status_code == 413

        multiple = client.post("/v1/embeddings", headers=AUTH, files={"image": ("face.png", png(), "image/png")})
        assert multiple.status_code == 400
        assert multiple.json()["status"] == 400


def test_health_responds_while_extraction_is_running() -> None:
    engine = FakeEngine(gate=threading.Event())
    app = create_app(settings(), engine)
    with TestClient(app) as client:
        worker = threading.Thread(
            target=lambda: client.post(
                "/v1/embeddings", headers=AUTH, files={"image": ("face.png", png(), "image/png")}
            )
        )
        worker.start()
        try:
            assert engine.entered.wait(timeout=5)
            # Com handlers async + trabalho síncrono, o event loop ficaria bloqueado
            # e /health só responderia depois que a extração terminasse.
            statuses: list[int] = []
            probe = threading.Thread(target=lambda: statuses.append(client.get("/health").status_code))
            probe.start()
            probe.join(timeout=2)
            assert statuses == [200]
            assert not engine.gate.is_set()
        finally:
            engine.gate.set()
            worker.join(timeout=5)


@pytest.mark.parametrize("path", ["/v1/embeddings", "/v1/wsq/encode"])
def test_rejects_images_above_pixel_limit_before_decoding(path: str) -> None:
    app = create_app(settings(max_image_pixels=100), FakeEngine())
    with TestClient(app) as client:
        response = client.post(path, headers=AUTH, files={"image": ("big.png", png(20, 20), "image/png")})
        assert response.status_code == 400
        assert response.json()["detail"] == "Decoded image exceeds pixel limit"


def test_rejects_undecodable_fingerprint() -> None:
    app = create_app(settings(), FakeEngine())
    with TestClient(app) as client:
        response = client.post("/v2/wsq/encode", headers=AUTH, files={"image": ("x.png", b"garbage", "image/png")})
        assert response.status_code == 400
        assert response.json()["detail"] == "Image is invalid or corrupted"


def test_wsq_encoding_success_and_error_mapping(monkeypatch: pytest.MonkeyPatch) -> None:
    def ok(_: bytes) -> bytes:
        return b"\xff\xa0wsq"

    def bad_image(_: bytes) -> bytes:
        raise ValueError("Finger region too small to process")

    def unavailable(_: bytes) -> bytes:
        raise EncoderUnavailableError("Neurotechnology SDK Python wrapper is not installed.")

    def crash(_: bytes) -> bytes:
        raise KeyError("internal detail")

    monkeypatch.setitem(app_module.WSQ_ENCODERS, "v1", ok)
    monkeypatch.setitem(app_module.WSQ_ENCODERS, "v2", bad_image)
    monkeypatch.setitem(app_module.WSQ_ENCODERS, "v3", unavailable)
    app = create_app(settings(), FakeEngine())
    with TestClient(app) as client:
        files = {"image": ("f.png", png(), "image/png")}
        unauthorized = client.post("/v1/wsq/encode", files=files)
        assert unauthorized.status_code == 401

        success = client.post("/v1/wsq/encode", headers=AUTH, files=files)
        assert success.status_code == 200
        assert success.content == b"\xff\xa0wsq"

        rejected = client.post("/v2/wsq/encode", headers=AUTH, files=files)
        assert rejected.status_code == 400
        assert "Finger region too small" in rejected.json()["detail"]

        missing_sdk = client.post("/v3/wsq/encode", headers=AUTH, files=files)
        assert missing_sdk.status_code == 503

        monkeypatch.setitem(app_module.WSQ_ENCODERS, "v1", crash)
        failure = client.post("/v1/wsq/encode", headers=AUTH, files=files)
        assert failure.status_code == 500
        assert "internal detail" not in failure.text


def test_real_v1_pipeline_produces_wsq() -> None:
    pytest.importorskip("wsq")
    output = io.BytesIO()
    Image.new("RGB", (200, 200), color=(200, 150, 120)).save(output, format="PNG")
    app = create_app(settings(max_image_bytes=1_000_000), FakeEngine())
    with TestClient(app) as client:
        response = client.post(
            "/v1/wsq/encode", headers=AUTH, files={"image": ("f.png", output.getvalue(), "image/png")}
        )
        assert response.status_code == 200
        assert response.content[:2] == b"\xff\xa0"
