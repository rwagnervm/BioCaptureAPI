"""Pose da cabeça, métricas de qualidade e rosto normalizado de uma face detectada.

O serviço só mede; quem decide recusar (limites configuráveis) é a API.
"""

from __future__ import annotations

from dataclasses import dataclass

import numpy as np

# Tamanho canônico do ArcFace: as métricas são sempre medidas nele, independente do
# tamanho do rosto normalizado devolvido, para os limites não dependerem dessa configuração.
METRICS_SIZE = 112


@dataclass(frozen=True)
class FacePose:
    """Ângulos em graus. yaw: girar a cabeça para os lados; pitch: para cima/baixo; roll: inclinar."""

    yaw: float
    pitch: float
    roll: float


@dataclass(frozen=True)
class FaceBox:
    x: int
    y: int
    width: int
    height: int


@dataclass(frozen=True)
class FaceQuality:
    box: FaceBox
    image_width: int
    image_height: int
    pose: FacePose
    sharpness: float
    """Variância do Laplaciano do rosto normalizado 112x112 em tons de cinza (maior = mais nítido)."""
    brightness: float
    """Média de cinza do rosto normalizado 112x112 (0..255)."""


def wrap_angle(degrees: float) -> float:
    """Leva o ângulo para [-90, 90]. A decomposição em ângulos de Euler pode devolver uma
    rotação equivalente com ±180° (ex.: pitch 175° para um rosto de frente levemente inclinado)."""
    wrapped = (degrees + 180.0) % 360.0 - 180.0
    if wrapped > 90.0:
        wrapped -= 180.0
    elif wrapped < -90.0:
        wrapped += 180.0
    return wrapped


def pose_from_insightface(pose: np.ndarray) -> FacePose:
    """O InsightFace (landmark_3d_68) devolve ``[pitch, yaw, roll]`` em graus."""
    pitch, yaw, roll = (float(v) for v in pose)
    return FacePose(yaw=wrap_angle(yaw), pitch=wrap_angle(pitch), roll=wrap_angle(roll))


def face_box(bbox: np.ndarray, image_width: int, image_height: int) -> FaceBox:
    """Caixa (x1, y1, x2, y2) do detector convertida em (x, y, largura, altura), limitada à imagem."""
    x1 = int(max(0, round(float(bbox[0]))))
    y1 = int(max(0, round(float(bbox[1]))))
    x2 = int(min(image_width, round(float(bbox[2]))))
    y2 = int(min(image_height, round(float(bbox[3]))))
    return FaceBox(x=x1, y=y1, width=max(1, x2 - x1), height=max(1, y2 - y1))


def sharpness(gray: np.ndarray) -> float:
    import cv2

    return float(cv2.Laplacian(gray, cv2.CV_64F).var())


def brightness(gray: np.ndarray) -> float:
    return float(gray.mean())


def encode_png(image: np.ndarray) -> bytes:
    import cv2

    ok, buffer = cv2.imencode(".png", image)
    if not ok:
        raise RuntimeError("Failed to encode aligned face as PNG")
    return buffer.tobytes()


def measure(image: np.ndarray, face, aligned_size: int) -> tuple[FaceQuality, bytes]:
    """Qualidade da face ``face`` (objeto do InsightFace com ``bbox``, ``kps`` e ``pose``) e o
    rosto normalizado (alinhamento ArcFace) em PNG com ``aligned_size`` pixels de lado."""
    import cv2
    from insightface.utils import face_align

    height, width = image.shape[:2]
    if getattr(face, "pose", None) is None:
        raise RuntimeError("Head pose is not available; landmark_3d_68 model is required")
    metrics_crop = face_align.norm_crop(image, landmark=face.kps, image_size=METRICS_SIZE)
    gray = cv2.cvtColor(metrics_crop, cv2.COLOR_BGR2GRAY)
    aligned = (
        metrics_crop
        if aligned_size == METRICS_SIZE
        else face_align.norm_crop(image, landmark=face.kps, image_size=aligned_size)
    )
    quality = FaceQuality(
        box=face_box(face.bbox, width, height),
        image_width=width,
        image_height=height,
        pose=pose_from_insightface(face.pose),
        sharpness=sharpness(gray),
        brightness=brightness(gray),
    )
    return quality, encode_png(aligned)
