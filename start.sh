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

# 2. Iniciar Serviço Facial (Face Service na porta 8000)
echo "2/3. Iniciando Face Service na porta 8000..."
PYTHON_BIN="$SCRIPT_DIR/face-service/.venv/bin/python"
if [ ! -f "$PYTHON_BIN" ]; then
    PYTHON_BIN="python3"
fi

# Inicia o face service em background
"$PYTHON_BIN" "$SCRIPT_DIR/face-service/mock_server.py" >/dev/null 2>&1 &
FACE_PID=$!

echo "Aguardando Face Service responder..."
for _ in {1..20}; do
    if curl -s http://localhost:8000/health >/dev/null 2>&1; then
        break
    fi
    sleep 1
done
echo "✔ Face Service pronto!"

# 3. Iniciar API Principal (Quarkus na porta 3001)
echo "3/3. Iniciando BioCaptureAPI (Quarkus na porta 3001)..."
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

