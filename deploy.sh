#!/usr/bin/env bash
set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

REMOTE_USER="${REMOTE_USER:-pedro}"
REMOTE_HOST="${REMOTE_HOST:-192.168.68.50}"
REMOTE_WIN_DIR="${REMOTE_WIN_DIR:-D:/biocaptureapi}"
REMOTE_WSL_DIR="${REMOTE_WSL_DIR:-/mnt/d/biocaptureapi}"
REMOTE_WSL_DISTRO="${REMOTE_WSL_DISTRO:-}"

WSL_CMD="wsl"
if [ -n "$REMOTE_WSL_DISTRO" ]; then
    WSL_CMD="wsl -d $REMOTE_WSL_DISTRO"
fi

echo "=========================================="
echo "  Deploy & Execução: BioCaptureAPI"
echo "  Destino: $REMOTE_USER@$REMOTE_HOST"
echo "=========================================="

echo "1/2. Sincronizando fontes deste computador para o servidor remoto ($REMOTE_WIN_DIR)..."
# Garante que o diretório remoto exista
ssh "$REMOTE_USER@$REMOTE_HOST" "cmd /c \"if not exist $REMOTE_WIN_DIR mkdir $REMOTE_WIN_DIR\"" 2>/dev/null || true

# Sincroniza arquivos removendo os que foram excluídos/renomeados localmente
rsync -avz --delete \
    --exclude='.git' \
    --exclude='target' \
    --exclude='.venv' \
    --exclude='face-service/.venv' \
    --exclude='face-service/models' \
    --exclude='__pycache__' \
    --exclude='*.log' \
    --exclude='*.local.md' \
    --exclude='.idea' \
    --exclude='.vscode' \
    -e ssh --rsync-path="wsl rsync" \
    "$SCRIPT_DIR/" "$REMOTE_USER@$REMOTE_HOST:$REMOTE_WSL_DIR/"

echo "✔ Fontes transferidos com sucesso!"
echo ""

echo "2/2. Iniciando processo no ambiente WSL remoto ($REMOTE_WSL_DIR)..."
ssh -t "$REMOTE_USER@$REMOTE_HOST" "$WSL_CMD bash -lc \"cd $REMOTE_WSL_DIR && chmod +x start.sh mvnw 2>/dev/null || true; ./start.sh\""