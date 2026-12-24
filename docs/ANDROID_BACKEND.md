# Running the Modly PC backend for Android

The Android app talks to the **same FastAPI backend as the desktop app**
(`api/main.py` in the upstream repo). The desktop app starts it on
`127.0.0.1` for itself only, so to reach it from your phone you start it
manually on your LAN. Nothing in the backend needs to change — the upstream
`api_guard` already allows non-browser callers (this app, scripts, curl) and
IP-address `Host` headers.

## 1. Install (once, on the PC with the GPU)

```bash
git clone https://github.com/lightningpixel/modly.git
cd modly/api
python -m venv .venv
# Windows:        .venv\Scripts\activate
# Linux / macOS:  source .venv/bin/activate
pip install -r requirements.txt
```

Install/download at least one model in the **desktop Modly app**
(Models → Extensions → install an extension → download weights), because the
phone lists models that are *downloaded on the PC*.

## 2. Run on the LAN

From the `modly/api` folder (with the venv active):

```bash
uvicorn main:app --host 0.0.0.0 --port 8765
```

Helpers in this repo: `scripts/run-modly-backend-lan.sh` (Linux/macOS) and
`scripts/run-modly-backend-lan.bat` (Windows) do the same from a Modly clone.

> ⚠️ `--host 0.0.0.0` exposes the API to your whole LAN. It has no auth —
> the same trust model as the desktop's local API. Only use it on a network
> you trust, and stop the server when you're done. The Android app sends no
> `Origin` header, which is exactly the "non-browser caller" case the
> upstream guard allows.

Optional environment (see `api/services/api_guard.py` upstream):
`MODLY_HOSTS`, `MODLY_ORIGINS` if you also want to call it from a browser page.

## 3. Point the phone at it

Find your PC's LAN IP (Windows: `ipconfig`; Linux/macOS: `hostname -I` /
`ipconfig getifaddr en0`), then in Modly Android:

**Settings → Backend base URL** → `http://192.168.1.20:8765` ← your PC's IP
→ **Save** → **Test connection** (must say ✓ Connected).

Phone and PC must be on the same Wi-Fi/VLAN. If the test fails, check in order:
1. Server terminal shows requests hitting it? (If not: wrong IP/port, phone not on same network, or firewall.)
2. Windows Firewall: allow Python/uvicorn inbound on port 8765 (Private network).
3. `curl http://<PC-IP>:8765/health` from another device should return
   `{"status":"ok","service":"modly"}`.

## 4. What the phone uses

| Phone page | Backend call |
|---|---|
| Home status | `GET /health`, `GET /workflow-runs?limit=4` |
| Generate → model list | `GET /model/all` (only `downloaded` ones) |
| Generate → params | `GET /model/params?model_id=…` (dynamic form, like desktop) |
| Generate → run | `POST /generate/from-image` (multipart: image, model_id, collection, remesh, enable_texture, texture_resolution, params) |
| Generate → progress | `GET /generate/status/{job_id}` polling, `POST /generate/cancel/{job_id}` |
| Generate → result | `GET /workspace/…` (the `output_url`) → saved into the phone Library |
| Models → Load | `POST /model/switch?model_id=…` |

Generation happens on the PC GPU and can take seconds to minutes depending on
the model; the mesh (usually `.glb`) is then downloaded to the phone and opened
in the built-in 3D viewer.

## Troubleshooting

- **"Backend unreachable"** — see step 3 checklist. The #1 cause is the
  desktop app running instead of the manual `uvicorn --host 0.0.0.0` server
  (desktop binds `127.0.0.1` only, unreachable from the phone).
- **Model list empty** — no weights downloaded on the PC yet; install them in
  desktop Modly, then tap Refresh on the phone's Models page.
- **Generation returns an error toast** — read the PC terminal; usually the
  chosen model isn't downloaded, or the GPU is out of memory. Try SF3D or a
  smaller Mini model, and disable Texture.
- **Viewer's mesh looks untextured** — expected on Android v0.1 (see README
  Limitations): geometry + base colour are shown, diffuse textures are not yet.
