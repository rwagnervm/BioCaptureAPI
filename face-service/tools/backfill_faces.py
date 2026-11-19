"""Preenche o rosto normalizado, a pose e a qualidade das faces cadastradas antes das colunas de rosto normalizado e qualidade.

Para cada linha de ``faces`` com ``aligned_image`` nulo, envia a imagem original ao face-service
(``POST /v1/embeddings``) e grava as medidas devolvidas. É só leitura do que já existe:

* o embedding **não** é alterado; o novo é comparado com o gravado só para conferir que o
  modelo é o mesmo (cosseno baixo indica imagem ou modelo diferente e é reportado);
* nenhum limite de pose/qualidade é aplicado (faces antigas podem estar fora deles); a recusa
  é da API e o face-service só mede;
* é idempotente: só toca em faces ainda sem ``aligned_image``, então pode ser interrompido e
  repetido.

Uso (no servidor, com o face-service no ar e o venv do face-service):

    pip install "psycopg[binary]>=3.2" httpx
    PGPASSWORD=... FACE_API_KEY=... python tools/backfill_faces.py --dry-run
    PGPASSWORD=... FACE_API_KEY=... python tools/backfill_faces.py

Conexão: PGHOST (localhost), PGPORT (5433), PGDATABASE (sourceafis), PGUSER (postgres), PGPASSWORD.
Face-service: --url (http://localhost:8000) e FACE_API_KEY (Bearer).
"""

from __future__ import annotations

import argparse
import base64
import math
import os
import sys
import time

import httpx
import psycopg

SELECT = """
    SELECT f.id, f.image_bytes, f.image_format, e.embedding::real[]
    FROM faces f
    LEFT JOIN face_embeddings e ON e.face_id = f.id
    WHERE f.aligned_image IS NULL
    ORDER BY f.id
"""

UPDATE = """
    UPDATE faces SET
        aligned_image = %s, pose_yaw = %s, pose_pitch = %s, pose_roll = %s,
        sharpness = %s, brightness = %s, liveness_score = %s,
        image_width = COALESCE(image_width, %s), image_height = COALESCE(image_height, %s),
        box_x = COALESCE(box_x, %s), box_y = COALESCE(box_y, %s),
        box_width = COALESCE(box_width, %s), box_height = COALESCE(box_height, %s),
        updated_at = NOW()
    WHERE id = %s AND aligned_image IS NULL
"""


def cosine(left: list[float], right: list[float]) -> float:
    dot = sum(a * b for a, b in zip(left, right))
    norm = math.sqrt(sum(a * a for a in left)) * math.sqrt(sum(b * b for b in right))
    return dot / norm if norm else 0.0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--url", default=os.environ.get("FACE_SERVICE_URL", "http://localhost:8000"))
    parser.add_argument("--limit", type=int, default=0, help="processa no máximo N faces (0 = todas)")
    parser.add_argument("--dry-run", action="store_true", help="mede e mostra, sem gravar")
    parser.add_argument("--min-cosine", type=float, default=0.9,
                        help="abaixo disso o embedding novo é considerado diferente do gravado (aviso)")
    args = parser.parse_args()

    api_key = os.environ.get("FACE_API_KEY")
    if not api_key:
        print("Defina FACE_API_KEY (chave Bearer do face-service).", file=sys.stderr)
        return 2

    conn = psycopg.connect(
        host=os.environ.get("PGHOST", "localhost"),
        port=int(os.environ.get("PGPORT", "5433")),
        dbname=os.environ.get("PGDATABASE", "sourceafis"),
        user=os.environ.get("PGUSER", "postgres"),
        password=os.environ.get("PGPASSWORD", ""),
    )
    with conn.cursor() as cursor:
        cursor.execute(SELECT)
        rows = cursor.fetchall()
    if args.limit:
        rows = rows[: args.limit]
    print(f"{len(rows)} face(s) sem rosto normalizado" + (" (dry-run)" if args.dry_run else ""))

    done = failed = mismatched = 0
    started = time.monotonic()
    with httpx.Client(base_url=args.url, headers={"Authorization": f"Bearer {api_key}"}, timeout=120) as client:
        for face_id, image_bytes, image_format, stored in rows:
            try:
                response = client.post(
                    "/v1/embeddings",
                    files={"image": (f"face.{image_format}", bytes(image_bytes), f"image/{image_format}")},
                )
                if response.status_code != 200:
                    detail = response.json().get("detail", response.text) if response.content else response.text
                    raise RuntimeError(f"HTTP {response.status_code}: {detail}")
                body = response.json()
                quality = body["quality"]
                pose = quality["pose"]
                box = quality["face_box"]
                note = ""
                if stored is not None:
                    similarity = cosine(stored, body["embedding"])
                    if similarity < args.min_cosine:
                        mismatched += 1
                        note = f"  AVISO embedding diferente do gravado (cosseno {similarity:.3f})"
                print(
                    f"face {face_id}: yaw={pose['yaw']:.0f} pitch={pose['pitch']:.0f} roll={pose['roll']:.0f} "
                    f"rosto={box['width']}x{box['height']} nitidez={quality['sharpness']:.0f} "
                    f"brilho={quality['brightness']:.0f} vivacidade={body.get('liveness_score')}{note}"
                )
                if not args.dry_run:
                    with conn.cursor() as cursor:
                        cursor.execute(UPDATE, (
                            base64.b64decode(body["aligned_face"]),
                            pose["yaw"], pose["pitch"], pose["roll"],
                            quality["sharpness"], quality["brightness"], body.get("liveness_score"),
                            quality["image_width"], quality["image_height"],
                            box["x"], box["y"], box["width"], box["height"],
                            face_id,
                        ))
                    conn.commit()
                done += 1
            except Exception as exception:  # uma face ruim não pode parar as demais
                conn.rollback()
                failed += 1
                print(f"face {face_id}: FALHOU ({exception})", file=sys.stderr)

    elapsed = time.monotonic() - started
    print(f"concluído em {elapsed:.0f}s: {done} ok, {failed} falha(s), {mismatched} com embedding diferente")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
