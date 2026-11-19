"""Fingerprint image preprocessing V3: uses Neurotechnology VeriFinger SDK.

To use this, you must:
1. Download the Neurotec Biometric SDK Trial (https://www.neurotechnology.com/download.html)
2. Extract the SDK.
3. Install the Python package provided in the SDK (`pip install <SDK_DIR>/Bin/Linux_x86_64/neurotec-*.whl` ou similar)
4. Ensure the Neurotechnology Activation service (`pgds`) is running in the background.
5. Provide the native libraries path to your LD_LIBRARY_PATH.
"""

from __future__ import annotations

import logging
import io
import cv2
import numpy as np

logger = logging.getLogger(__name__)

try:
    from neurotec.licensing import NLicense
    from neurotec.biometrics import NBiometricClient, NFinger, NSubject, NBiometricStatus
    from neurotec.images import NImage, NImageFormat
    from neurotec.io import NBuffer
    NEUROTEC_AVAILABLE = True
except ImportError:
    NEUROTEC_AVAILABLE = False

_LICENSE_OBTAINED = False

def _init_neurotec():
    global _LICENSE_OBTAINED
    if not NEUROTEC_AVAILABLE:
        raise RuntimeError("Neurotechnology SDK Python wrapper is not installed.")
    
    if not _LICENSE_OBTAINED:
        try:
            # Obtain trial license for finger extraction (requires pgds running locally)
            available = NLicense.obtain_components("/local", 5000, "Biometrics.FingerExtraction")
            if not available:
                raise RuntimeError("Could not obtain Neurotechnology Biometrics.FingerExtraction license.")
            _LICENSE_OBTAINED = True
        except Exception as e:
            raise RuntimeError(f"Error obtaining Neurotechnology license: {e}")

def preprocess_fingerprint_v3(raw_bytes: bytes) -> bytes:
    """Convert a fingerprint image to WSQ using VeriFinger SDK."""
    _init_neurotec()

    client = NBiometricClient()
    client.fingers_return_binarized_image = True
    
    subject = NSubject()
    finger = NFinger()
    
    # Optional: mirror reflection to match contact-based sensors
    arr = np.frombuffer(raw_bytes, dtype=np.uint8)
    bgr = cv2.imdecode(arr, cv2.IMREAD_COLOR)
    if bgr is not None:
        bgr = cv2.flip(bgr, 1) # Mirror reflection
        _, buf = cv2.imencode('.png', bgr)
        raw_bytes = buf.tobytes()

    # Load image from bytes
    buffer = NBuffer(raw_bytes)
    image = NImage.from_memory(buffer)
    finger.image = image
    subject.fingers.add(finger)
    
    # Create template (extracts features, enhances image)
    status = client.create_template(subject)
    
    if status == NBiometricStatus.OK or status == NBiometricStatus.TOO_FEW_MINUTIAE:
        processed_finger = subject.fingers[0]
        final_image = processed_finger.image if processed_finger.image else image
        
        wsq_buffer = final_image.save(NImageFormat.get_wsq())
        return wsq_buffer.to_byte_array()
    else:
        raise ValueError(f"VeriFinger extraction failed with status: {status}")
