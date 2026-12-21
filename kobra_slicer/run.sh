#!/usr/bin/env bash
set -e
mkdir -p /share/kobra_slicer/uploads /share/kobra_slicer/output /share/kobra_slicer/jobs /share/kobra_slicer/config
ADDON_VERSION="$(sed -n 's/^version:[[:space:]]*"\\([^"]*\\)".*/\\1/p' /addons/kobra_slicer/config.yaml 2>/dev/null | head -n 1)"
export KOBRA_ADDON_VERSION="${ADDON_VERSION:-unknown}"
export KX_GITHUB_TOKEN="$(python3 -c 'import json; print(json.load(open("/data/options.json")).get("github_token", ""))')"
export KX_AUTO_UPDATE="$(python3 -c 'import json; print(json.load(open("/data/options.json")).get("auto_update", True))')"
export KX_UPDATE_BRANCH="$(python3 -c 'import json; print(json.load(open("/data/options.json")).get("update_branch", "main"))')"
export KX_UPDATE_INTERVAL_HOURS="$(python3 -c 'import json; print(json.load(open("/data/options.json")).get("update_interval_hours", 24))')"
python3 /app/updater.py &
export KOBRA_SLICER_TOKEN="$(python3 -c 'import json; print(json.load(open("/data/options.json")).get("api_token", ""))')"
export MAX_UPLOAD_MB="$(python3 -c 'import json; print(json.load(open("/data/options.json")).get("max_upload_mb", 200))')"
export KOBRA_PRINTER_HOST="$(python3 -c 'import json; print(json.load(open("/data/options.json")).get("printer_host", ""))')"
export KOBRA_PRINTER_TLS_FINGERPRINT="$(python3 -c 'import json; print(json.load(open("/data/options.json")).get("printer_tls_fingerprint", ""))')"
export KOBRA_CLIENT_CERT="/share/kobra_slicer/config/anycubic_slicer.pem"
export KOBRA_CLIENT_KEY="/share/kobra_slicer/config/anycubic_slicer_key.pem"
export ORCA_BIN="/usr/local/bin/orca-slicer"
export ORCA_PROFILES="/opt/orca-profiles/Anycubic"
exec uvicorn main:app --host 0.0.0.0 --port 8098
