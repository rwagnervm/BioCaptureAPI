import base64
from types import SimpleNamespace

import cv2
import numpy as np
import pytest
from pydantic import ValidationError

from biocapture_face.quality import (
    face_box,
    measure,
    pose_from_insightface,
    sharpness,
    wrap_angle,
)
from test_api import settings


def test_wrap_angle_folds_equivalent_rotations_into_plus_minus_90() -> None:
    assert wrap_angle(10.0) == pytest.approx(10.0)
    assert wrap_angle(-35.0) == pytest.approx(-35.0)
    assert wrap_angle(175.0) == pytest.approx(-5.0)
    assert wrap_angle(-170.0) == pytest.approx(10.0)
    assert wrap_angle(350.0) == pytest.approx(-10.0)


def test_insightface_pose_order_is_pitch_yaw_roll() -> None:
    pose = pose_from_insightface(np.array([-17.3, 29.0, -1.8], dtype=np.float32))
    assert (pose.pitch, pose.yaw, pose.roll) == pytest.approx((-17.3, 29.0, -1.8), abs=1e-4)


def test_face_box_is_clamped_to_the_image() -> None:
    box = face_box(np.array([-10.4, 5.6, 120.2, 300.0]), image_width=100, image_height=200)
    assert (box.x, box.y, box.width, box.height) == (0, 6, 100, 194)


def test_sharpness_drops_with_blur() -> None:
    rng = np.random.default_rng(7)
    texture = rng.integers(0, 256, size=(112, 112), dtype=np.uint8)
    assert sharpness(cv2.GaussianBlur(texture, (0, 0), 3)) < sharpness(texture) / 10


def test_measure_returns_quality_and_aligned_png() -> None:
    rng = np.random.default_rng(3)
    image = rng.integers(0, 256, size=(400, 300, 3), dtype=np.uint8)
    # Cinco pontos (olhos, nariz, cantos da boca) de um rosto frontal em torno de (150, 200).
    kps = np.array([[120, 170], [180, 170], [150, 205], [125, 240], [175, 240]], dtype=np.float32)
    face = SimpleNamespace(bbox=np.array([90, 120, 210, 280]), kps=kps, pose=np.array([2.0, -5.0, 1.0]))

    quality, png = measure(image, face, aligned_size=224)

    assert (quality.image_width, quality.image_height) == (300, 400)
    assert (quality.box.width, quality.box.height) == (120, 160)
    assert (quality.pose.yaw, quality.pose.pitch, quality.pose.roll) == pytest.approx((-5.0, 2.0, 1.0))
    assert 0 <= quality.brightness <= 255
    assert quality.sharpness > 0
    aligned = cv2.imdecode(np.frombuffer(png, np.uint8), cv2.IMREAD_COLOR)
    assert aligned.shape == (224, 224, 3)


def test_measure_requires_pose() -> None:
    face = SimpleNamespace(bbox=np.array([0, 0, 10, 10]), kps=np.zeros((5, 2)), pose=None)
    with pytest.raises(RuntimeError, match="landmark_3d_68"):
        measure(np.zeros((20, 20, 3), dtype=np.uint8), face, aligned_size=112)


def test_aligned_face_size_must_be_multiple_of_112() -> None:
    assert settings(aligned_face_size=336).aligned_face_size == 336
    with pytest.raises(ValidationError):
        settings(aligned_face_size=200)


def test_png_is_base64_in_embedding_response() -> None:
    from fastapi.testclient import TestClient

    from biocapture_face.app import create_app
    from biocapture_face.engine import Extraction
    from biocapture_face.quality import FaceBox, FacePose, FaceQuality
    from test_api import AUTH, FakeEngine, png

    class QualityEngine(FakeEngine):
        def extract(self, image: bytes) -> Extraction:
            return Extraction(
                embedding=[1.0, 0.0, 0.0, 0.0],
                detection_score=0.99,
                liveness_score=0.9,
                quality=FaceQuality(
                    box=FaceBox(1, 2, 30, 40), image_width=64, image_height=80,
                    pose=FacePose(yaw=3.0, pitch=-2.0, roll=1.0), sharpness=210.0, brightness=118.0,
                ),
                aligned_face_png=b"\x89PNG\r\n\x1a\nfake",
            )

    with TestClient(create_app(settings(), QualityEngine())) as client:
        body = client.post("/v1/embeddings", headers=AUTH, files={"image": ("f.png", png(), "image/png")}).json()
    assert body["quality"] == {
        "face_box": {"x": 1, "y": 2, "width": 30, "height": 40},
        "image_width": 64,
        "image_height": 80,
        "pose": {"yaw": 3.0, "pitch": -2.0, "roll": 1.0},
        "sharpness": 210.0,
        "brightness": 118.0,
    }
    assert base64.b64decode(body["aligned_face"]) == b"\x89PNG\r\n\x1a\nfake"
