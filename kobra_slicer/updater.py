#!/usr/bin/env python3
"""Private GitHub updater for the local Home Assistant Kobra X slicer add-on."""
import io
import json
import logging
import os
import re
import shutil
import tempfile
import threading
import time
import urllib.error
import urllib.request
import urllib.parse
import zipfile
from pathlib import Path

LOG = logging.getLogger("kobra_slicer.updater")
REPO = "mylan52/KobraXRemote"
BRANCH = os.environ.get("KX_UPDATE_BRANCH", "main")
TOKEN = os.environ.get("KX_GITHUB_TOKEN", "").strip()
ENABLED = os.environ.get("KX_AUTO_UPDATE", "true").lower() in ("1", "true", "yes", "on")
def configured_interval_seconds():
    try:
        hours = int(os.environ.get("KX_UPDATE_INTERVAL_HOURS", "24"))
    except (TypeError, ValueError, OverflowError):
        hours = 24
    return min(max(hours, 1), 168) * 3600


INTERVAL = configured_interval_seconds()
ADDON_DIR = Path("/addons/kobra_slicer")
SHARE_DIR = Path("/share/kobra_slicer")
STATE_FILE = SHARE_DIR / "config" / "auto_update_state.json"
SUPERVISOR_TOKEN = os.environ.get("SUPERVISOR_TOKEN", "")

def request(url, headers=None, timeout=90):
    req = urllib.request.Request(url, headers=headers or {})
    with urllib.request.urlopen(req, timeout=timeout) as response:
        return response.read(), response.headers

def github_headers():
    headers = {
        "Accept": "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28",
        "User-Agent": "KobraXRemote-HomeAssistant-Updater",
    }
    # The repository is public: a token is optional and only raises API limits.
    if TOKEN:
        headers["Authorization"] = "Bearer " + TOKEN
    return headers

def current_state():
    try:
        return json.loads(STATE_FILE.read_text())
    except Exception:
        return {}

def save_state(data):
    STATE_FILE.parent.mkdir(parents=True, exist_ok=True)
    tmp = STATE_FILE.with_suffix(".tmp")
    tmp.write_text(json.dumps(data, indent=2))
    os.replace(tmp, STATE_FILE)

def fetch_latest():
    if (not isinstance(BRANCH, str) or not re.fullmatch(r"[A-Za-z0-9._/-]{1,100}", BRANCH)
            or BRANCH.startswith("/") or BRANCH.endswith("/") or ".." in BRANCH or "//" in BRANCH):
        raise RuntimeError("Nom de branche GitHub invalide.")
    raw, _ = request(
        f"https://api.github.com/repos/{REPO}/commits/{urllib.parse.quote(BRANCH, safe='')}",
        github_headers(),
        timeout=30,
    )
    commit = json.loads(raw.decode("utf-8"))
    sha = commit.get("sha", "")
    if not isinstance(sha, str) or not re.fullmatch(r"[0-9a-f]{40}", sha):
        raise RuntimeError("GitHub a retourné un identifiant de commit invalide.")
    return sha

def install_commit(sha):
    archive_url = f"https://api.github.com/repos/{REPO}/zipball/{sha}"
    raw, _ = request(archive_url, github_headers(), timeout=180)
    with tempfile.TemporaryDirectory(prefix=".kx-update-", dir="/addons") as temp:
        temp_path = Path(temp)
        with zipfile.ZipFile(io.BytesIO(raw)) as archive:
            names = archive.namelist()
            roots = {name.split("/", 1)[0] for name in names if "/" in name}
            if len(roots) != 1:
                raise RuntimeError("Archive GitHub inattendue.")
            root = next(iter(roots))
            prefix = root + "/kobra_slicer/"
            entries = [n for n in names if n.startswith(prefix) and not n.endswith("/")]
            if not entries:
                raise RuntimeError("Le dossier kobra_slicer est absent de l'archive.")
            stage = temp_path / "new_addon"
            stage.mkdir()
            for name in entries:
                relative = name[len(prefix):]
                target = (stage / relative).resolve()
                if not str(target).startswith(str(stage.resolve()) + os.sep):
                    raise RuntimeError("Chemin de fichier invalide dans l'archive.")
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes(archive.read(name))
        required = ("config.yaml", "Dockerfile", "run.sh", "server/main.py")
        if any(not (stage / item).is_file() for item in required):
            raise RuntimeError("Archive incomplète : fichiers essentiels absents.")
        config_text = (stage / "config.yaml").read_text()
        if 'slug: "kobra_x_slicer"' not in config_text and "slug: kobra_x_slicer" not in config_text:
            raise RuntimeError("Le slug de l'add-on ne correspond pas.")
        os.chmod(stage / "run.sh", 0o755)
        backup = temp_path / "previous_addon"
        if backup.exists():
            shutil.rmtree(backup)
        os.replace(ADDON_DIR, backup)
        try:
            os.replace(stage, ADDON_DIR)
        except Exception:
            os.replace(backup, ADDON_DIR)
            raise

def supervisor_request(url, data=None, timeout=30):
    if not SUPERVISOR_TOKEN:
        raise RuntimeError("Jeton Supervisor indisponible.")
    headers = {
        "Authorization": "Bearer " + SUPERVISOR_TOKEN,
        "Content-Type": "application/json",
        "Accept": "application/json",
    }
    req = urllib.request.Request(url, data=data, headers=headers, method="POST" if data is not None else "GET")
    try:
        with urllib.request.urlopen(req, timeout=timeout) as response:
            raw = response.read()
            return json.loads(raw.decode("utf-8")) if raw else {}
    except urllib.error.HTTPError as exc:
        detail = exc.read().decode("utf-8", errors="replace").strip()
        raise RuntimeError(
            f"Supervisor HTTP {exc.code} sur {url}: {detail or exc.reason}"
        ) from exc

def rebuild():
    # The rebuild endpoint does not accept the special "self" alias.
    # Resolve the real installed app slug first (repository hash + add-on slug).
    info = supervisor_request("http://supervisor/addons/self/info")
    app_info = info.get("data", info) if isinstance(info, dict) else {}
    app_slug = app_info.get("slug") if isinstance(app_info, dict) else None
    if not isinstance(app_slug, str) or not re.fullmatch(r"[a-z0-9_-]{1,128}", app_slug):
        raise RuntimeError("Le Supervisor n'a pas retourné un slug d'add-on valide.")
    body = json.dumps({"force": True}).encode()
    supervisor_request(
        "http://supervisor/addons/" + urllib.parse.quote(app_slug, safe="_-") + "/rebuild",
        data=body,
        timeout=300,
    )

def check_once():
    latest = fetch_latest()
    state = current_state()
    if state.get("commit") == latest and state.get("status") == "rebuilt":
        LOG.info("Add-on déjà à jour (commit %s).", latest[:12])
        return
    if state.get("commit") == latest and state.get("status") == "rebuild_pending":
        LOG.warning("La reconstruction du commit %s était en attente ; nouvelle tentative.", latest[:12])
        rebuild()
        save_state({"commit": latest, "updated_at": int(time.time()), "status": "rebuilt"})
        return
    LOG.info("Nouvelle version détectée sur GitHub (%s).", latest[:12])
    install_commit(latest)
    # Persist the pending state before asking Supervisor to rebuild. If the
    # request fails or the container restarts early, the next cycle retries it.
    save_state({"commit": latest, "updated_at": int(time.time()), "status": "rebuild_pending"})
    LOG.info("Sources mises à jour. Demande de reconstruction de l'add-on au Supervisor.")
    rebuild()
    save_state({"commit": latest, "updated_at": int(time.time()), "status": "rebuilt"})

def run():
    if not ENABLED:
        LOG.info("Mise à jour automatique désactivée dans les options.")
        return
    if TOKEN:
        LOG.info("Vérification GitHub authentifiée activée.")
    else:
        LOG.info("Vérification GitHub publique activée sans jeton ; limites API anonymes applicables.")
    LOG.info("Dépôt suivi : %s, branche : %s, intervalle : %s h.", REPO, BRANCH, INTERVAL // 3600)
    time.sleep(60)
    while True:
        try:
            check_once()
        except Exception:
            LOG.exception("Échec de la mise à jour automatique; nouvel essai ultérieur.")
        time.sleep(INTERVAL)

if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")
    run()
