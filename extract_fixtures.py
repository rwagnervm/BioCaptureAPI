import re
import base64

with open('requests.http', 'r') as f:
    content = f.read()

probe_match = re.search(r'"probe"\s*:\s*"([^"]+)"', content)
if probe_match:
    wsq_b64 = probe_match.group(1)
    with open('src/test/resources/fixtures/probe.wsq', 'wb') as out:
        out.write(base64.b64decode(wsq_b64))
    with open('fixtures/probe.wsq', 'wb') as out:
        out.write(base64.b64decode(wsq_b64))

png_match = re.search(r'"base64"\s*:\s*"(iVBOR[^"]+)"', content)
if png_match:
    png_b64 = png_match.group(1)
    with open('src/test/resources/fixtures/face.png', 'wb') as out:
        out.write(base64.b64decode(png_b64))
    with open('fixtures/face.png', 'wb') as out:
        out.write(base64.b64decode(png_b64))
