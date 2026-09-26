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

# Garante que o contrato facial ativo padrão esteja cadastrado caso a tabela já exista
docker compose exec -T postgres psql -U postgres -d sourceafis -c "
DO \$\$
BEGIN
    IF EXISTS (SELECT FROM information_schema.tables WHERE table_name = 'face_model_contracts') THEN
        INSERT INTO face_model_contracts (purpose, model_id, model_digest, preprocessing_version, embedding_dimension, norm_tolerance, active)
        VALUES ('identification', 'test-model', 'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa', 'test-v1', 512, 0.002, TRUE)
        ON CONFLICT (model_id, model_digest, preprocessing_version) DO UPDATE SET active = TRUE;
    END IF;
END \$\$;
" >/dev/null 2>&1 || true

# 2. Iniciar Serviço Facial (Face Service na porta 8000)
echo "2/3. Iniciando Face Service na porta 8000..."
# Encerra qualquer processo anterior na porta 8000
if command -v fuser >/dev/null 2>&1; then
    fuser -k 8000/tcp >/dev/null 2>&1 || true
fi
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

