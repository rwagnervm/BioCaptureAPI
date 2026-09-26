from __future__ import annotations

import hashlib
from dataclasses import dataclass
from typing import Protocol

import numpy as np

from .config import Settings


class FaceCountError(ValueError):
    def __init__(self, count: int):
        super().__init__(f"Expected exactly one face, found {count}")
        self.count = count


class InvalidImageError(ValueError):
    pass


@dataclass(frozen=True)
class Extraction:
    embedding: list[float]
    detection_score: float


class FaceEngine(Protocol):
    @property
    def ready(self) -> bool: ...

    def start(self) -> None: ...

    def extract(self, image: bytes) -> Extraction: ...


class InsightFaceEngine:
    def __init__(self, settings: Settings):
        self.settings = settings
        self._analysis = None

    @property
    def ready(self) -> bool:
        return self._analysis is not None

    def start(self) -> None:
        model_file = self.settings.model_file.resolve()
        model_root = self.settings.model_root.resolve()
        if not model_file.is_file():
            raise RuntimeError(f"Configured model file does not exist: {model_file}")
        if model_root not in model_file.parents:
            raise RuntimeError("FACE_MODEL_FILE must be located under FACE_MODEL_ROOT")
        digest = hashlib.sha256(model_file.read_bytes()).hexdigest()
        if digest.lower() != self.settings.model_sha256.lower():
            raise RuntimeError("Model SHA-256 does not match FACE_MODEL_SHA256")

        from insightface.app import FaceAnalysis

        analysis = FaceAnalysis(
            name=self.settings.model_id,
            root=str(model_root),
            providers=[self.settings.provider],
            allowed_modules=["detection", "recognition"],
        )
        context_id = 0 if self.settings.provider != "CPUExecutionProvider" else -1
        analysis.prepare(
            ctx_id=context_id,
            det_size=(self.settings.detection_width, self.settings.detection_height),
        )
        self._analysis = analysis

    def extract(self, image: bytes) -> Extraction:
        if self._analysis is None:
            raise RuntimeError("Face engine is not ready")

        import cv2

        decoded = cv2.imdecode(np.frombuffer(image, dtype=np.uint8), cv2.IMREAD_COLOR)
        if decoded is None:
            raise InvalidImageError("Image is invalid or corrupted")
        height, width = decoded.shape[:2]
        if height * width > self.settings.max_image_pixels:
            raise InvalidImageError("Decoded image exceeds pixel limit")

        faces = self._analysis.get(decoded)
        if len(faces) != 1:
            raise FaceCountError(len(faces))
        face = faces[0]
        embedding = np.asarray(face.normed_embedding, dtype=np.float32)
        if embedding.shape != (self.settings.embedding_dimension,):
            raise RuntimeError("Embedding dimension does not match configured contract")
        if not np.all(np.isfinite(embedding)):
            raise RuntimeError("Embedding contains non-finite values")
        norm = float(np.linalg.norm(embedding))
        if abs(norm - 1.0) > 0.002:
            raise RuntimeError("Embedding is not L2-normalized")
        return Extraction(embedding=embedding.tolist(), detection_score=float(face.det_score))