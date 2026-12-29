# JARVIS Bridge — interfaz en la computadora (Ubuntu + Ollama)

Puente entre la app JARVIS del teléfono y Ollama en tu PC con Ubuntu.
El teléfono le habla al puente por tu red local y el puente le habla a
Ollama en la misma PC. Respuestas en streaming: JARVIS empieza a hablar
frase por frase mientras el modelo sigue escribiendo, mucho más fluido.

## Instalar en Ubuntu

```bash
git clone https://github.com/chavub/jarvis-pixel.git
cd jarvis-pixel/pc-bridge
bash install-ubuntu.sh
```

El instalador descarga el modelo `qwen2.5:1.5b` si falta, deja el puente
como servicio (arranca solo) y te muestra la dirección, por ejemplo
`http://192.168.1.100:8765`.

## Conectar el teléfono

1. Teléfono y PC en el mismo Wi-Fi.
2. En JARVIS, sección **Ollama en tu computadora (híbrido)**, pon la
   dirección que mostró el instalador (`http://IP:8765`) y el modelo.
3. Activa el interruptor y toca **PROBAR CONEXIÓN CON LA PC**.

## Interfaz web

Abre `http://IP-DE-LA-PC:8765` en cualquier navegador de tu red para ver
el estado de Ollama, los modelos y probar preguntas con streaming.

## Notas

- Ollama no se expone a la red: solo escucha en la propia PC. El único
  puerto abierto en tu red local es el 8765 del puente.
- No abras ese puerto en tu router hacia internet. Para usarlo fuera de
  casa, mejor Tailscale en PC y teléfono y usar la IP de Tailscale.
- Modelo más rápido en PC modesta: `JARVIS_MODEL=qwen2.5:1.5b bash install-ubuntu.sh`
- Registro: `journalctl --user -u jarvis-bridge -f`
