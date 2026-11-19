"""Converte os MiniFASNet (.pth) do Silent-Face-Anti-Spoofing para ONNX, copia o detector
RetinaFace e confere a paridade PyTorch x ONNX nas imagens de exemplo do projeto.

Uso:
    python convert_minifasnet.py <repo>/resources <repo>/images/sample <pasta_de_saida>

A pasta de saída é a usada pelo face-service (padrão: <FACE_MODEL_ROOT>/anti_spoof).
"""

import math
import shutil
import sys
from collections import OrderedDict
from pathlib import Path

import cv2
import numpy as np
import onnxruntime as ort
import torch
import torch.nn.functional as F

sys.path.insert(0, str(Path(__file__).resolve().parent))
from minifasnet_def import MiniFASNetV1SE, MiniFASNetV2  # noqa: E402

# Mesmo nome e escala esperados por biocapture_face/liveness.py (MODELS).
MODELS = {
    "2.7_80x80_MiniFASNetV2.pth": (MiniFASNetV2, 2.7, "minifasnet_v2_scale2.7_80x80.onnx"),
    "4_0_0_80x80_MiniFASNetV1SE.pth": (MiniFASNetV1SE, 4.0, "minifasnet_v1se_scale4.0_80x80.onnx"),
}
DETECTOR_FILES = ("deploy.prototxt", "Widerface-RetinaFace.caffemodel")


def main(resources: Path, images: Path, out: Path) -> None:
    out.mkdir(parents=True, exist_ok=True)
    for name in DETECTOR_FILES:
        shutil.copyfile(resources / "detection_model" / name, out / name)
    detector = cv2.dnn.readNetFromCaffe(str(out / DETECTOR_FILES[0]), str(out / DETECTOR_FILES[1]))

    def get_bbox(img):
        height, width = img.shape[:2]
        small = img
        if width * height >= 192 * 192:
            ar = width / height
            small = cv2.resize(img, (int(192 * math.sqrt(ar)), int(192 / math.sqrt(ar))), interpolation=cv2.INTER_LINEAR)
        detector.setInput(cv2.dnn.blobFromImage(small, 1, mean=(104, 117, 123)), "data")
        o = detector.forward("detection_out").reshape(-1, 7)
        i = int(np.argmax(o[:, 2]))
        left, top, right, bottom = o[i, 3] * width, o[i, 4] * height, o[i, 5] * width, o[i, 6] * height
        return [int(left), int(top), int(right - left + 1), int(bottom - top + 1)]

    def crop(img, bbox, scale, size=80):
        src_h, src_w = img.shape[:2]
        x, y, bw, bh = bbox
        scale = min((src_h - 1) / bh, min((src_w - 1) / bw, scale))
        nw, nh = bw * scale, bh * scale
        cx, cy = bw / 2 + x, bh / 2 + y
        left, top, right, bottom = cx - nw / 2, cy - nh / 2, cx + nw / 2, cy + nh / 2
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
        left, top, right, bottom = int(left), int(top), int(right), int(bottom)
        return cv2.resize(img[top : bottom + 1, left : right + 1], (size, size))

    samples = sorted(images.glob("image_[FT][0-9].jpg"))
    totals = {s.name: np.zeros(3) for s in samples}
    for pth, (cls, scale, onnx_name) in MODELS.items():
        model = cls(conv6_kernel=(5, 5))
        # weights_only=True: carrega só tensores, sem executar pickle arbitrário.
        state = torch.load(resources / "anti_spoof_models" / pth, map_location="cpu", weights_only=True)
        model.load_state_dict(OrderedDict((k[7:] if k.startswith("module.") else k, v) for k, v in state.items()))
        model.eval()
        target = out / onnx_name
        torch.onnx.export(
            model, torch.zeros(1, 3, 80, 80), str(target),
            input_names=["input"], output_names=["logits"], opset_version=17, dynamo=False,
        )
        session = ort.InferenceSession(str(target), providers=["CPUExecutionProvider"])
        for s in samples:
            img = cv2.imread(str(s))
            x = torch.from_numpy(crop(img, get_bbox(img), scale).transpose(2, 0, 1)).float().unsqueeze(0)
            with torch.no_grad():
                expected = F.softmax(model(x), dim=1).numpy()[0]
            logits = session.run(None, {"input": x.numpy()})[0][0]
            got = np.exp(logits - logits.max())
            got /= got.sum()
            assert np.allclose(expected, got, atol=1e-4), (s.name, expected, got)
            totals[s.name] += got
        print(f"{onnx_name}: paridade PyTorch x ONNX OK")
    # Resultado esperado pelo projeto original: image_F1/F2 = FAKE, image_T1 = REAL.
    for name, p in totals.items():
        print(f"{name}: {'REAL' if np.argmax(p) == 1 else 'FAKE'}  score real={p[1] / 2:.4f}")


if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    main(*map(Path, sys.argv[1:4]))
