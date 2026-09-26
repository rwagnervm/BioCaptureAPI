#!/usr/bin/env bash
set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

echo "=========================================="
echo "  Iniciando BioCaptureAPI (Ambiente Local)"
echo "=========================================="

# Função de limpeza para encerrar processos em background ao fechar com Ctrl+C
cleanup() {
    echo ""
    echo "Encerrando serviços..."
    if [ -n "$FACE_PID" ] && kill -0 "$FACE_PID" 2>/dev/null; then
        echo "Parando Face Service (PID: $FACE_PID)..."
        kill "$FACE_PID" 2>/dev/null || true
    fi
    exit 0
}
trap cleanup SIGINT SIGTERM EXIT

# 1. Iniciar Banco de Dados (PostgreSQL + pgvector na porta 5433)
echo "1/3. Subindo container PostgreSQL (pgvector na porta 5433)..."
docker compose up -d postgres

echo "Aguardando PostgreSQL ficar pronto..."
until docker compose exec -T postgres pg_isready -U postgres -d sourceafis >/dev/null 2>&1; do
    sleep 1
done
echo "✔ PostgreSQL pronto!"

# Garante que o contrato facial ativo padrão (buffalo_l) esteja cadastrado caso a tabela já exista
docker compose exec -T postgres psql -U postgres -d sourceafis -c "
DO \$\$
BEGIN
    IF EXISTS (SELECT FROM information_schema.tables WHERE table_name = 'face_model_contracts') THEN
        UPDATE face_model_contracts SET active = FALSE WHERE purpose = 'identification' AND active = TRUE;
        INSERT INTO face_model_contracts (purpose, model_id, model_digest, preprocessing_version, embedding_dimension, norm_tolerance, active)
        VALUES ('identification', 'buffalo_l', '4c06341c33c2ca1f86781dab0e829f88ad5b64be9fba56e56bc9ebdefc619e43', 'v1', 512, 0.002, TRUE)
        ON CONFLICT (model_id, model_digest, preprocessing_version) DO UPDATE SET active = TRUE;
    END IF;
END \$\$;
" >/dev/null 2>&1 || true

# 2. Iniciar Serviço Facial (InsightFace na porta 8000)
echo "2/3. Iniciando Face Service (InsightFace real na porta 8000)..."
# Encerra qualquer processo anterior na porta 8000
if command -v fuser >/dev/null 2>&1; then
    fuser -k 8000/tcp >/dev/null 2>&1 || true
fi

# Cria venv caso não exista
if [ ! -d "$SCRIPT_DIR/face-service/.venv" ]; then
    echo "Criando ambiente virtual Python para o Face Service..."
    python3 -m venv "$SCRIPT_DIR/face-service/.venv"
fi

PYTHON_BIN="$SCRIPT_DIR/face-service/.venv/bin/python"
if [ ! -f "$PYTHON_BIN" ]; then
    PYTHON_BIN="python3"
fi

# Verifica se as dependências do InsightFace estão instaladas
if ! "$PYTHON_BIN" -c "import insightface, onnxruntime, cv2, uvicorn, fastapi" >/dev/null 2>&1; then
    echo "Instalando dependências do InsightFace (isso pode demorar na primeira vez)..."
    "$PYTHON_BIN" -m pip install -q --upgrade pip
    "$PYTHON_BIN" -m pip install -q "fastapi>=0.116,<1" "insightface>=2.0,<3" "numpy>=2,<3" "onnxruntime>=1.22,<2" "opencv-python-headless>=4.12,<6" "pydantic-settings>=2.10,<3" "python-multipart>=0.0.20,<1" "uvicorn[standard]>=0.35,<1"
fi

# Garante que o modelo buffalo_l esteja baixado e íntegro
"$PYTHON_BIN" -c '
import os, zipfile
from insightface.utils.storage import ensure_available

root = os.path.expanduser("~/.insightface")
model_file = os.path.join(root, "models", "buffalo_l", "w600k_r50.onnx")
if not os.path.isfile(model_file) or os.path.getsize(model_file) < 100000000:
    print("Baixando/extraindo modelo InsightFace buffalo_l...")
    ensure_available("models", "buffalo_l", root=root)
    zip_path = os.path.join(root, "models", "buffalo_l.zip")
    if os.path.isfile(zip_path):
        with zipfile.ZipFile(zip_path) as zf:
            zf.extractall(os.path.join(root, "models", "buffalo_l"))
    print("✔ Modelo InsightFace buffalo_l pronto!")
'

export FACE_API_KEY="development-only-key"
export FACE_MODEL_ID="buffalo_l"
export FACE_MODEL_ROOT="$HOME/.insightface"
export FACE_MODEL_FILE="$HOME/.insightface/models/buffalo_l/w600k_r50.onnx"
export FACE_MODEL_SHA256="4c06341c33c2ca1f86781dab0e829f88ad5b64be9fba56e56bc9ebdefc619e43"
export FACE_PREPROCESSING_VERSION="v1"
export FACE_PROVIDER="CPUExecutionProvider"

# Inicia o face service real (FastAPI + InsightFace)
"$PYTHON_BIN" -m uvicorn biocapture_face.main:app --app-dir "$SCRIPT_DIR/face-service/src" --host 0.0.0.0 --port 8000 > "$SCRIPT_DIR/face-service.log" 2>&1 &
FACE_PID=$!

echo "Aguardando Face Service responder..."
for _ in {1..30}; do
    if curl -s http://localhost:8000/health >/dev/null 2>&1; then
        break
    fi
    sleep 1
done
echo "✔ Face Service (InsightFace real) pronto!"

# 3. Iniciar API Principal (Quarkus na porta 3001)
echo "3/3. Iniciando BioCaptureAPI (Quarkus na porta 3001)..."
if command -v fuser >/dev/null 2>&1; then
    fuser -k 3001/tcp >/dev/null 2>&1 || true
fi
if [ -z "$JAVA_HOME" ]; then
    if [ -d "/usr/lib/jvm/java-21-openjdk-amd64" ]; then
        export JAVA_HOME="/usr/lib/jvm/java-21-openjdk-amd64"
    elif command -v javac >/dev/null 2>&1; then
        export JAVA_HOME="$(dirname $(dirname $(readlink -f $(which javac))))"
    fi
fi
echo "--------------------------------------------------------"
echo "  API:       http://localhost:3001"
echo "  Swagger:   http://localhost:3001/q/swagger-ui"
echo "  Health:    http://localhost:3001/q/health"
echo "--------------------------------------------------------"
echo "Pressione Ctrl+C a qualquer momento para encerrar tudo."
echo ""

./mvnw quarkus:dev -Dquarkus.test.continuous-testing=disabled

