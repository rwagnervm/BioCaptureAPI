"""Fingerprint image preprocessing V2: uses Gabor-filter-based ridge
enhancement (fingerprint_enhancer library) for higher-quality output
compared to the V1 adaptive-threshold approach.

Pipeline:
1. Decode image bytes → BGR via OpenCV
2. Convert to grayscale
3. Detect finger region (skin mask via HSV) and crop
4. Apply CLAHE for local contrast enhancement
5. Apply oriented Gabor filters (fingerprint_enhancer) for ridge enhancement
6. Convert boolean result to uint8 grayscale (ridges dark, valleys white)
7. Resize to 500×500 (500 DPI FBI standard)
8. Return processed numpy array
"""

from __future__ import annotations

import cv2
import numpy as np
import fingerprint_enhancer


def preprocess_fingerprint_v2(
    raw_bytes: bytes,
    *,
    target_size: int = 500,
) -> np.ndarray:
    """Convert a camera photo of a finger into a clean fingerprint image
    using Gabor-filter ridge enhancement.

    Args:
        raw_bytes: JPEG/PNG bytes from the camera.
        target_size: Output width and height in pixels (default 500).

    Returns:
        A ``(target_size, target_size)`` uint8 grayscale numpy array with
        ridges dark on a light background.

    Raises:
        ValueError: If the image cannot be decoded or is too small.
    """
    # --- 1. Decode ---
    arr = np.frombuffer(raw_bytes, dtype=np.uint8)
    bgr = cv2.imdecode(arr, cv2.IMREAD_COLOR)
    if bgr is None:
        raise ValueError("Could not decode image")

    # Flip horizontally (mirror reflection so camera photo matches contact-based AFIS impressions)
    bgr = cv2.flip(bgr, 1)

    gray = cv2.cvtColor(bgr, cv2.COLOR_BGR2GRAY)

    # --- 2. Detect finger region and crop ---
    hsv = cv2.cvtColor(bgr, cv2.COLOR_BGR2HSV)
    lower_skin = np.array([0, 20, 60], dtype=np.uint8)
    upper_skin = np.array([25, 255, 255], dtype=np.uint8)
    mask1 = cv2.inRange(hsv, lower_skin, upper_skin)

    lower_skin2 = np.array([160, 20, 60], dtype=np.uint8)
    upper_skin2 = np.array([180, 255, 255], dtype=np.uint8)
    mask2 = cv2.inRange(hsv, lower_skin2, upper_skin2)

    skin_mask = cv2.bitwise_or(mask1, mask2)
    kernel = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (15, 15))
    skin_mask = cv2.morphologyEx(skin_mask, cv2.MORPH_CLOSE, kernel, iterations=3)
    skin_mask = cv2.morphologyEx(skin_mask, cv2.MORPH_OPEN, kernel, iterations=2)

    contours, _ = cv2.findContours(skin_mask, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
    if contours:
        largest = max(contours, key=cv2.contourArea)
        x, y, w, h = cv2.boundingRect(largest)
        pad = int(min(w, h) * 0.05)
        x = max(0, x - pad)
        y = max(0, y - pad)
        w = min(gray.shape[1] - x, w + 2 * pad)
        h = min(gray.shape[0] - y, h + 2 * pad)
        gray = gray[y:y+h, x:x+w]

    if gray.shape[0] < 50 or gray.shape[1] < 50:
        raise ValueError("Finger region too small to process")

    # --- 3. Downscale before enhancement to avoid timeout (Gabor filter on full-res is O(N^2) and very slow) ---
    h, w = gray.shape
    if max(h, w) > target_size:
        scale = float(target_size) / max(h, w)
        gray = cv2.resize(gray, (int(w * scale), int(h * scale)), interpolation=cv2.INTER_AREA)

    # --- 4. CLAHE for local contrast enhancement ---
    clahe = cv2.createCLAHE(clipLimit=3.0, tileGridSize=(8, 8))
    enhanced = clahe.apply(gray)

    # --- 5. Gabor-filter ridge enhancement ---
    # Returns a boolean array: True = ridge, False = valley
    gabor_result = fingerprint_enhancer.enhance_fingerprint(enhanced)

    # --- 6. Convert to uint8: ridges dark (0), valleys white (255) ---
    result = np.where(gabor_result, 0, 255).astype(np.uint8)

    # --- 7. Final resize to exact target dimensions (500x500 FBI standard) ---
    result = cv2.resize(result, (target_size, target_size), interpolation=cv2.INTER_AREA)

    return result
