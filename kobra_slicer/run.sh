#!/usr/bin/env bash
set -e
mkdir -p /share/kobra_slicer/uploads /share/kobra_slicer/output /share/kobra_slicer/jobs /share/kobra_slicer/config
ADDON_VERSION="$(sed -n 's/^version:[[:space:]]*"\([^"]*\)".*/\1/p' /app/addon-config.yaml 2>/dev/null | head -n 1)"
export KOBRA_ADDON_VERSION="${ADDON_VERSION:-unknown}"
# Les mises à jour du conteneur sont exclusivement gérées par Home Assistant Supervisor.
# Sur HAOS, l’API Core est exposée sur le port HTTP 80 ; conserve la validation du jeton HA utilisateur.
# Conserver l'ancienne adresse en repli pour les installations existantes.
# L'option permet de changer de serveur/port sans modifier le conteneur.
export KOBRA_HA_API_URL="$(python3 -c 'import json; options=json.load(open("/data/options.json")); print(options.get("ha_api_url", "") or "http://192.168.1.29:80/api/")')"
export MAX_UPLOAD_MB="$(python3 -c 'import json; print(json.load(open("/data/options.json")).get("max_upload_mb", 200))')"
export KOBRA_PRINTER_HOST="$(python3 -c 'import json; print(json.load(open("/data/options.json")).get("printer_host", ""))')"
export KOBRA_PRINTER_TLS_FINGERPRINT="$(python3 -c 'import json; print(json.load(open("/data/options.json")).get("printer_tls_fingerprint", ""))')"
export KOBRA_CLIENT_CERT="/share/kobra_slicer/config/anycubic_slicer.pem"
export KOBRA_CLIENT_KEY="/share/kobra_slicer/config/anycubic_slicer_key.pem"
export ORCA_BIN="/usr/local/bin/orca-slicer"
export ORCA_PROFILES="/opt/orca-profiles/Anycubic"
exec uvicorn main:app --host 0.0.0.0 --port 8098
