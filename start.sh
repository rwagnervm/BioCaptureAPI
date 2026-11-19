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

# 2. Iniciar Serviço Facial (InsightFace na porta 8000)
echo "2/3. Iniciando Face Service (InsightFace real na porta 8000)..."
# Encerra qualquer processo anterior na porta 8000
if command -v fuser >/dev/null 2>&1; then
    fuser -k 8000/tcp >/dev/null 2>&1 || true
fi

# Cria venv caso não exista
if [ ! -d "$SCRIPT_DIR/face-service/.venv" ]; then
    echo "Criando ambiente virtual Python para o Face Service..."
    python3 -m venv "$SCRIPT_DIR/face-service/.venv" || python3 -m venv --without-pip "$SCRIPT_DIR/face-service/.venv" || true
fi

PYTHON_BIN="$SCRIPT_DIR/face-service/.venv/bin/python"
if [ ! -f "$PYTHON_BIN" ]; then
    PYTHON_BIN="python3"
fi

# Garante que o pip esteja instalado no ambiente virtual
if ! "$PYTHON_BIN" -m pip --version >/dev/null 2>&1; then
    echo "Pip não encontrado no ambiente virtual ($PYTHON_BIN). Instalando pip..."
    if ! "$PYTHON_BIN" -m ensurepip >/dev/null 2>&1; then
        if command -v curl >/dev/null 2>&1; then
            curl -sS https://bootstrap.pypa.io/get-pip.py | "$PYTHON_BIN" >/dev/null 2>&1 || true
        elif command -v wget >/dev/null 2>&1; then
            wget -qO- https://bootstrap.pypa.io/get-pip.py | "$PYTHON_BIN" >/dev/null 2>&1 || true
        fi
    fi
fi

if ! "$PYTHON_BIN" -m pip --version >/dev/null 2>&1; then
    echo "ERRO: O pip não está disponível em $PYTHON_BIN."
    echo "Para resolver no Ubuntu/Debian, instale os pacotes necessários e execute novamente:"
    echo "  sudo apt update && sudo apt install -y python3-venv python3-pip"
    echo "  rm -rf \"$SCRIPT_DIR/face-service/.venv\""
    exit 1
fi

# Detecção automática de GPU NVIDIA
USE_GPU=false
if command -v nvidia-smi >/dev/null 2>&1 && nvidia-smi >/dev/null 2>&1; then
    USE_GPU=true
    GPU_NAME=$(nvidia-smi --query-gpu=name --format=csv,noheader 2>/dev/null | head -n1)
    echo "✔ GPU NVIDIA detectada: ${GPU_NAME:-Dispositivo NVIDIA ativo}"
    TARGET_ONNX_PKG="onnxruntime-gpu>=1.22,<2"
    TARGET_ONNX_NAME="onnxruntime-gpu"
    TARGET_PROVIDER="auto"
else
    echo "ℹ Nenhuma GPU NVIDIA detectada via nvidia-smi. Utilizando modo CPU."
    TARGET_ONNX_PKG="onnxruntime>=1.22,<2"
    TARGET_ONNX_NAME="onnxruntime"
    TARGET_PROVIDER="CPUExecutionProvider"
fi

# Verifica qual versão do onnxruntime está atualmente instalada no ambiente virtual
INSTALLED_ONNX=$("$PYTHON_BIN" -c "
import importlib.metadata
for pkg in ['onnxruntime-gpu', 'onnxruntime']:
    try:
        importlib.metadata.version(pkg)
        print(pkg)
        break
    except Exception:
        pass
" 2>/dev/null || echo "")

# Verifica se as dependências do InsightFace estão instaladas e no tipo correto (CPU vs GPU)
# OpenCV 5 removeu o leitor de modelos Caffe (cv2.dnn.readNetFromCaffe), usado pela prova de vida: exige a série 4.
if ! "$PYTHON_BIN" -c "import insightface, onnxruntime, cv2, uvicorn, fastapi, wsq, PIL, fingerprint_enhancer; assert cv2.__version__.startswith('4.') and hasattr(cv2.dnn, 'readNetFromCaffe')" >/dev/null 2>&1 || [ "$INSTALLED_ONNX" != "$TARGET_ONNX_NAME" ]; then
    echo "Instalando/atualizando dependências do Face Service ($TARGET_ONNX_NAME)..."
    "$PYTHON_BIN" -m pip install -q --upgrade pip
    if [ "$USE_GPU" = true ] && [ "$INSTALLED_ONNX" = "onnxruntime" ]; then
        echo "Removendo onnxruntime (CPU) para instalar onnxruntime-gpu..."
        "$PYTHON_BIN" -m pip uninstall -y onnxruntime >/dev/null 2>&1 || true
    fi
    "$PYTHON_BIN" -m pip install -q "fastapi>=0.116,<1" "insightface>=2.0,<3" "numpy>=2,<3" "$TARGET_ONNX_PKG" "opencv-python-headless>=4.12,<5" "opencv-python>=4.12,<5" "pydantic-settings>=2.10,<3" "python-multipart>=0.0.20,<1" "uvicorn[standard]>=0.35,<1" "wsq>=0.8" "Pillow>=10.0,<13" "fingerprint-enhancer>=0.0.14"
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
export FACE_ENABLED="true"
export FACE_MODEL_ID="buffalo_l"
export FACE_MODEL_ROOT="$HOME/.insightface"
export FACE_MODEL_FILE="$HOME/.insightface/models/buffalo_l/w600k_r50.onnx"
export FACE_MODEL_SHA256="4c06341c33c2ca1f86781dab0e829f88ad5b64be9fba56e56bc9ebdefc619e43"
export FACE_MODEL_DIGEST="4c06341c33c2ca1f86781dab0e829f88ad5b64be9fba56e56bc9ebdefc619e43"
export FACE_PREPROCESSING_VERSION="v1"
export FACE_PROVIDER="${FACE_PROVIDER:-$TARGET_PROVIDER}"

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

# clean: o deploy não sincroniza target/, então recursos removidos (ex.: migrations antigas)
# ficariam em target/classes e seriam aplicados pelo Flyway.
./mvnw clean quarkus:dev -Dquarkus.test.continuous-testing=disabled

