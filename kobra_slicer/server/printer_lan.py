"""Read-only Anycubic Kobra X LAN session.

This module performs the documented /info -> /ctrl credential exchange and opens
an MQTT 3.1.1 mutual-TLS session. It deliberately exposes no printer command API.
The Anycubic client certificate/key must be supplied locally by the owner; they
are never bundled or returned by this service.
"""
import base64
import hashlib
import http.client
import ipaddress
import json
import os
import secrets
import socket
import ssl
import threading
import time
import urllib.parse
import uuid
from pathlib import Path

from Crypto.Cipher import AES
from Crypto.Util.Padding import unpad
import paho.mqtt.client as mqtt


PRINTER_HOST = os.environ.get("KOBRA_PRINTER_HOST", "192.168.1.33").strip()
CERT_PATH = Path(os.environ.get("KOBRA_CLIENT_CERT", "/share/kobra_slicer/config/anycubic_slicer.pem"))
KEY_PATH = Path(os.environ.get("KOBRA_CLIENT_KEY", "/share/kobra_slicer/config/anycubic_slicer_key.pem"))
MODEL_ID = "20030"
MQTT_BASE = "anycubic/anycubicCloud/v1"
MAX_HTTP_BODY = 65536
TLS_FINGERPRINT = os.environ.get("KOBRA_PRINTER_TLS_FINGERPRINT", "").strip().lower().replace(":", "")


def verify_peer_fingerprint(certificate_der, expected=TLS_FINGERPRINT):
    """Fail closed unless the presented printer certificate matches the pinned SHA-256."""
    normalized = str(expected or "").strip().lower().replace(":", "")
    if len(normalized) != 64 or any(ch not in "0123456789abcdef" for ch in normalized):
        raise PrinterLanError("Empreinte TLS de la Kobra X non configurée : connexion refusée.", 409)
    actual = hashlib.sha256(certificate_der).hexdigest()
    if not secrets.compare_digest(actual, normalized):
        raise PrinterLanError("Le certificat TLS présenté par la Kobra X ne correspond pas à l’empreinte approuvée.", 502)
    return actual


class PrinterLanError(RuntimeError):
    def __init__(self, message, status=503):
        super().__init__(message)
        self.status = status


def _host():
    try:
        addr = ipaddress.ip_address(PRINTER_HOST)
    except ValueError:
        raise PrinterLanError("L'adresse de la Kobra X doit être une IP littérale.", 400)
    if addr.version != 4 or not addr.is_private or addr.is_loopback or addr.is_link_local:
        raise PrinterLanError("La Kobra X doit avoir une adresse IPv4 privée du réseau local.", 400)
    return addr.compressed


def _http_json(host, method, path, timeout=6):
    conn = http.client.HTTPConnection(host, 18910, timeout=timeout)
    try:
        conn.request(method, path, body=b"" if method == "POST" else None,
                     headers={"Connection": "close", "Accept": "application/json",
                              "User-Agent": "KobraXRemote/0.4"})
        response = conn.getresponse()
        body = response.read(MAX_HTTP_BODY + 1)
        if len(body) > MAX_HTTP_BODY:
            raise PrinterLanError("Réponse LAN trop volumineuse.", 502)
        if response.status != 200:
            raise PrinterLanError(f"L'imprimante a répondu HTTP {response.status}.", 502)
        try:
            result = json.loads(body.decode("utf-8"))
        except (UnicodeDecodeError, ValueError):
            raise PrinterLanError("Réponse LAN JSON invalide.", 502)
        if not isinstance(result, dict):
            raise PrinterLanError("Réponse LAN inattendue.", 502)
        return result
    except (OSError, http.client.HTTPException, socket.timeout):
        raise PrinterLanError("Impossible de joindre la Kobra X sur le port LAN 18910.", 503)
    finally:
        conn.close()


def fetch_credentials(host=None):
    """Fetch transient MQTT credentials; never persist or return them through HTTP."""
    host = host or _host()
    info = _http_json(host, "GET", "/info")
    if str(info.get("ctrlType", "")).lower() != "lan":
        raise PrinterLanError("Le mode LAN de l'imprimante n'est pas actif.", 409)
    model_id = str(info.get("modelId", ""))
    if model_id != MODEL_ID:
        raise PrinterLanError(f"Modèle détecté non pris en charge : {model_id or 'inconnu'}.", 409)
    token = info.get("token")
    if not isinstance(token, str) or len(token) < 32:
        raise PrinterLanError("L'imprimante n'a pas fourni de jeton LAN valide.", 502)

    ts = str(int(time.time() * 1000))
    nonce = "".join(secrets.choice("abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789") for _ in range(6))
    inner = hashlib.md5(token[:16].encode("utf-8")).hexdigest()
    sign = hashlib.md5((inner + ts + nonce).encode("utf-8")).hexdigest()
    query = urllib.parse.urlencode({"ts": ts, "nonce": nonce, "sign": sign, "did": "random"})
    ctrl = _http_json(host, "POST", "/ctrl?" + query)
    data = ctrl.get("data")
    if not isinstance(data, dict) or not isinstance(data.get("info"), str) or not isinstance(data.get("token"), str):
        raise PrinterLanError("Réponse d'authentification LAN inattendue.", 502)
    try:
        key = token[16:32].encode("utf-8")
        iv = data["token"].encode("utf-8")
        encrypted = base64.b64decode(data["info"], validate=True)
        if len(key) != AES.block_size or len(iv) != AES.block_size:
            raise ValueError("invalid AES key or IV")
        clear = unpad(AES.new(key, AES.MODE_CBC, iv).decrypt(encrypted), AES.block_size)
        credentials = json.loads(clear.decode("utf-8"))
    except Exception:
        raise PrinterLanError("Impossible de déchiffrer les identifiants MQTT de l'imprimante.", 502)
    if not isinstance(credentials, dict) or credentials.get("error"):
        raise PrinterLanError("L'imprimante a refusé l'authentification LAN.", 502)
    if str(credentials.get("modeId") or model_id) != MODEL_ID:
        raise PrinterLanError("Le modèle retourné par l'authentification n'est pas la Kobra X.", 409)
    username, password, device_id = (credentials.get("username"), credentials.get("password"),
                                    credentials.get("deviceId"))
    if not all(isinstance(v, str) and v for v in (username, password, device_id)):
        raise PrinterLanError("Identifiants MQTT incomplets.", 502)
    return {"host": host, "username": username, "password": password,
            "device_id": device_id, "model_id": MODEL_ID,
            "model": str(credentials.get("modelName") or info.get("modelName") or "Anycubic Kobra X")}


class ReadOnlyMonitor:
    def __init__(self):
        self._lock = threading.RLock()
        self._connected = threading.Event()
        self._client = None
        self._credentials = None
        self._tls_error = None
        self._snapshot = {
            "connected": False, "model": "Anycubic Kobra X", "model_id": MODEL_ID,
            "firmware": None, "state": "unknown", "filename": None, "progress": None,
            "nozzle_temp": None, "nozzle_target": None, "bed_temp": None, "bed_target": None,
            "updated_at": None, "tls_fingerprint": None, "error": None,
        }

    def _on_socket_open(self, client, userdata, sock):
        try:
            certificate = sock.getpeercert(binary_form=True)
            if not certificate:
                raise PrinterLanError("Le serveur MQTT n’a présenté aucun certificat TLS.", 502)
            fingerprint = verify_peer_fingerprint(certificate)
            with self._lock:
                self._snapshot["tls_fingerprint"] = fingerprint
        except PrinterLanError as exc:
            with self._lock:
                self._tls_error = str(exc)
                self._snapshot["error"] = str(exc)
            # Paho calls on_socket_open before it sends MQTT CONNECT. Re-raise:
            # Paho propagates callback exceptions by default, aborting the
            # connection before any MQTT credentials are transmitted.
            raise

    def _on_connect(self, client, userdata, flags, reason_code, properties):
        if getattr(reason_code, "is_failure", False):
            with self._lock:
                self._snapshot["error"] = "Connexion MQTT refusée."
            return
        c = self._credentials
        topic = f"{MQTT_BASE}/printer/public/{c['model_id']}/{c['device_id']}/#"
        client.subscribe(topic, qos=0)
        self._connected.set()
        for type_name in ("info", "status", "print"):
            payload = {"type": type_name, "action": "query", "msgid": str(uuid.uuid4()),
                       "timestamp": int(time.time() * 1000), "data": None}
            target = f"{MQTT_BASE}/slicer/printer/{c['model_id']}/{c['device_id']}/{type_name}"
            client.publish(target, json.dumps(payload), qos=0, retain=False)

    def _on_message(self, client, userdata, message):
        try:
            payload = json.loads(message.payload.decode("utf-8"))
            if not isinstance(payload, dict):
                return
            data = payload.get("data") if isinstance(payload.get("data"), dict) else {}
            temp = data.get("temp") if isinstance(data.get("temp"), dict) else {}
            project = data.get("project") if isinstance(data.get("project"), dict) else data
            allowed = {
                "curr_nozzle_temp": "nozzle_temp", "target_nozzle_temp": "nozzle_target",
                "curr_hotbed_temp": "bed_temp", "target_hotbed_temp": "bed_target",
            }
            with self._lock:
                suffix = message.topic.rsplit("/", 2)[-2:]
                report_type = "/".join(suffix)
                if report_type == "info/report":
                    self._snapshot["firmware"] = data.get("version", self._snapshot["firmware"])
                    self._snapshot["model"] = data.get("modelName", self._snapshot["model"])
                    self._snapshot["state"] = project.get("state", data.get("state", self._snapshot["state"]))
                    self._snapshot["filename"] = project.get("filename", self._snapshot["filename"])
                    self._snapshot["progress"] = project.get("progress", self._snapshot["progress"])
                    for key, value in temp.items():
                        if key in allowed and isinstance(value, (int, float)):
                            self._snapshot[allowed[key]] = value
                elif report_type == "tempature/report":
                    for key, value in data.items():
                        if key in allowed and isinstance(value, (int, float)):
                            self._snapshot[allowed[key]] = value
                elif report_type == "print/report":
                    self._snapshot["state"] = payload.get("state", self._snapshot["state"])
                    self._snapshot["filename"] = project.get("filename", self._snapshot["filename"])
                    self._snapshot["progress"] = project.get("progress", self._snapshot["progress"])
                elif report_type == "status/report":
                    self._snapshot["state"] = payload.get("state", self._snapshot["state"])
                self._snapshot["updated_at"] = int(time.time())
                self._snapshot["connected"] = True
        except (UnicodeDecodeError, ValueError, TypeError):
            return

    def _on_disconnect(self, client, userdata, disconnect_flags, reason_code, properties):
        with self._lock:
            self._snapshot["connected"] = False
            if getattr(reason_code, "is_failure", False) and not self._tls_error:
                self._snapshot["error"] = "Connexion MQTT interrompue."
        self._connected.clear()

    def status(self):
        with self._lock:
            return dict(self._snapshot)

    def connect_readonly(self):
        with self._lock:
            if self._client and self._client.is_connected():
                return self.status()
        host = _host()
        if not CERT_PATH.is_file() or not KEY_PATH.is_file():
            raise PrinterLanError(
                "Certificat client Anycubic absent. Place les fichiers anycubic_slicer.pem et "
                "anycubic_slicer_key.pem dans /share/kobra_slicer/config/ (clé privée jamais à partager).", 409)
        if len(TLS_FINGERPRINT) != 64 or any(ch not in "0123456789abcdef" for ch in TLS_FINGERPRINT):
            raise PrinterLanError("Empreinte TLS de la Kobra X non configurée : connexion refusée.", 409)
        # The printer's credential bootstrap currently uses plain HTTP on port
        # 18910 (/info -> /ctrl). Pinning the separate MQTT TLS endpoint does
        # not authenticate or encrypt that HTTP exchange. Do not fetch the
        # rotating LAN token or MQTT credentials until a secure bootstrap
        # transport has been verified for this firmware.
        raise PrinterLanError(
            "Lecture MQTT désactivée : l'authentification LAN Anycubic utilise actuellement "
            "un échange HTTP non chiffré. Aucun identifiant n'a été demandé à l'imprimante.",
            503,
        )
        creds = fetch_credentials(host)
        context = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
        context.check_hostname = False
        context.verify_mode = ssl.CERT_NONE
        context.minimum_version = ssl.TLSVersion.TLSv1_2
        context.set_ciphers("DEFAULT:@SECLEVEL=0")
        try:
            context.load_cert_chain(str(CERT_PATH), str(KEY_PATH))
        except (OSError, ssl.SSLError):
            raise PrinterLanError("Le certificat client Anycubic est invalide ou ne correspond pas à sa clé.", 409)
        client = mqtt.Client(mqtt.CallbackAPIVersion.VERSION2, client_id="kobraxremote_" + secrets.token_hex(4),
                             protocol=mqtt.MQTTv311)
        client.username_pw_set(creds["username"], creds["password"])
        client.tls_set_context(context)
        client.on_socket_open = self._on_socket_open
        client.on_connect = self._on_connect
        client.on_message = self._on_message
        client.on_disconnect = self._on_disconnect
        self._credentials = creds
        self._connected.clear()
        self._tls_error = None
        try:
            client.connect(host, 9883, keepalive=60)
            client.loop_start()
            if not self._connected.wait(12):
                client.loop_stop()
                client.disconnect()
                if self._tls_error:
                    raise PrinterLanError(self._tls_error, 502)
                raise PrinterLanError("La Kobra X n'a pas confirmé la connexion MQTT en 12 secondes.", 504)
        except PrinterLanError:
            raise
        except Exception:
            try:
                client.loop_stop()
                client.disconnect()
            except Exception:
                pass
            if self._tls_error:
                raise PrinterLanError(self._tls_error, 502)
            raise PrinterLanError("Échec de la connexion MQTT sécurisée à la Kobra X.", 503)
        with self._lock:
            self._client = client
            self._snapshot["connected"] = True
            self._snapshot["model"] = creds["model"]
        return self.status()


monitor = ReadOnlyMonitor()
