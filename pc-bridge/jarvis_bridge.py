#!/usr/bin/env python3
"""
JARVIS Bridge para Ubuntu.

Puente entre el teléfono (app JARVIS) y Ollama corriendo en esta PC.
Ventajas frente a conectar el teléfono directo a Ollama:
- Ollama queda solo en localhost (no se expone a la red).
- Respuestas en streaming: el teléfono empieza a hablar frase por frase
  mientras el modelo sigue escribiendo. Mucho más fluido.
- Memoria de conversación en la PC.
- Modelo siempre caliente (keep_alive) para no esperar la carga.
- Interfaz web en http://IP-DE-LA-PC:8765 para probar y ver estado.

Sin dependencias: solo la librería estándar de Python 3.
Variables de entorno:
  JARVIS_PORT   puerto del puente (8765)
  OLLAMA_URL    URL de Ollama (http://127.0.0.1:11434)
  JARVIS_MODEL  modelo por defecto (qwen2.5:1.5b)
  JARVIS_TOKEN  token opcional; si se define, el teléfono debe enviarlo
                en la cabecera X-Jarvis-Token.
"""

import json
import os
import socket
import threading
import urllib.error
import urllib.request
from collections import defaultdict, deque
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT = int(os.environ.get("JARVIS_PORT", "8765"))
OLLAMA_URL = os.environ.get("OLLAMA_URL", "http://127.0.0.1:11434").rstrip("/")
DEFAULT_MODEL = os.environ.get("JARVIS_MODEL", "qwen2.5:1.5b")
TOKEN = os.environ.get("JARVIS_TOKEN", "")

# Memoria corta por sesión (teléfono, web, etc.)
SESSIONS = defaultdict(lambda: deque(maxlen=24))
SESSION_LOCK = threading.Lock()


def local_ip() -> str:
    try:
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        sock.connect(("8.8.8.8", 80))
        ip = sock.getsockname()[0]
        sock.close()
        return ip
    except OSError:
        return "127.0.0.1"


def ollama_request(path, payload=None, timeout=10):
    url = OLLAMA_URL + path
    data = None
    headers = {"Content-Type": "application/json"}
    if payload is not None:
        data = json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(url, data=data, headers=headers)
    return urllib.request.urlopen(req, timeout=timeout)


def ollama_models():
    with ollama_request("/api/tags", timeout=5) as resp:
        data = json.loads(resp.read().decode("utf-8"))
    return [m.get("name", "") for m in data.get("models", []) if m.get("name")]


def warmup(model):
    """Carga el modelo en memoria y lo mantiene caliente."""
    try:
        payload = {
            "model": model,
            "messages": [{"role": "user", "content": "hola"}],
            "stream": False,
            "keep_alive": "60m",
            "options": {"num_predict": 1},
        }
        with ollama_request("/api/chat", payload, timeout=180) as resp:
            resp.read()
        return True
    except Exception:
        return False


PAGE = """<!doctype html>
<html lang="es"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>JARVIS Bridge</title>
<style>
  body{background:#040914;color:#fff;font-family:system-ui,sans-serif;margin:0;
       display:flex;flex-direction:column;align-items:center;padding:24px}
  h1{color:#ff7a00;letter-spacing:4px;margin:8px}
  .core{width:150px;height:150px;border-radius:50%;margin:18px;
    background:radial-gradient(circle at 42% 38%,#fff6dc,#ffb347 35%,#ff7a00 62%,transparent 72%);
    box-shadow:0 0 60px 18px rgba(255,110,0,.45);
    animation:pulse 2.6s ease-in-out infinite}
  @keyframes pulse{0%,100%{transform:scale(1)}50%{transform:scale(1.07)}}
  .card{background:#0a1d2f;border:1px solid #ff7a0055;border-radius:14px;
    padding:16px;max-width:640px;width:100%;margin:8px}
  code{color:#ffb347} button{background:#ff7a00;border:0;border-radius:10px;
    padding:10px 18px;font-weight:700;cursor:pointer}
  input,select{width:100%;padding:10px;border-radius:10px;border:1px solid #ffffff44;
    background:#040914;color:#fff;margin:6px 0;box-sizing:border-box}
  #out{white-space:pre-wrap;min-height:60px}
  .ok{color:#7dff9a}.bad{color:#ff7d7d}
</style></head><body>
<div class="core"></div>
<h1>JARVIS</h1>
<div class="card">
  <div id="status">Comprobando Ollama…</div>
  <p>En la app JARVIS del teléfono, en <b>Ollama en tu computadora</b>, pon:<br>
  <code id="phoneUrl"></code></p>
</div>
<div class="card">
  <label>Modelo <select id="model"></select></label>
  <input id="prompt" placeholder="Pregúntale algo a JARVIS…">
  <button onclick="ask()">Preguntar</button>
  <button onclick="warm()">Calentar modelo</button>
  <p id="out"></p>
</div>
<script>
const $=id=>document.getElementById(id);
$('phoneUrl').textContent='http://'+location.hostname+':'+location.port;
async function refresh(){
  try{
    const r=await fetch('/api/health'); const d=await r.json();
    $('status').innerHTML=d.ollama
      ? '<span class="ok">● Ollama conectado</span> · Modelos: '+d.models.join(', ')
      : '<span class="bad">● Ollama no responde</span> en '+d.ollama_url;
    $('model').innerHTML=d.models.map(m=>'<option>'+m+'</option>').join('');
    if(d.model) $('model').value=d.model;
  }catch(e){ $('status').innerHTML='<span class="bad">● Puente sin respuesta</span>'; }
}
async function ask(){
  $('out').textContent='';
  const r=await fetch('/api/chat',{method:'POST',
    headers:{'Content-Type':'application/json'},
    body:JSON.stringify({model:$('model').value,prompt:$('prompt').value,
      session:'web',stream:true})});
  const reader=r.body.getReader(); const dec=new TextDecoder(); let buf='';
  while(true){
    const {done,value}=await reader.read(); if(done)break;
    buf+=dec.decode(value,{stream:true});
    const lines=buf.split('\\n'); buf=lines.pop();
    for(const line of lines){
      if(!line.trim())continue;
      try{const j=JSON.parse(line);
        $('out').textContent+=(j.message?.content||j.response||'');
      }catch(e){}
    }
  }
}
async function warm(){
  $('out').textContent='Calentando modelo…';
  const r=await fetch('/api/warmup',{method:'POST',
    headers:{'Content-Type':'application/json'},
    body:JSON.stringify({model:$('model').value})});
  const d=await r.json();
  $('out').textContent=d.ok?'Modelo caliente y listo.':'No se pudo calentar el modelo.';
}
refresh();
</script></body></html>
"""


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        print("[jarvis-bridge]", fmt % args)

    def _authorized(self):
        if not TOKEN:
            return True
        return self.headers.get("X-Jarvis-Token", "") == TOKEN

    def _send_json(self, code, obj):
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _read_json(self):
        length = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(length) if length else b"{}"
        try:
            return json.loads(raw.decode("utf-8"))
        except (ValueError, UnicodeDecodeError):
            return {}

    def do_GET(self):
        if self.path in ("/", "/index.html"):
            body = PAGE.encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return
        if self.path == "/api/health":
            try:
                models = ollama_models()
                self._send_json(200, {
                    "ok": True, "ollama": True, "models": models,
                    "model": DEFAULT_MODEL, "ollama_url": OLLAMA_URL,
                    "bridge": "jarvis-bridge", "ip": local_ip(), "port": PORT,
                })
            except Exception as exc:
                self._send_json(200, {
                    "ok": False, "ollama": False, "models": [],
                    "model": DEFAULT_MODEL, "ollama_url": OLLAMA_URL,
                    "bridge": "jarvis-bridge", "error": str(exc),
                })
            return
        if self.path == "/api/tags":
            try:
                self._send_json(200, {"models": [{"name": m} for m in ollama_models()]})
            except Exception as exc:
                self._send_json(502, {"error": str(exc)})
            return
        self._send_json(404, {"error": "not found"})

    def do_POST(self):
        if not self._authorized():
            self._send_json(401, {"error": "token inválido"})
            return
        if self.path == "/api/warmup":
            data = self._read_json()
            model = data.get("model") or DEFAULT_MODEL
            self._send_json(200, {"ok": warmup(model), "model": model})
            return
        if self.path != "/api/chat":
            self._send_json(404, {"error": "not found"})
            return

        data = self._read_json()
        model = data.get("model") or DEFAULT_MODEL
        system = data.get("system") or ""
        prompt = data.get("prompt") or ""
        session = data.get("session") or "pixel"
        stream = bool(data.get("stream", True))

        # Acepta también el formato nativo de Ollama (messages).
        messages = data.get("messages")
        if not messages:
            with SESSION_LOCK:
                history = list(SESSIONS[session])
            messages = []
            if system:
                messages.append({"role": "system", "content": system})
            messages.extend(history)
            if prompt:
                messages.append({"role": "user", "content": prompt})

        payload = {
            "model": model,
            "messages": messages,
            "stream": stream,
            "keep_alive": "60m",
            "options": {
                "temperature": 0.8,
                "num_ctx": 1024,
                "num_predict": 220,
                "num_thread": os.cpu_count() or 4,
            },
        }

        try:
            resp = ollama_request("/api/chat", payload, timeout=300)
        except urllib.error.HTTPError as exc:
            detail = exc.read().decode("utf-8", "replace")[:300]
            self._send_json(502, {"error": f"Ollama HTTP {exc.code}: {detail}"})
            return
        except Exception as exc:
            self._send_json(502, {"error": f"No pude llegar a Ollama: {exc}"})
            return

        if not stream:
            raw = resp.read().decode("utf-8", "replace")
            try:
                parsed = json.loads(raw)
                text = parsed.get("message", {}).get("content", "")
            except ValueError:
                text = ""
            self._remember(session, prompt, text)
            self._send_json(200, {"response": text, "model": model})
            return

        # Streaming NDJSON: cada línea es un pedazo de la respuesta.
        self.send_response(200)
        self.send_header("Content-Type", "application/x-ndjson; charset=utf-8")
        self.send_header("Cache-Control", "no-cache")
        self.end_headers()
        full = []
        try:
            for raw_line in resp:
                if not raw_line.strip():
                    continue
                self.wfile.write(raw_line)
                self.wfile.flush()
                try:
                    chunk = json.loads(raw_line.decode("utf-8"))
                    full.append(chunk.get("message", {}).get("content", ""))
                except ValueError:
                    pass
        except (BrokenPipeError, ConnectionResetError):
            pass
        self._remember(session, prompt, "".join(full))

    def _remember(self, session, prompt, answer):
        if not prompt or not answer:
            return
        with SESSION_LOCK:
            SESSIONS[session].append({"role": "user", "content": prompt})
            SESSIONS[session].append({"role": "assistant", "content": answer})


def main():
    server = ThreadingHTTPServer(("0.0.0.0", PORT), Handler)
    ip = local_ip()
    print("=" * 60)
    print("JARVIS Bridge listo")
    print(f"  Interfaz web : http://{ip}:{PORT}")
    print(f"  En el teléfono pon esta dirección: http://{ip}:{PORT}")
    print(f"  Ollama       : {OLLAMA_URL}  modelo: {DEFAULT_MODEL}")
    print("=" * 60)
    threading.Thread(target=warmup, args=(DEFAULT_MODEL,), daemon=True).start()
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nApagando JARVIS Bridge…")


if __name__ == "__main__":
    main()
