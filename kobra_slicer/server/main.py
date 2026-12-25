import base64
from contextlib import contextmanager
import json
import os
import hmac
import math
import re
import shutil
import socket
import ssl
import stat
import subprocess
import tempfile
import threading
import time
import uuid
import urllib.error
import urllib.request
from urllib.parse import urlsplit, urlunsplit
from pathlib import Path
from typing import Optional

from fastapi import FastAPI, UploadFile, File, Header, HTTPException, Request
from fastapi.responses import FileResponse
from starlette.concurrency import run_in_threadpool
from printer_lan import PrinterLanError, monitor

ROOT = Path(os.environ.get("KOBRA_DATA_DIR", "/share/kobra_slicer"))
JOBS = ROOT / "jobs"
CONFIG = ROOT / "config"
ORCA = Path(os.environ.get("ORCA_BIN", "/usr/local/bin/orca-slicer"))
PROFILE_ROOT = Path(os.environ.get("ORCA_PROFILES", "/opt/orca-profiles/Anycubic"))
MACHINE_DIR = PROFILE_ROOT / "machine"
PROCESS_DIR = PROFILE_ROOT / "process"
FILAMENT_DIR = PROFILE_ROOT / "filament"
HA_API_URL = os.environ.get("KOBRA_HA_API_URL", "http://homeassistant:8123/api/").strip()
PRINTER_HOST = os.environ.get("KOBRA_PRINTER_HOST", "").strip()
def configured_upload_limit():
    """Accept only a sane upload limit; a bad add-on option must not crash the API."""
    try:
        value = int(os.environ.get("MAX_UPLOAD_MB", "200"))
    except (TypeError, ValueError, OverflowError):
        value = 200
    return min(max(value, 1), 2000)


MAX_UPLOAD_MB = configured_upload_limit()
ADDON_VERSION = os.environ.get("KOBRA_ADDON_VERSION", "unknown").strip() or "unknown"
MAX_CERT_REQUEST_BYTES = 1024 * 1024
SLICE_LOCK = threading.Lock()
ACTIVE_JOBS_LOCK = threading.Lock()
ACTIVE_JOBS = set()
JOB_RETENTION_SECONDS = 14 * 24 * 60 * 60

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
    "Anycubic PLA Glow": "Anycubic PLA Glow @Anycubic Kobra X 0.4 nozzle.json",
    "Anycubic PETG": "Anycubic PETG @Anycubic Kobra X 0.4 nozzle.json",
    "Anycubic PVA": "Anycubic PVA @Anycubic Kobra X 0.4 nozzle.json",
    "Anycubic TPU 95A": "Anycubic TPU 95A @Anycubic Kobra X 0.4 nozzle.json",
    "Anycubic TPU for ACE": "Anycubic TPU for ACE @Anycubic Kobra X 0.4 nozzle.json",
    "Generic PETG": "Generic PETG @Anycubic Kobra X 0.4 nozzle.json",
    "Anycubic ABS": "Anycubic ABS @Anycubic Kobra X 0.4 nozzle.json",
    "Anycubic ASA": "Anycubic ASA @Anycubic Kobra X 0.4 nozzle.json",
}

for directory in (JOBS, CONFIG):
    directory.mkdir(parents=True, exist_ok=True)

app = FastAPI(title="Kobra X Slicer API", version="0.2.0")


class NoRedirect(urllib.request.HTTPRedirectHandler):
    """Never forward authenticated requests to a redirected destination."""
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


HA_HTTP = urllib.request.build_opener(NoRedirect())


def normalized_ha_url(value: str) -> str:
    """Accept an explicit trusted HA base URL or its API root, without credentials."""
    if not isinstance(value, str) or not value.strip() or any(
        not 33 <= ord(ch) <= 126 for ch in value.strip()
    ):
        raise ValueError("invalid_configured_url")
    try:
        parts = urlsplit(value.strip())
        port = parts.port
    except ValueError:
        raise ValueError("invalid_configured_url") from None
    if (parts.scheme not in ("http", "https") or not parts.hostname
            or parts.username is not None or parts.password is not None
            or parts.query or parts.fragment or "?" in value or "#" in value
            or "\\" in value
            or port == 0 or parts.netloc.endswith(":")
            or parts.path not in ("", "/", "/api", "/api/")
            or (":" not in parts.hostname and not re.fullmatch(r"[A-Za-z0-9._-]+", parts.hostname))):
        raise ValueError("invalid_configured_url")
    return urlunsplit((parts.scheme, parts.netloc, "/api/", "", ""))


def authorize(value: Optional[str]):
    """Validate the user's Home Assistant bearer token against the HA Core API.
    The token is never persisted or logged by the slicer.
    """
    if not isinstance(value, str) or not value.startswith("Bearer "):
        raise HTTPException(401, "Authentification Home Assistant requise.")
    ha_token = value[7:].strip()
    if len(ha_token) < 32 or len(ha_token) > 4096 or any(not 33 <= ord(ch) <= 126 for ch in ha_token):
        raise HTTPException(401, "Jeton Home Assistant invalide.")
    try:
        endpoint = normalized_ha_url(HA_API_URL)
    except ValueError:
        raise HTTPException(503, "Adresse Home Assistant invalide dans la configuration du slicer.")
    request = urllib.request.Request(
        endpoint,
        headers={"Authorization": "Bearer " + ha_token, "Accept": "application/json"},
        method="GET",
    )
    try:
        with HA_HTTP.open(request, timeout=4) as response:
            if response.status != 200:
                raise HTTPException(401, "Jeton Home Assistant refusé.")
    except urllib.error.HTTPError as exc:
        if exc.code in (401, 403):
            raise HTTPException(401, "Jeton Home Assistant refusé.")
        raise HTTPException(503, "Vérification Home Assistant temporairement indisponible.")
    except (urllib.error.URLError, TimeoutError, OSError):
        raise HTTPException(503, "Impossible de joindre Home Assistant pour vérifier la connexion.")


def job_folder(job_id: str) -> Path:
    if not re.fullmatch(r"[a-f0-9]{16}", job_id):
        raise HTTPException(400, "Identifiant de tâche invalide.")
    path = JOBS / job_id
    if not path.is_dir() or path.is_symlink():
        raise HTTPException(404, "Tâche introuvable.")
    # Keep recently viewed, sliced or downloaded jobs inside the retention window.
    try:
        os.utime(path, None)
    except OSError:
        pass
    return path


def release_slice_job(job_id: str):
    with ACTIVE_JOBS_LOCK:
        ACTIVE_JOBS.discard(job_id)


@contextmanager
def slice_guard(job_id: str):
    """Reserve a job through metadata finalization, including every error path."""
    with ACTIVE_JOBS_LOCK:
        if job_id in ACTIVE_JOBS:
            raise HTTPException(409, "Cette tâche est déjà en cours de tranchage.")
        ACTIVE_JOBS.add(job_id)
    try:
        yield
    finally:
        release_slice_job(job_id)


def write_job_metadata(folder: Path, metadata: dict):
    """Readers see either the old or the complete new JSON, never a partial file."""
    destination = folder / "job.json"
    previous_mode = None
    try:
        previous_stat = destination.lstat()
        if stat.S_ISREG(previous_stat.st_mode):
            previous_mode = stat.S_IMODE(previous_stat.st_mode)
    except FileNotFoundError:
        pass
    temporary = folder / (".job-" + uuid.uuid4().hex + ".tmp")
    # Match the historical write_text permissions for new metadata (subject to umask).
    # If metadata already exists, preserve its mode rather than unexpectedly widening it.
    fd = os.open(temporary, os.O_WRONLY | os.O_CREAT | os.O_EXCL,
                 previous_mode if previous_mode is not None else 0o666)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as output:
            if previous_mode is not None:
                os.fchmod(output.fileno(), previous_mode)
            json.dump(metadata, output)
        os.replace(temporary, destination)
    finally:
        temporary.unlink(missing_ok=True)


def prepare_slice_output(folder: Path) -> Path:
    """Remove prior output before a retry so an old G-code can never masquerade as a new slice."""
    output_dir = folder / "output"
    if output_dir.is_symlink() or output_dir.is_file():
        output_dir.unlink()
    elif output_dir.exists():
        shutil.rmtree(output_dir)
    output_dir.mkdir()
    return output_dir


def profile_status():
    return {
        "machine": (MACHINE_DIR / (MACHINE + ".json")).is_file(),
        "process_count": sum((PROCESS_DIR / f).is_file() for f in PROCESS_PRESETS.values()),
        "filament_count": sum((FILAMENT_DIR / f).is_file() for f in FILAMENT_PRESETS.values()),
        "engine": ORCA.is_file(),
    }


def prune_old_jobs():
    """Bound persistent job storage without blocking the async upload endpoint."""
    # Slicing holds this lock for up to 30 minutes. Never block FastAPI's event
    # loop while waiting for it: skip this cleanup pass and retry on next upload.
    if not SLICE_LOCK.acquire(blocking=False):
        return
    try:
        now = time.time()
        folders = []
        for folder in JOBS.iterdir():
            if folder.is_symlink() or not folder.is_dir():
                continue
            try:
                folders.append((folder.stat().st_mtime, folder))
            except OSError:
                continue
        folders.sort(key=lambda item: item[0], reverse=True)
        for modified, folder in folders:
            if now - modified > JOB_RETENTION_SECONDS:
                with ACTIVE_JOBS_LOCK:
                    if folder.name not in ACTIVE_JOBS:
                        shutil.rmtree(folder, ignore_errors=True)
    finally:
        SLICE_LOCK.release()


@app.get("/health")
def health():
    status = profile_status()
    return {
        "ok": status["engine"] and status["machine"] and status["process_count"] > 0 and status["filament_count"] > 0,
        "engine": "OrcaSlicer",
        "addon_version": ADDON_VERSION,
        "update_status": "supervisor_managed",
        "updated_at": None,
        "machine_profile": MACHINE,
        "profile_status": status,
        "capabilities": {"arrangement_option": True, "selective_plate": True},
    }


@app.get("/debug/ha-connectivity")
def ha_connectivity():
    """Non-secret network diagnostic; never sends or returns an HA bearer token."""
    try:
        endpoint = normalized_ha_url(HA_API_URL)
        parsed = urlsplit(endpoint)
        hostname = parsed.hostname
        port = parsed.port or (443 if parsed.scheme == "https" else 80)
    except ValueError:
        return {"error": "invalid_configured_url", "api_reachable": False}
    result = {
        "target_host": hostname,
        "target_port": port,
        "dns_ok": False,
        "resolved_addresses": [],
        "tcp_ok": False,
        "api_http_status": None,
        "api_reachable": False,
        "haos_port_80_tcp_ok": False,
        "haos_port_80_http_status": None,
        "haos_port_80_api_reachable": False,
    }
    # Test the official Supervisor proxy separately. This privileged internal
    # credential is diagnostic only and is never used to authorize user tokens.
    supervisor_token = os.environ.get("SUPERVISOR_TOKEN", "").strip()
    result["supervisor_token_available"] = bool(supervisor_token)
    result["supervisor_core_api_http_status"] = None
    result["supervisor_core_api_reachable"] = False
    if supervisor_token:
        supervisor_request = urllib.request.Request(
            "http://supervisor/core/api/",
            headers={
                "Authorization": "Bearer " + supervisor_token,
                "Accept": "application/json",
            },
            method="GET",
        )
        try:
            with HA_HTTP.open(supervisor_request, timeout=4) as response:
                supervisor_status = response.status
        except urllib.error.HTTPError as exc:
            supervisor_status = exc.code
        except (urllib.error.URLError, TimeoutError, OSError):
            supervisor_status = None
        result["supervisor_core_api_http_status"] = supervisor_status
        result["supervisor_core_api_reachable"] = supervisor_status == 200

    if not hostname or parsed.scheme not in ("http", "https"):
        result["error"] = "invalid_configured_url"
        return result

    try:
        addresses = sorted({
            item[4][0] for item in socket.getaddrinfo(
                hostname, port, type=socket.SOCK_STREAM
            )
        })
        result["dns_ok"] = bool(addresses)
        result["resolved_addresses"] = addresses[:8]
    except (OSError, socket.gaierror):
        result["error"] = "dns_resolution_failed"
        return result

    try:
        with socket.create_connection((hostname, port), timeout=3):
            result["tcp_ok"] = True
    except OSError:
        result["error"] = "tcp_connection_failed"
        return result

    try:
        request = urllib.request.Request(endpoint, headers={"Accept": "application/json"}, method="GET")
        with HA_HTTP.open(request, timeout=4) as response:
            status = response.status
    except urllib.error.HTTPError as exc:
        status = exc.code
    except (urllib.error.URLError, TimeoutError, OSError):
        result["error"] = "api_request_failed"
        return result

    result["api_http_status"] = status
    # Home Assistant OS may expose Core's HTTP API on port 80.
    try:
        with socket.create_connection((hostname, 80), timeout=3):
            result["haos_port_80_tcp_ok"] = True
        port_80_host = f"[{hostname}]" if ":" in hostname else hostname
        port_80_url = f"{parsed.scheme}://{port_80_host}:80/api/"
        request_80 = urllib.request.Request(port_80_url, headers={"Accept": "application/json"}, method="GET")
        try:
            with HA_HTTP.open(request_80, timeout=4) as response:
                status_80 = response.status
        except urllib.error.HTTPError as exc:
            status_80 = exc.code
        result["haos_port_80_http_status"] = status_80
        result["haos_port_80_api_reachable"] = status_80 in (200, 401, 403)
    except (urllib.error.URLError, TimeoutError, OSError):
        pass
    # Home Assistant normally answers 401 to an unauthenticated /api/ request.
    result["api_reachable"] = status in (200, 401, 403)
    return result



def identify_printer():
    """Fail closed: the printer's HTTP /info endpoint discloses a rotating LAN token."""
    raise HTTPException(
        503,
        "Identification LAN désactivée : /info transmet un jeton LAN tournant en HTTP non chiffré. "
        "Aucune requête n'a été envoyée à l'imprimante.",
    )


@app.get("/api/printer/status")
def printer_status(authorization: Optional[str] = Header(None)):
    authorize(authorization)
    # Fail closed at the HTTP boundary. The Anycubic credential bootstrap
    # currently uses plaintext HTTP (/info -> /ctrl); MQTT TLS pinning does
    # not protect that initial exchange. Never contact the printer here.
    raise HTTPException(
        503,
        "Statut LAN désactivé : le bootstrap des identifiants Anycubic utilise HTTP non chiffré. "
        "Aucune requête n'a été envoyée à l'imprimante.",
    )


@app.get("/api/printer/identify")
def printer_identify(authorization: Optional[str] = Header(None)):
    authorize(authorization)
    return identify_printer()



@app.post("/api/printer/certificate")
async def install_printer_certificate(request: Request, authorization: Optional[str] = Header(None)):
    """Install the locally extracted Anycubic client identity after validating its certificate/key pair."""
    await run_in_threadpool(authorize, authorization)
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
    await run_in_threadpool(authorize, authorization)
    filename = Path(file.filename or "model.stl").name
    suffix = Path(filename).suffix.lower()
    if suffix not in (".stl", ".3mf"):
        raise HTTPException(415, "Formats acceptés : STL et 3MF.")
    await run_in_threadpool(prune_old_jobs)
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
        if size == 0:
            raise HTTPException(422, "Le fichier STL ou 3MF est vide.")
        write_job_metadata(folder, {
            "id": job_id, "filename": filename, "size": size, "status": "uploaded"
        })
    except BaseException:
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
    for key in ("process", "filament", "infill_pattern", "support_type", "support_style"):
        if key in options and not isinstance(options[key], str):
            raise HTTPException(400, f"Le paramètre « {key} » doit être une chaîne de caractères.")
    process_name = options.get("process", "0.20mm Standard")
    filament_name = options.get("filament", "Anycubic PLA")
    layer_height = options.get("layer_height")
    infill_pattern = options.get("infill_pattern", "gyroid")
    speed_percent = options.get("speed_percent", 100)
    nozzle_temperature = options.get("nozzle_temperature")
    bed_temperature = options.get("bed_temperature")
    supports = options.get("supports", False)
    arrange = options.get("arrange", True)
    if not isinstance(arrange, bool):
        raise HTTPException(400, "L’option de disposition doit être booléenne.")
    support_type = options.get("support_type", "normal(auto)")
    support_style = options.get("support_style", "default")
    support_on_bed = options.get("support_on_build_plate_only", False)
    try:
        integer_options = ("infill", "plate", "wall_loops", "top_shell_layers",
                           "bottom_shell_layers", "support_threshold_angle")
        if any(key in options and (isinstance(options[key], bool) or not isinstance(options[key], int))
               for key in integer_options):
            raise ValueError("integer option has an invalid type")
        spacing_value = options.get("support_base_pattern_spacing", 2.5)
        if isinstance(spacing_value, bool):
            raise ValueError("boolean support spacing is invalid")
        infill = int(options.get("infill", 15))
        plate = int(options.get("plate", 0))
        wall_loops = int(options.get("wall_loops", 2))
        top_layers = int(options.get("top_shell_layers", 5))
        bottom_layers = int(options.get("bottom_shell_layers", 4))
        support_angle = int(options.get("support_threshold_angle", 30))
        support_spacing = float(spacing_value)
    except (TypeError, ValueError, OverflowError):
        raise HTTPException(400, "Un ou plusieurs paramètres numériques sont invalides.")
    if not isinstance(supports, bool) or not isinstance(support_on_bed, bool):
        raise HTTPException(400, "Les options de supports doivent être booléennes.")
    if support_type not in {"normal(auto)", "tree(auto)"}:
        raise HTTPException(400, "Type de support invalide.")
    if support_style not in {"default", "grid", "snug", "organic", "tree_slim", "tree_strong", "tree_hybrid"}:
        raise HTTPException(400, "Style de support invalide.")
    if not 0 <= support_angle <= 90 or not math.isfinite(support_spacing) or not 0.5 <= support_spacing <= 10:
        raise HTTPException(400, "Angle ou espacement des supports invalide.")
    if process_name not in PROCESS_PRESETS or not (PROCESS_DIR / PROCESS_PRESETS[process_name]).is_file():
        raise HTTPException(400, "Profil de qualité indisponible.")
    if filament_name not in FILAMENT_PRESETS or not (FILAMENT_DIR / FILAMENT_PRESETS[filament_name]).is_file():
        raise HTTPException(400, "Profil filament indisponible.")
    if not 0 <= infill <= 100 or not 0 <= plate <= 99:
        raise HTTPException(400, "Paramètres de tranchage invalides.")
    if layer_height is not None and (isinstance(layer_height, bool) or not isinstance(layer_height, (int, float)) or not 0.05 <= float(layer_height) <= 0.4):
        raise HTTPException(400, "Hauteur de couche invalide.")
    if infill_pattern not in {"rectilinear", "grid", "triangles", "stars", "cubic", "gyroid", "honeycomb", "3dhoneycomb", "adaptivecubic", "lightning"}:
        raise HTTPException(400, "Motif de remplissage invalide.")
    if not 1 <= wall_loops <= 10 or not 0 <= top_layers <= 20 or not 0 <= bottom_layers <= 20:
        raise HTTPException(400, "Nombre de parois ou de couches supérieur/inférieur invalide.")
    if isinstance(speed_percent, bool) or not isinstance(speed_percent, int) or not 50 <= speed_percent <= 200:
        raise HTTPException(400, "Facteur de vitesse invalide (50 à 200 %).")
    if nozzle_temperature is not None and (isinstance(nozzle_temperature, bool) or not isinstance(nozzle_temperature, int) or not 180 <= nozzle_temperature <= 280):
        raise HTTPException(400, "Température de buse invalide (180 à 280 °C).")
    if bed_temperature is not None and (isinstance(bed_temperature, bool) or not isinstance(bed_temperature, int) or not 0 <= bed_temperature <= 120):
        raise HTTPException(400, "Température de plateau invalide (0 à 120 °C).")

    models = [p for p in folder.iterdir() if p.suffix.lower() in (".stl", ".3mf")]
    if len(models) != 1 or models[0].is_symlink() or not models[0].is_file():
        raise HTTPException(400, "Le fichier modèle est absent ou ambigu.")
    if models[0].stat().st_size == 0:
        raise HTTPException(422, "Le fichier modèle est vide.")

    with slice_guard(job_id):
        output_dir = folder / "output"
        write_job_metadata(folder, {
            "id": job_id, "status": "slicing", "process": process_name, "filament": filament_name
        })
        machine_file = MACHINE_DIR / (MACHINE + ".json")
        process_file = PROCESS_DIR / PROCESS_PRESETS[process_name]
        filament_file = FILAMENT_DIR / FILAMENT_PRESETS[filament_name]
        data_dir = CONFIG / "orca-user"

        # Keep both bundle presets consistent and restore their original bytes after every run.
        process_settings = {}
        filament_settings = {}
        original_process_settings = None
        original_filament_settings = None

        command = [
            "xvfb-run", "-a", str(ORCA), str(models[0]),
            "--slice", str(plate),
            "--outputdir", str(output_dir),
            "--datadir", str(data_dir),
            "--load-settings", ";".join((str(process_file), str(machine_file))),
            "--load-filaments", str(filament_file),
            "--load-defaultfila",
            "--allow-newer-file",
            "--arrange", "1" if arrange else "0",
            *(["--ensure-on-bed"] if arrange else []),
            f"--sparse-infill-density={infill}%",
            f"--enable-support={1 if supports else 0}",
            f"--support-type={support_type}",
            f"--support-style={support_style}",
            f"--support-threshold-angle={support_angle}",
            f"--support-on-build-plate-only={1 if support_on_bed else 0}",
            f"--support-base-pattern-spacing={support_spacing:g}",
            "--export-statistics",
        ]
        try:
            with SLICE_LOCK:
                try:
                    output_dir = prepare_slice_output(folder)
                    original_process_settings = process_file.read_bytes()
                    original_filament_settings = filament_file.read_bytes()
                    process_settings = json.loads(original_process_settings)
                    filament_settings = json.loads(original_filament_settings)
                    process_settings.update({
                        "sparse_infill_pattern": infill_pattern,
                        "wall_loops": str(wall_loops),
                        "top_shell_layers": str(top_layers),
                        "bottom_shell_layers": str(bottom_layers),
                    })
                    if layer_height is not None:
                        process_settings["layer_height"] = str(float(layer_height))
                    speed_keys = (
                        "outer_wall_speed", "inner_wall_speed", "sparse_infill_speed",
                        "internal_solid_infill_speed", "top_surface_speed", "travel_speed",
                        "initial_layer_speed", "bridge_speed", "overhang_speed",
                    )
                    for key in speed_keys:
                        if key not in process_settings:
                            continue
                        try:
                            original_speed = float(process_settings[key])
                        except (TypeError, ValueError):
                            continue
                        scaled_speed = round(original_speed * speed_percent / 100.0, 2)
                        process_settings[key] = str(scaled_speed) if isinstance(process_settings[key], str) else scaled_speed
                    if nozzle_temperature is not None:
                        for key in ("nozzle_temperature", "nozzle_temperature_initial_layer"):
                            if key in filament_settings:
                                filament_settings[key] = [str(nozzle_temperature)]
                    if bed_temperature is not None:
                        bed_keys = (
                            "hot_plate_temp", "hot_plate_temp_initial_layer",
                            "textured_plate_temp", "textured_plate_temp_initial_layer",
                            "cool_plate_temp", "cool_plate_temp_initial_layer",
                            "eng_plate_temp", "eng_plate_temp_initial_layer",
                            "supertack_plate_temp", "supertack_plate_temp_initial_layer",
                        )
                        for key in bed_keys:
                            if key in filament_settings:
                                filament_settings[key] = [str(bed_temperature)]
                    process_file.write_text(json.dumps(process_settings))
                    filament_file.write_text(json.dumps(filament_settings))
                    result = subprocess.run(command, capture_output=True, text=True, timeout=1800)
                finally:
                    try:
                        if original_process_settings is not None:
                            process_file.write_bytes(original_process_settings)
                    finally:
                        if original_filament_settings is not None:
                            filament_file.write_bytes(original_filament_settings)
        except subprocess.TimeoutExpired:
            write_job_metadata(folder, {"id": job_id, "status": "error", "error": "timeout"})
            raise HTTPException(504, "Tranchage interrompu après 30 minutes.")
        except (OSError, ValueError) as exc:
            write_job_metadata(folder, {"id": job_id, "status": "error", "error": str(exc)[:500]})
            raise HTTPException(503, f"Impossible de préparer ou démarrer OrcaSlicer : {exc}")
        log = (result.stdout + "\n" + result.stderr)[-16000:]
        (folder / "slice.log").write_text(log)

        if result.returncode != 0:
            write_job_metadata(folder, {"id": job_id, "status": "error", "log": log})
            raise HTTPException(500, "OrcaSlicer a échoué : " + log[-2500:])

        gcode_files = sorted(
            output_dir.glob("*.gcode"),
            key=lambda path: (
                int(re.search(r"plate[_-]?(\d+)", path.stem, re.IGNORECASE).group(1))
                if re.search(r"plate[_-]?(\d+)", path.stem, re.IGNORECASE) else 0,
                path.name.lower(),
            ),
        )
        if not gcode_files:
            write_job_metadata(folder, {"id": job_id, "status": "error", "error": "no_gcode"})
            raise HTTPException(500, "OrcaSlicer n'a généré aucun G-code. Consultez le journal.")
        gcodes = []
        seen_plates = set()
        for index, gcode_file in enumerate(gcode_files, start=1):
            match = re.search(r"plate[_-]?(\d+)", gcode_file.stem, re.IGNORECASE)
            plate_number = int(match.group(1)) if match else (plate if plate and len(gcode_files) == 1 else index)
            if (gcode_file.is_symlink() or not gcode_file.is_file()
                    or gcode_file.stat().st_size == 0 or not 1 <= plate_number <= 99
                    or plate_number in seen_plates):
                write_job_metadata(folder, {"id": job_id, "status": "error", "error": "invalid_gcode"})
                raise HTTPException(500, "G-code vide, invalide ou numéro de plateau ambigu.")
            seen_plates.add(plate_number)
            gcodes.append({
                "plate": plate_number,
                "filename": gcode_file.name,
                "size": gcode_file.stat().st_size,
            })
        if plate and seen_plates != {plate}:
            write_job_metadata(folder, {"id": job_id, "status": "error", "error": "unexpected_plate"})
            raise HTTPException(500, "OrcaSlicer n’a pas produit exclusivement le plateau demandé.")
        gcode = gcode_files[0]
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
            "gcodes": gcodes, "plate_count": len(gcodes),
            "requested_plate": plate, "arrange": arrange,
            "process": process_name, "filament": filament_name,
            "infill": infill, "layer_height": layer_height, "infill_pattern": infill_pattern,
            "wall_loops": wall_loops, "top_shell_layers": top_layers, "bottom_shell_layers": bottom_layers,
            "speed_percent": speed_percent,
            "nozzle_temperature": nozzle_temperature,
            "bed_temperature": bed_temperature,
            "applied_filament_settings": {
                key: filament_settings.get(key) for key in (
                    "nozzle_temperature", "nozzle_temperature_initial_layer",
                    "hot_plate_temp", "textured_plate_temp", "cool_plate_temp",
                ) if key in filament_settings
            },
            "applied_process_settings": {
                key: process_settings.get(key) for key in (
                    "sparse_infill_pattern", "outer_wall_speed", "inner_wall_speed",
                    "sparse_infill_speed", "internal_solid_infill_speed",
                    "top_surface_speed", "travel_speed", "initial_layer_speed", "bridge_speed",
                ) if key in process_settings
            },
            "supports": supports, "support_type": support_type,
            "support_style": support_style, "support_threshold_angle": support_angle,
            "support_on_build_plate_only": support_on_bed,
            "support_base_pattern_spacing": support_spacing, "statistics": stats,
        }
        write_job_metadata(folder, meta)
        return meta



def read_job_metadata(folder: Path):
    metadata_file = folder / "job.json"
    if metadata_file.is_symlink() or not metadata_file.is_file():
        raise HTTPException(409, "Les métadonnées de cette tâche sont absentes ou invalides.")
    try:
        meta = json.loads(metadata_file.read_text(encoding="utf-8"))
    except (OSError, UnicodeDecodeError, ValueError):
        raise HTTPException(409, "Les métadonnées de cette tâche sont absentes ou illisibles.")
    if not isinstance(meta, dict):
        raise HTTPException(409, "Les métadonnées de cette tâche sont invalides.")
    return meta


@app.get("/api/jobs/{job_id}")
def get_job(job_id: str, authorization: Optional[str] = Header(None)):
    authorize(authorization)
    return read_job_metadata(job_folder(job_id))


@app.get("/api/jobs/{job_id}/gcode")
def download_gcode(job_id: str, authorization: Optional[str] = Header(None), plate: Optional[int] = None):
    authorize(authorization)
    folder = job_folder(job_id)
    meta = read_job_metadata(folder)
    if meta.get("status") != "sliced":
        raise HTTPException(409, "Cette tâche n'est pas tranchée.")
    filename = meta.get("gcode")
    if plate is not None:
        if plate < 1 or plate > 99:
            raise HTTPException(400, "Numéro de plateau invalide.")
        entries = meta.get("gcodes", [])
        if not isinstance(entries, list):
            raise HTTPException(409, "Les métadonnées des plateaux sont invalides.")
        selected = next((entry for entry in entries if isinstance(entry, dict) and entry.get("plate") == plate), None)
        if selected is None:
            raise HTTPException(404, "Aucun G-code n'est disponible pour ce plateau.")
        filename = selected.get("filename")
    if not isinstance(filename, str) or Path(filename).name != filename or not filename.lower().endswith(".gcode"):
        raise HTTPException(409, "Le nom du G-code enregistré est invalide.")
    output_dir = folder / "output"
    path = output_dir / filename
    try:
        if output_dir.is_symlink() or not output_dir.is_dir() or path.is_symlink() or not path.is_file() or path.resolve().parent != output_dir.resolve():
            raise HTTPException(404, "G-code introuvable.")
    except OSError:
        raise HTTPException(404, "G-code introuvable.")
    if path.stat().st_size == 0:
        raise HTTPException(409, "Le G-code enregistré est vide.")
    return FileResponse(path, filename=filename, media_type="application/octet-stream")
