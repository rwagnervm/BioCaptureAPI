"""Fingerprint image preprocessing: convert a camera photo of a finger
into a high-contrast grayscale image suitable for WSQ encoding and
AFIS comparison.

Pipeline:
1. Decode image bytes → BGR via OpenCV
2. Convert to grayscale
3. Detect the finger region (skin mask) and crop tightly
4. Enhance ridges using CLAHE + morphological operations
5. Apply adaptive thresholding to separate ridges from valleys
6. Resize to 500×500 at 500 DPI (FBI standard for WSQ)
7. Return the processed grayscale numpy array
"""

from __future__ import annotations

import cv2
import numpy as np


def preprocess_fingerprint(
    raw_bytes: bytes,
    *,
    target_size: int = 500,
) -> np.ndarray:
    """Convert a raw camera photo of a finger into a clean fingerprint image.

    Args:
        raw_bytes: JPEG/PNG bytes from the camera.
        target_size: Output image width and height in pixels (default 500).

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

    # --- 2. Convert to grayscale ---
    gray = cv2.cvtColor(bgr, cv2.COLOR_BGR2GRAY)

    # --- 3. Detect finger region via skin-colour mask and crop ---
    hsv = cv2.cvtColor(bgr, cv2.COLOR_BGR2HSV)
    # Broad skin-tone range in HSV
    lower_skin = np.array([0, 20, 60], dtype=np.uint8)
    upper_skin = np.array([25, 255, 255], dtype=np.uint8)
    mask1 = cv2.inRange(hsv, lower_skin, upper_skin)

    lower_skin2 = np.array([160, 20, 60], dtype=np.uint8)
    upper_skin2 = np.array([180, 255, 255], dtype=np.uint8)
    mask2 = cv2.inRange(hsv, lower_skin2, upper_skin2)

    skin_mask = cv2.bitwise_or(mask1, mask2)

    # Close small gaps, then open to remove noise
    kernel = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (15, 15))
    skin_mask = cv2.morphologyEx(skin_mask, cv2.MORPH_CLOSE, kernel, iterations=3)
    skin_mask = cv2.morphologyEx(skin_mask, cv2.MORPH_OPEN, kernel, iterations=2)

    # Find the largest contour (the finger)
    contours, _ = cv2.findContours(skin_mask, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
    if contours:
        largest = max(contours, key=cv2.contourArea)
        x, y, w, h = cv2.boundingRect(largest)
        # Add small padding
        pad = int(min(w, h) * 0.05)
        x = max(0, x - pad)
        y = max(0, y - pad)
        w = min(gray.shape[1] - x, w + 2 * pad)
        h = min(gray.shape[0] - y, h + 2 * pad)
        gray = gray[y:y+h, x:x+w]

    if gray.shape[0] < 50 or gray.shape[1] < 50:
        raise ValueError("Finger region too small to process")

    # --- 4. Ridge enhancement ---
    # CLAHE for local contrast enhancement
    clahe = cv2.createCLAHE(clipLimit=3.0, tileGridSize=(8, 8))
    enhanced = clahe.apply(gray)

    # Gaussian blur to smooth noise while preserving ridges
    enhanced = cv2.GaussianBlur(enhanced, (3, 3), 0)

    # --- 5. Adaptive threshold to binarize ridges ---
    # Use a block size proportional to the image size
    block_size = max(11, (min(enhanced.shape) // 15) | 1)  # ensure odd
    binary = cv2.adaptiveThreshold(
        enhanced,
        255,
        cv2.ADAPTIVE_THRESH_GAUSSIAN_C,
        cv2.THRESH_BINARY,
        block_size,
        8,
    )

    # Thin morphological cleaning
    small_kernel = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (2, 2))
    binary = cv2.morphologyEx(binary, cv2.MORPH_CLOSE, small_kernel, iterations=1)

    # --- 6. Resize to target dimensions ---
    result = cv2.resize(binary, (target_size, target_size), interpolation=cv2.INTER_AREA)

    return result
