"""Prova de vida passiva (anti-spoofing) de um único frame.

Usa os modelos MiniFASNet do Silent-Face-Anti-Spoofing (Minivision, Apache-2.0), convertidos
para ONNX, e reproduz fielmente o pré-processamento original:

* o rosto é localizado pelo detector RetinaFace (Caffe) do próprio projeto, porque os modelos
  foram treinados com recortes feitos a partir das caixas desse detector;
* cada modelo recebe um recorte 80x80 do rosto ampliado por uma escala própria (2.7 e 4.0),
  em BGR com valores 0..255 (sem normalização);
* as probabilidades (softmax de 3 classes; classe 1 = rosto real) são somadas entre os modelos
  e o score de vivacidade é a probabilidade média da classe "real".
"""

from __future__ import annotations

import math
from dataclasses import dataclass
from pathlib import Path

import numpy as np

DETECTOR_PROTOTXT = "deploy.prototxt"
DETECTOR_WEIGHTS = "Widerface-RetinaFace.caffemodel"
DETECTOR_CONFIDENCE = 0.6
REAL_CLASS = 1
INPUT_SIZE = 80

# Arquivo ONNX -> escala do recorte usada no treino.
MODELS: dict[str, float] = {
    "minifasnet_v2_scale2.7_80x80.onnx": 2.7,
    "minifasnet_v1se_scale4.0_80x80.onnx": 4.0,
}
MODEL_ID = "minifasnet-v2+v1se-80x80"


class LivenessUnavailableError(RuntimeError):
    """O detector de vivacidade não conseguiu avaliar a imagem (ex.: rosto não localizado)."""


@dataclass(frozen=True)
class LivenessResult:
    score: float
    """Probabilidade média de rosto real (0..1)."""


def crop_box(src_w: int, src_h: int, bbox: tuple[int, int, int, int], scale: float) -> tuple[int, int, int, int]:
    """Caixa (x1, y1, x2, y2) ampliada por ``scale`` em torno do rosto ``bbox`` = (x, y, w, h),
    deslocada para caber na imagem. Mesmo cálculo de ``CropImage._get_new_box`` do projeto original."""
    x, y, box_w, box_h = bbox
    scale = min((src_h - 1) / box_h, min((src_w - 1) / box_w, scale))
    new_w, new_h = box_w * scale, box_h * scale
    center_x, center_y = box_w / 2 + x, box_h / 2 + y
    left, top = center_x - new_w / 2, center_y - new_h / 2
    right, bottom = center_x + new_w / 2, center_y + new_h / 2
    if left < 0:
        right -= left
        left = 0
    if top < 0:
        bottom -= top
        top = 0
    if right > src_w - 1:
        left -= right - src_w + 1
        right = src_w - 1
    if bottom > src_h - 1:
        top -= bottom - src_h + 1
        bottom = src_h - 1
    return int(left), int(top), int(right), int(bottom)


def softmax(logits: np.ndarray) -> np.ndarray:
    shifted = np.exp(logits - logits.max())
    return shifted / shifted.sum()


class PassiveLivenessDetector:
    def __init__(self, model_dir: Path, providers: list[str] | None = None):
        self.model_dir = model_dir
        self.providers = providers or ["CPUExecutionProvider"]
        self._detector = None
        self._sessions: list[tuple[object, str, float]] = []

    @property
    def ready(self) -> bool:
        return self._detector is not None and bool(self._sessions)

    def start(self) -> None:
        import cv2
        import onnxruntime as ort

        root = self.model_dir.resolve()
        required = [DETECTOR_PROTOTXT, DETECTOR_WEIGHTS, *MODELS]
        missing = [name for name in required if not (root / name).is_file()]
        if missing:
            raise RuntimeError(f"Liveness model files missing in {root}: {', '.join(missing)}")
        self._detector = cv2.dnn.readNetFromCaffe(str(root / DETECTOR_PROTOTXT), str(root / DETECTOR_WEIGHTS))
        self._sessions = []
        for name, scale in MODELS.items():
            session = ort.InferenceSession(str(root / name), providers=self.providers)
            self._sessions.append((session, session.get_inputs()[0].name, scale))

    def _detect(self, image: np.ndarray) -> tuple[int, int, int, int]:
        """Caixa (x, y, w, h) do rosto mais provável, como ``Detection.get_bbox`` do original."""
        import cv2

        height, width = image.shape[:2]
        resized = image
        if width * height >= 192 * 192:
            aspect = width / height
            resized = cv2.resize(
                image,
                (int(192 * math.sqrt(aspect)), int(192 / math.sqrt(aspect))),
                interpolation=cv2.INTER_LINEAR,
            )
        self._detector.setInput(cv2.dnn.blobFromImage(resized, 1, mean=(104, 117, 123)), "data")
        detections = self._detector.forward("detection_out").reshape(-1, 7)
        best = int(np.argmax(detections[:, 2]))
        confidence = float(detections[best, 2])
        if confidence < DETECTOR_CONFIDENCE:
            raise LivenessUnavailableError("Face not found by the liveness detector")
        left, top = detections[best, 3] * width, detections[best, 4] * height
        right, bottom = detections[best, 5] * width, detections[best, 6] * height
        return int(left), int(top), int(right - left + 1), int(bottom - top + 1)

    def score(self, image: np.ndarray) -> LivenessResult:
        """Score de vivacidade de uma imagem BGR já decodificada."""
        import cv2

        if not self.ready:
            raise RuntimeError("Liveness detector is not ready")
        height, width = image.shape[:2]
        bbox = self._detect(image)
        if bbox[2] <= 0 or bbox[3] <= 0:
            raise LivenessUnavailableError("Face not found by the liveness detector")
        total = np.zeros(3, dtype=np.float64)
        for session, input_name, scale in self._sessions:
            left, top, right, bottom = crop_box(width, height, bbox, scale)
            patch = cv2.resize(image[top : bottom + 1, left : right + 1], (INPUT_SIZE, INPUT_SIZE))
            tensor = patch.transpose(2, 0, 1)[np.newaxis].astype(np.float32)
            logits = session.run(None, {input_name: tensor})[0][0]
            total += softmax(np.asarray(logits, dtype=np.float64))
        return LivenessResult(score=float(total[REAL_CLASS] / len(self._sessions)))
