import json
import hashlib
import email
from http.server import ThreadingHTTPServer, BaseHTTPRequestHandler

class MockFaceHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def read_payload(self):
        te = self.headers.get("Transfer-Encoding", "").lower()
        if "chunked" in te:
            chunks = []
            while True:
                line = self.rfile.readline()
                if not line:
                    break
                line = line.strip()
                if not line:
                    continue
                chunk_size_str = line.split(b";")[0].strip()
                chunk_size = int(chunk_size_str, 16)
                if chunk_size == 0:
                    while True:
                        trailer = self.rfile.readline().strip()
                        if not trailer:
                            break
                    break
                chunk_data = self.rfile.read(chunk_size)
                chunks.append(chunk_data)
                self.rfile.readline()  # consume trailing \r\n
            return b"".join(chunks)
        else:
            try:
                content_length = int(self.headers.get("Content-Length", 0))
            except (ValueError, TypeError):
                content_length = 0
            if content_length > 0:
                return self.rfile.read(content_length)
            return b""

    def extract_image_bytes(self, payload):
        content_type = self.headers.get("Content-Type", "")
        if "multipart/form-data" in content_type:
            try:
                hdr = f"Content-Type: {content_type}\r\n\r\n".encode("latin-1")
                mime_msg = email.message_from_bytes(hdr + payload)
                for part in mime_msg.walk():
                    if part.get_param("name", header="content-disposition") == "image":
                        extracted = part.get_payload(decode=True)
                        if extracted:
                            return extracted
            except Exception:
                pass

            # Fallback de extração manual caso o parser MIME falhe
            try:
                idx = payload.find(b"\r\n\r\n")
                if idx != -1:
                    body_start = idx + 4
                    end_idx = payload.rfind(b"\r\n--")
                    if end_idx > body_start:
                        return payload[body_start:end_idx]
                    return payload[body_start:]
            except Exception:
                pass

        return payload

    def do_GET(self):
        if self.path == "/health":
            body = json.dumps({
                "status": "ready",
                "model_id": "test-model",
                "provider": "mock"
            }).encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
        else:
            self.send_response(404)
            self.end_headers()

    def do_POST(self):
        if self.path == "/v1/embeddings":
            raw_payload = self.read_payload()
            image_bytes = self.extract_image_bytes(raw_payload)

            # Vetor determinístico normalizado L2 de 512 dimensões a partir do hash da imagem
            h = hashlib.sha256(image_bytes).digest()
            val = int.from_bytes(h[:4], "big")
            vec = []
            for _ in range(512):
                val = (val * 1103515245 + 12345) & 0x7fffffff
                vec.append((val / 0x7fffffff) * 2.0 - 1.0)
            norm = (sum(x * x for x in vec)) ** 0.5
            vec = [x / norm for x in vec]

            body = json.dumps({
                "embedding": vec,
                "dimension": 512,
                "detection_score": 0.99,
                "model_id": "test-model",
                "model_digest": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                "preprocessing_version": "test-v1"
            }).encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
        else:
            self.send_response(404)
            self.end_headers()

    def log_message(self, format, *args):
        pass

if __name__ == "__main__":
    server = ThreadingHTTPServer(("0.0.0.0", 8000), MockFaceHandler)
    server.serve_forever()
