import base64
import json
import os
import hmac
import re
import shutil
import ssl
import subprocess
import tempfile
import threading
import uuid
from pathlib import Path
from typing import Optional

from fastapi import FastAPI, UploadFile, File, Header, HTTPException, Request
from fastapi.responses import FileResponse
from printer_lan import PrinterLanError, monitor

ROOT = Path(os.environ.get("KOBRA_DATA_DIR", "/share/kobra_slicer"))
JOBS = ROOT / "jobs"
CONFIG = ROOT / "config"
ORCA = Path(os.environ.get("ORCA_BIN", "/usr/local/bin/orca-slicer"))
PROFILE_ROOT = Path(os.environ.get("ORCA_PROFILES", "/opt/orca-profiles/Anycubic"))
MACHINE_DIR = PROFILE_ROOT / "machine"
PROCESS_DIR = PROFILE_ROOT / "process"
FILAMENT_DIR = PROFILE_ROOT / "filament"
TOKEN = os.environ.get("KOBRA_SLICER_TOKEN", "")
PRINTER_HOST = os.environ.get("KOBRA_PRINTER_HOST", "192.168.1.33").strip()
MAX_UPLOAD_MB = int(os.environ.get("MAX_UPLOAD_MB", "200"))
MAX_CERT_REQUEST_BYTES = 1024 * 1024
SLICE_LOCK = threading.Lock()

MACHINE = "Anycubic Kobra X 0.4 nozzle"
PROCESS_PRESETS = {
    "0.08mm Standard": "0.08mm Standard @Anycubic Kobra X 0.4 nozzle.json",
    "0.12mm High Quality": "0.12mm High Quality @Anycubic Kobra X 0.4 nozzle.json",
    "0.12mm Standard": "0.12mm Standard @Anycubic Kobra X 0.4 nozzle.json",
    "0.16mm High Quality": "0.16mm High Quality @Anycubic Kobra X 0.4 nozzle.json",
    "0.16mm Standard": "0.16mm Standard @Anycubic Kobra X 0.4 nozzle.json",
    "0.20mm High Quality": "0.20mm High Quality @Anycubic Kobra X 0.4 nozzle.json",
    "0.20mm Standard": "0.20mm Standard @Anycubic Kobra X 0.4 nozzle.json",
    "0.24mm Standard": "0.24mm Standard @Anycubic Kobra X 0.4 nozzle.json",
    "0.28mm Standard": "0.28mm Standard @Anycubic Kobra X 0.4 nozzle.json",
}
FILAMENT_PRESETS = {
    "Anycubic PLA": "Anycubic PLA @Anycubic Kobra X 0.4 nozzle.json",
    "Anycubic PLA+": "Anycubic PLA+ @Anycubic Kobra X 0.4 nozzle.json",
    "Anycubic PLA Matte": "Anycubic PLA Matte @Anycubic Kobra X 0.4 nozzle.json",
    "Anycubic PLA Silk": "Anycubic PLA Silk @Anycubic Kobra X 0.4 nozzle.json",
    "Anycubic PLA High Speed": "Anycubic PLA High Speed @Anycubic Kobra X 0.4 nozzle.json",
    "Anycubic PETG": "Anycubic PETG @Anycubic Kobra X 0.4 nozzle.json",
    "Anycubic TPU 95A": "Anycubic TPU 95A @Anycubic Kobra X 0.4 nozzle.json",
    "Anycubic ABS": "Anycubic ABS @Anycubic Kobra X 0.4 nozzle.json",
    "Anycubic ASA": "Anycubic ASA @Anycubic Kobra X 0.4 nozzle.json",
}

for directory in (JOBS, CONFIG):
    directory.mkdir(parents=True, exist_ok=True)

app = FastAPI(title="Kobra X Slicer API", version="0.2.0")


def authorize(value: Optional[str]):
    if not TOKEN:
        raise HTTPException(503, "Jeton API non configuré dans les options de l'add-on.")
    if not isinstance(value, str) or not hmac.compare_digest(value, "Bearer " + TOKEN):
        raise HTTPException(401, "Jeton API invalide.")


def job_folder(job_id: str) -> Path:
    if not job_id.isalnum() or len(job_id) != 16:
        raise HTTPException(400, "Identifiant de tâche invalide.")
    path = JOBS / job_id
    if not path.is_dir():
        raise HTTPException(404, "Tâche introuvable.")
    return path


def profile_status():
    return {
        "machine": (MACHINE_DIR / (MACHINE + ".json")).is_file(),
        "process_count": sum((PROCESS_DIR / f).is_file() for f in PROCESS_PRESETS.values()),
        "filament_count": sum((FILAMENT_DIR / f).is_file() for f in FILAMENT_PRESETS.values()),
        "engine": ORCA.is_file(),
    }


@app.get("/health")
def health():
    status = profile_status()
    return {
        "ok": status["engine"] and status["machine"] and status["process_count"] > 0 and status["filament_count"] > 0,
        "engine": "OrcaSlicer",
        "machine_profile": MACHINE,
        "profile_status": status,
    }



def identify_printer():
    """Read-only LAN identity check. Never returns the rotating LAN token."""
    import ipaddress
    import urllib.error
    import urllib.request

    if not PRINTER_HOST:
        raise HTTPException(503, "Adresse IP de la Kobra X non configurée.")
    try:
        address = ipaddress.ip_address(PRINTER_HOST)
    except ValueError:
        raise HTTPException(400, "L'adresse de l'imprimante doit être une IP littérale.")
    if address.version != 4 or not address.is_private or address.is_loopback or address.is_link_local:
        raise HTTPException(400, "L'imprimante doit utiliser une adresse IPv4 privée du réseau local.")

    request = urllib.request.Request(
        f"http://{address.compressed}:18910/info",
        headers={"Accept": "*/*", "User-Agent": "KobraXRemote/0.3"},
    )
    try:
        with urllib.request.urlopen(request, timeout=5) as response:
            payload = json.loads(response.read(65536).decode("utf-8"))
    except (urllib.error.URLError, TimeoutError, OSError):
        raise HTTPException(503, "Imprimante inaccessible sur le port LAN 18910.")
    except (UnicodeDecodeError, json.JSONDecodeError):
        raise HTTPException(502, "Réponse /info invalide.")
    if not isinstance(payload, dict):
        raise HTTPException(502, "Réponse /info invalide.")
    model_id = str(payload.get("modelId", ""))
    lan_mode = str(payload.get("ctrlType", "")).lower() == "lan"
    if not lan_mode:
        raise HTTPException(409, "Le mode LAN de l'imprimante n'est pas actif.")
    if model_id != "20030":
        raise HTTPException(409, f"Modèle Anycubic non pris en charge : {model_id or 'inconnu'}.")
    return {
        "ok": True,
        "host": address.compressed,
        "model": payload.get("modelName") or "Anycubic Kobra X",
        "model_id": model_id,
        "lan_mode": True,
        "firmware": None,
        "stage": "http_identity_only",
        "message": "Identité LAN confirmée. Aucune commande ni impression envoyée.",
    }


@app.get("/api/printer/status")
def printer_status(authorization: Optional[str] = Header(None)):
    authorize(authorization)
    try:
        return monitor.connect_readonly()
    except PrinterLanError as exc:
        raise HTTPException(exc.status, str(exc))


@app.get("/api/printer/identify")
def printer_identify(authorization: Optional[str] = Header(None)):
    authorize(authorization)
    return identify_printer()



@app.post("/api/printer/certificate")
async def install_printer_certificate(request: Request, authorization: Optional[str] = Header(None)):
    """Install the locally extracted Anycubic client identity after validating its certificate/key pair."""
    authorize(authorization)
    content_length = request.headers.get("content-length")
    if content_length:
        try:
            if int(content_length) > MAX_CERT_REQUEST_BYTES:
                raise HTTPException(413, "Requête de certificats trop volumineuse.")
        except ValueError:
            raise HTTPException(400, "En-tête Content-Length invalide.")
    body = bytearray()
    async for chunk in request.stream():
        if len(body) + len(chunk) > MAX_CERT_REQUEST_BYTES:
            raise HTTPException(413, "Requête de certificats trop volumineuse.")
        body.extend(chunk)
    try:
        payload = json.loads(body)
    except (UnicodeDecodeError, ValueError):
        raise HTTPException(400, "Corps JSON invalide.")
    if not isinstance(payload, dict):
        raise HTTPException(400, "Corps JSON invalide.")
    cert_values, key_values = payload.get("certificates"), payload.get("keys")
    if not isinstance(cert_values, list) or not isinstance(key_values, list):
        raise HTTPException(400, "Certificats et clés manquants.")
    if not 1 <= len(cert_values) <= 8 or not 1 <= len(key_values) <= 4:
        raise HTTPException(400, "Nombre de certificats ou de clés invalide.")

    def decode_blocks(values, pattern, label):
        blocks = []
        for value in values:
            if not isinstance(value, str) or len(value) > 65536:
                raise HTTPException(400, f"Bloc {label} invalide ou trop volumineux.")
            try:
                raw = base64.b64decode(value, validate=True)
                text = raw.decode("ascii").strip()
            except Exception:
                raise HTTPException(400, f"Encodage {label} invalide.")
            if not re.fullmatch(pattern, text, re.DOTALL):
                raise HTTPException(400, f"Format PEM {label} invalide.")
            blocks.append(text.strip() + "\n")
        return list(dict.fromkeys(blocks))

    certs = decode_blocks(cert_values, r"-----BEGIN CERTIFICATE-----\s*[A-Za-z0-9+/=\r\n]+?\s*-----END CERTIFICATE-----", "certificat")
    keys = decode_blocks(key_values, r"-----BEGIN (?:RSA |EC )?PRIVATE KEY-----\s*[A-Za-z0-9+/=\r\n]+?\s*-----END (?:RSA |EC )?PRIVATE KEY-----", "clé privée")
    CONFIG.mkdir(parents=True, exist_ok=True)
    temp_dir = Path(tempfile.mkdtemp(prefix="identity-", dir=str(CONFIG)))
    os.chmod(temp_dir, 0o700)
    selected = None
    try:
        cert_paths, key_paths = [], []
        for index, value in enumerate(certs):
            path = temp_dir / f"cert-{index}.pem"
            path.write_text(value, encoding="ascii")
            cert_paths.append(path)
        for index, value in enumerate(keys):
            path = temp_dir / f"key-{index}.pem"
            path.write_text(value, encoding="ascii")
            key_paths.append(path)

        for cert_path in cert_paths:
            try:
                decoded = ssl._ssl._test_decode_cert(str(cert_path))
                common_names = [
                    item[1] for group in decoded.get("subject", [])
                    for item in group if item[0] == "commonName"
                ]
            except Exception:
                continue
            if "AnycubicSlicer" not in common_names:
                continue
            for key_path in key_paths:
                context = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
                context.check_hostname = False
                context.verify_mode = ssl.CERT_NONE
                context.set_ciphers("DEFAULT:@SECLEVEL=0")
                try:
                    context.load_cert_chain(str(cert_path), str(key_path))
                    selected = (cert_path, key_path)
                    break
                except (OSError, ssl.SSLError):
                    continue
            if selected:
                break

        if not selected:
            raise HTTPException(422, "Aucune paire valide correspondant au certificat AnycubicSlicer n'a été trouvée.")

        staged = []
        for source, destination in (
            (selected[0], CONFIG / "anycubic_slicer.pem"),
            (selected[1], CONFIG / "anycubic_slicer_key.pem"),
        ):
            stage = CONFIG / (destination.name + ".new-" + uuid.uuid4().hex)
            stage.write_bytes(source.read_bytes())
            os.chmod(stage, 0o600)
            staged.append((stage, destination))
        for stage, destination in staged:
            os.replace(stage, destination)
        return {
            "ok": True,
            "certificate": "AnycubicSlicer reconnu",
            "private_key": "paire vérifiée et installée",
            "message": "Identité TLS installée localement. Aucune commande n'a été envoyée à l'imprimante."
        }
    finally:
        shutil.rmtree(temp_dir, ignore_errors=True)


@app.get("/api/profiles")
def profiles(authorization: Optional[str] = Header(None)):
    authorize(authorization)
    status = profile_status()
    if not status["machine"]:
        raise HTTPException(503, "Profil machine Kobra X absent de l'image.")
    return {
        "machine": MACHINE,
        "processes": [name for name, file in PROCESS_PRESETS.items() if (PROCESS_DIR / file).is_file()],
        "filaments": [name for name, file in FILAMENT_PRESETS.items() if (FILAMENT_DIR / file).is_file()],
        "status": status,
    }


@app.post("/api/models")
async def upload_model(file: UploadFile = File(...), authorization: Optional[str] = Header(None)):
    authorize(authorization)
    filename = Path(file.filename or "model.stl").name
    suffix = Path(filename).suffix.lower()
    if suffix not in (".stl", ".3mf"):
        raise HTTPException(415, "Formats acceptés : STL et 3MF.")
    job_id = uuid.uuid4().hex[:16]
    folder = JOBS / job_id
    folder.mkdir(parents=True, exist_ok=False)
    target = folder / ("model" + suffix)
    size = 0
    try:
        with target.open("wb") as output:
            while chunk := await file.read(1024 * 1024):
                size += len(chunk)
                if size > MAX_UPLOAD_MB * 1024 * 1024:
                    raise HTTPException(413, f"Fichier supérieur à {MAX_UPLOAD_MB} Mo.")
                output.write(chunk)
        (folder / "job.json").write_text(json.dumps({
            "id": job_id, "filename": filename, "size": size, "status": "uploaded"
        }))
    except Exception:
        shutil.rmtree(folder, ignore_errors=True)
        raise
    return {"job_id": job_id, "filename": filename, "size": size, "status": "uploaded"}


@app.post("/api/jobs/{job_id}/slice")
def slice_model(job_id: str, options: dict, authorization: Optional[str] = Header(None)):
    authorize(authorization)
    folder = job_folder(job_id)
    status = profile_status()
    if not status["engine"] or not status["machine"]:
        raise HTTPException(503, f"Moteur/profil machine indisponible : {status}")
    process_name = options.get("process", "0.20mm Standard")
    filament_name = options.get("filament", "Anycubic PLA")
    infill = int(options.get("infill", 15))
    plate = int(options.get("plate", 0))
    if process_name not in PROCESS_PRESETS or not (PROCESS_DIR / PROCESS_PRESETS[process_name]).is_file():
        raise HTTPException(400, "Profil de qualité indisponible.")
    if filament_name not in FILAMENT_PRESETS or not (FILAMENT_DIR / FILAMENT_PRESETS[filament_name]).is_file():
        raise HTTPException(400, "Profil filament indisponible.")
    if not 0 <= infill <= 100 or plate != 0:
        raise HTTPException(400, "Paramètres de tranchage invalides.")

    models = [p for p in folder.iterdir() if p.suffix.lower() in (".stl", ".3mf")]
    if len(models) != 1:
        raise HTTPException(400, "Le fichier modèle est absent ou ambigu.")

    output_dir = folder / "output"
    output_dir.mkdir(exist_ok=True)
    machine_file = MACHINE_DIR / (MACHINE + ".json")
    process_file = PROCESS_DIR / PROCESS_PRESETS[process_name]
    filament_file = FILAMENT_DIR / FILAMENT_PRESETS[filament_name]
    data_dir = CONFIG / "orca-user"

    command = [
        "xvfb-run", "-a", str(ORCA), str(models[0]),
        "--slice", str(plate),
        "--outputdir", str(output_dir),
        "--datadir", str(data_dir),
        "--load-settings", ";".join((str(process_file), str(machine_file))),
        "--load-filaments", str(filament_file),
        "--load-defaultfila",
        "--allow-newer-file",
        "--arrange", "1",
        "--ensure-on-bed",
        f"--sparse-infill-density={infill}%",
        "--export-statistics",
    ]
    try:
        with SLICE_LOCK:
            result = subprocess.run(command, capture_output=True, text=True, timeout=1800)
    except subprocess.TimeoutExpired:
        raise HTTPException(504, "Tranchage interrompu après 30 minutes.")
    except OSError as exc:
        raise HTTPException(503, f"Impossible de démarrer OrcaSlicer : {exc}")

    log = (result.stdout + "\n" + result.stderr)[-16000:]
    (folder / "slice.log").write_text(log)
    if result.returncode != 0:
        (folder / "job.json").write_text(json.dumps({"id": job_id, "status": "error", "log": log}))
        raise HTTPException(500, "OrcaSlicer a échoué : " + log[-2500:])

    gcode = next(iter(output_dir.glob("*.gcode")), None)
    if gcode is None:
        raise HTTPException(500, "OrcaSlicer n'a généré aucun G-code. Consultez le journal.")
    stats = {}
    stats_file = next(iter(output_dir.glob("*statistics*.json")), None)
    if stats_file:
        try:
            stats = json.loads(stats_file.read_text())
        except (ValueError, OSError):
            pass
    meta = {
        "id": job_id, "status": "sliced", "filename": gcode.name,
        "gcode": gcode.name, "size": gcode.stat().st_size,
        "process": process_name, "filament": filament_name,
        "infill": infill, "statistics": stats,
    }
    (folder / "job.json").write_text(json.dumps(meta))
    return meta


@app.get("/api/jobs/{job_id}")
def get_job(job_id: str, authorization: Optional[str] = Header(None)):
    authorize(authorization)
    return json.loads((job_folder(job_id) / "job.json").read_text())


@app.get("/api/jobs/{job_id}/gcode")
def download_gcode(job_id: str, authorization: Optional[str] = Header(None)):
    authorize(authorization)
    folder = job_folder(job_id)
    meta = json.loads((folder / "job.json").read_text())
    if meta.get("status") != "sliced":
        raise HTTPException(409, "Cette tâche n'est pas tranchée.")
    path = folder / "output" / meta["gcode"]
    if not path.is_file():
        raise HTTPException(404, "G-code introuvable.")
    return FileResponse(path, filename=path.name, media_type="application/octet-stream")
