from __future__ import annotations

import hashlib
from dataclasses import dataclass
from typing import Protocol

import numpy as np

from .config import Settings
from .liveness import PassiveLivenessDetector
from .quality import FaceQuality, measure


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
    liveness_score: float | None = None
    """Probabilidade de rosto real (prova de vida passiva); ``None`` quando desligada."""
    quality: FaceQuality | None = None
    aligned_face_png: bytes | None = None
    """Rosto normalizado (alinhamento ArcFace) em PNG."""


class FaceEngine(Protocol):
    @property
    def ready(self) -> bool: ...

    def start(self) -> None: ...

    def extract(self, image: bytes) -> Extraction: ...


# landmark_3d_68 (1k3d68.onnx, no pacote buffalo_l) dá a pose da cabeça.
POSE_MODULE = "landmark_3d_68"
ALLOWED_MODULES = ["detection", "recognition", POSE_MODULE]


class InsightFaceEngine:
    def __init__(self, settings: Settings, liveness: PassiveLivenessDetector | None = None):
        self.settings = settings
        self._analysis = None
        if liveness is None and settings.liveness_enabled:
            liveness = PassiveLivenessDetector(settings.resolved_liveness_model_dir)
        self.liveness = liveness

    @property
    def ready(self) -> bool:
        return self._analysis is not None and (self.liveness is None or self.liveness.ready)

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

        # Falha cedo se a prova de vida estiver ligada e os modelos não estiverem na pasta.
        if self.liveness is not None:
            self.liveness.start()

        import onnxruntime as ort
        from insightface.app import FaceAnalysis

        available_providers = ort.get_available_providers()
        provider_setting = self.settings.provider

        if provider_setting == "auto":
            use_cuda = "CUDAExecutionProvider" in available_providers
            providers = ["CUDAExecutionProvider", "CPUExecutionProvider"] if use_cuda else ["CPUExecutionProvider"]
            context_id = 0 if use_cuda else -1
        elif provider_setting == "CUDAExecutionProvider":
            providers = ["CUDAExecutionProvider", "CPUExecutionProvider"]
            context_id = 0
        else:
            providers = [provider_setting]
            context_id = 0 if provider_setting != "CPUExecutionProvider" else -1

        try:
            analysis = FaceAnalysis(
                name=self.settings.model_id,
                root=str(model_root),
                providers=providers,
                allowed_modules=ALLOWED_MODULES,
            )
            analysis.prepare(
                ctx_id=context_id,
                det_size=(self.settings.detection_width, self.settings.detection_height),
            )
        except Exception as exc:
            if context_id >= 0:
                print(
                    f"[FaceEngine] Falha ao inicializar com GPU ({exc}). Recorrendo a CPUExecutionProvider...",
                    flush=True,
                )
                analysis = FaceAnalysis(
                    name=self.settings.model_id,
                    root=str(model_root),
                    providers=["CPUExecutionProvider"],
                    allowed_modules=ALLOWED_MODULES,
                )
                analysis.prepare(
                    ctx_id=-1,
                    det_size=(self.settings.detection_width, self.settings.detection_height),
                )
            else:
                raise exc

        if POSE_MODULE not in analysis.models:
            raise RuntimeError(f"Model pack {self.settings.model_id} has no {POSE_MODULE} model (head pose)")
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
        quality, aligned_png = measure(decoded, face, self.settings.aligned_face_size)
        liveness_score = None if self.liveness is None else self.liveness.score(decoded).score
        return Extraction(
            embedding=embedding.tolist(),
            detection_score=float(face.det_score),
            liveness_score=liveness_score,
            quality=quality,
            aligned_face_png=aligned_png,
        )