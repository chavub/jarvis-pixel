#!/usr/bin/env bash
# Instalador de JARVIS Bridge para Ubuntu.
set -euo pipefail

MODEL="${JARVIS_MODEL:-qwen2.5:1.5b}"
PORT="${JARVIS_PORT:-8765}"
INSTALL_DIR="$HOME/.local/share/jarvis-bridge"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

echo "== JARVIS Bridge para Ubuntu =="

if ! command -v python3 >/dev/null 2>&1; then
  echo "Instalando Python 3..."
  sudo apt-get update && sudo apt-get install -y python3
fi

if ! command -v ollama >/dev/null 2>&1; then
  echo "Ollama no esta instalado. Instalando..."
  curl -fsSL https://ollama.com/install.sh | sh
fi

if command -v systemctl >/dev/null 2>&1; then
  sudo systemctl enable --now ollama 2>/dev/null || true
fi

echo "Descargando modelo $MODEL (si ya esta, no tarda)..."
ollama pull "$MODEL"

mkdir -p "$INSTALL_DIR"
cp "$SCRIPT_DIR/jarvis_bridge.py" "$INSTALL_DIR/jarvis_bridge.py"
chmod +x "$INSTALL_DIR/jarvis_bridge.py"

mkdir -p "$HOME/.config/systemd/user"
cat > "$HOME/.config/systemd/user/jarvis-bridge.service" <<EOF
[Unit]
Description=JARVIS Bridge (telefono <-> Ollama)
After=network-online.target

[Service]
ExecStart=/usr/bin/python3 $INSTALL_DIR/jarvis_bridge.py
Environment=JARVIS_MODEL=$MODEL
Environment=JARVIS_PORT=$PORT
Restart=on-failure
RestartSec=3

[Install]
WantedBy=default.target
EOF

systemctl --user daemon-reload
systemctl --user enable --now jarvis-bridge.service
loginctl enable-linger "$USER" 2>/dev/null || true

if command -v ufw >/dev/null 2>&1 && sudo ufw status | grep -qi "active"; then
  sudo ufw allow "$PORT/tcp" comment "JARVIS Bridge" || true
fi

sleep 2
IP="$(hostname -I | awk '{print $1}')"
echo
echo "============================================================"
echo " JARVIS Bridge instalado y corriendo."
echo " Interfaz en la PC : http://$IP:$PORT"
echo " En la app JARVIS del telefono, seccion Ollama, pon:"
echo "     http://$IP:$PORT"
echo " Modelo: $MODEL - Activa el interruptor hibrido y"
echo " toca PROBAR CONEXION CON LA PC."
echo "============================================================"
echo " Ver registro : journalctl --user -u jarvis-bridge -f"
echo " Reiniciar    : systemctl --user restart jarvis-bridge"
