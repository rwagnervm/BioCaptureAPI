from pathlib import Path

import numpy as np
import pytest

from biocapture_face.liveness import MODELS, PassiveLivenessDetector, crop_box, softmax


def test_crop_box_scales_around_face_and_shifts_inside_image() -> None:
    # Rosto 100x100 no centro de 1000x1000: escala 2.7 -> caixa de 270 centrada.
    assert crop_box(1000, 1000, (450, 450, 100, 100), 2.7) == (365, 365, 635, 635)
    # Rosto encostado no canto: a caixa é empurrada para dentro, sem mudar o tamanho.
    assert crop_box(1000, 1000, (0, 0, 100, 100), 4.0) == (0, 0, 400, 400)
    # Escala maior que a imagem permite: limitada a (lado-1)/caixa.
    left, top, right, bottom = crop_box(300, 300, (100, 100, 100, 100), 4.0)
    assert (left, top) == (0, 0) and right <= 299 and bottom <= 299


def test_softmax_sums_to_one() -> None:
    probabilities = softmax(np.array([1.0, 3.0, -2.0]))
    assert probabilities.sum() == pytest.approx(1.0)
    assert int(np.argmax(probabilities)) == 1


class FakeSession:
    def __init__(self, logits: list[float]):
        self.logits = np.array([logits], dtype=np.float32)
        self.inputs: list[np.ndarray] = []

    def run(self, _outputs, feeds):
        self.inputs.append(feeds["input"])
        return [self.logits]


def detector_with(sessions: list[FakeSession]) -> PassiveLivenessDetector:
    detector = PassiveLivenessDetector(Path("/unused"))
    detector._detector = object()
    detector._sessions = [(session, "input", scale) for session, scale in zip(sessions, MODELS.values())]
    detector._detect = lambda image: (40, 40, 60, 60)  # type: ignore[method-assign]
    return detector


def test_score_averages_real_probability_and_feeds_raw_bgr_patch() -> None:
    real = FakeSession([0.0, 10.0, 0.0])  # ~1.0 real
    fake = FakeSession([10.0, 0.0, 0.0])  # ~0.0 real
    detector = detector_with([real, fake])
    image = np.full((200, 200, 3), 200, dtype=np.uint8)

    result = detector.score(image)

    assert result.score == pytest.approx(0.5, abs=1e-3)
    tensor = real.inputs[0]
    assert tensor.shape == (1, 3, 80, 80)
    assert tensor.dtype == np.float32
    # Sem normalização: os valores continuam em 0..255, como no treino original.
    assert tensor.max() == pytest.approx(200.0)


def test_start_fails_when_model_files_are_missing(tmp_path: Path) -> None:
    with pytest.raises(RuntimeError, match="Liveness model files missing"):
        PassiveLivenessDetector(tmp_path).start()
