import json
import hashlib
from http.server import HTTPServer, BaseHTTPRequestHandler

class MockFaceHandler(BaseHTTPRequestHandler):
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
            content_length = int(self.headers.get("Content-Length", 0))
            payload = self.rfile.read(content_length)

            # Vetor determinístico normalizado L2 de 512 dimensões a partir do hash do payload
            h = hashlib.sha256(payload).digest()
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
    server = HTTPServer(("0.0.0.0", 8000), MockFaceHandler)
    server.serve_forever()
