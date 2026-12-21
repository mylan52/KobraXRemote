import asyncio
import base64
import json
import os
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest import mock

from starlette.requests import Request

_TEST_DATA = tempfile.TemporaryDirectory(prefix="kobra-slicer-tests-")
os.environ["KOBRA_DATA_DIR"] = _TEST_DATA.name

import main


def make_request(payload):
    body = json.dumps(payload).encode("utf-8")
    sent = False

    async def receive():
        nonlocal sent
        if sent:
            return {"type": "http.disconnect"}
        sent = True
        return {"type": "http.request", "body": body, "more_body": False}

    scope = {
        "type": "http", "asgi": {"version": "3.0"}, "http_version": "1.1",
        "method": "POST", "scheme": "http", "path": "/api/printer/certificate",
        "raw_path": b"/api/printer/certificate", "query_string": b"",
        "headers": [(b"content-type", b"application/json")],
        "client": ("127.0.0.1", 1234), "server": ("127.0.0.1", 8098),
    }
    return Request(scope, receive)


class CertificateImportTests(unittest.TestCase):
    def test_slice_rejects_malformed_numeric_options_as_client_error(self):
        with tempfile.TemporaryDirectory() as temp:
            jobs = Path(temp)
            job_id = "0123456789abcdef"
            (jobs / job_id).mkdir()
            token = "expected-test-token-0123456789-ABCDEFGHIJKLMNOPQRSTUVWXYZ"
            with mock.patch.object(main, "TOKEN", token), \
                 mock.patch.object(main, "JOBS", jobs), \
                 mock.patch.object(main, "profile_status", return_value={
                     "engine": True, "machine": True, "process_count": 1, "filament_count": 1
                 }):
                with self.assertRaises(main.HTTPException) as err:
                    main.slice_model(job_id, {"infill": "not-a-number"}, "Bearer " + token)
            self.assertEqual(err.exception.status_code, 400)
            self.assertIn("paramètres numériques", err.exception.detail)

    def test_slice_rejects_boolean_values_for_integer_options(self):
        with tempfile.TemporaryDirectory() as temp:
            jobs = Path(temp)
            job_id = "fedcba9876543210"
            (jobs / job_id).mkdir()
            token = "expected-test-token-0123456789-ABCDEFGHIJKLMNOPQRSTUVWXYZ"
            with mock.patch.object(main, "TOKEN", token), \
                 mock.patch.object(main, "JOBS", jobs), \
                 mock.patch.object(main, "profile_status", return_value={
                     "engine": True, "machine": True, "process_count": 1, "filament_count": 1
                 }):
                with self.assertRaises(main.HTTPException) as err:
                    main.slice_model(job_id, {"infill": True}, "Bearer " + token)
            self.assertEqual(err.exception.status_code, 400)

    def test_slice_rejects_fractional_integer_options(self):
        with tempfile.TemporaryDirectory() as temp:
            jobs = Path(temp)
            job_id = "1234567890abcdef"
            (jobs / job_id).mkdir()
            token = "expected-test-token-0123456789-ABCDEFGHIJKLMNOPQRSTUVWXYZ"
            with mock.patch.object(main, "TOKEN", token), \
                 mock.patch.object(main, "JOBS", jobs), \
                 mock.patch.object(main, "profile_status", return_value={
                     "engine": True, "machine": True, "process_count": 1, "filament_count": 1
                 }):
                with self.assertRaises(main.HTTPException) as err:
                    main.slice_model(job_id, {"infill": 15.5}, "Bearer " + token)
            self.assertEqual(err.exception.status_code, 400)

    def test_duplicate_slice_for_same_job_is_rejected(self):
        job_id = "0123456789abcdef"
        with main.slice_guard(job_id):
            with self.assertRaises(main.HTTPException) as err:
                with main.slice_guard(job_id):
                    pass
            self.assertEqual(err.exception.status_code, 409)
        self.assertIn(job_id, main.ACTIVE_JOBS)
        main.release_slice_job(job_id)
        self.assertNotIn(job_id, main.ACTIVE_JOBS)

    def test_job_cleanup_does_not_wait_for_active_slice_lock(self):
        self.assertTrue(main.SLICE_LOCK.acquire(blocking=False))
        try:
            # Upload is an async route: cleanup must skip rather than block the event loop.
            main.prune_old_jobs()
        finally:
            main.SLICE_LOCK.release()

    def test_upload_limit_uses_safe_default_for_invalid_configuration(self):
        with mock.patch.dict(os.environ, {"MAX_UPLOAD_MB": "not-a-number"}):
            self.assertEqual(main.configured_upload_limit(), 200)

    def test_upload_limit_is_clamped_to_safe_bounds(self):
        with mock.patch.dict(os.environ, {"MAX_UPLOAD_MB": "-10"}):
            self.assertEqual(main.configured_upload_limit(), 1)
        with mock.patch.dict(os.environ, {"MAX_UPLOAD_MB": "99999"}):
            self.assertEqual(main.configured_upload_limit(), 2000)

    def test_reslicing_clears_previous_gcode_before_generating_new_output(self):
        with tempfile.TemporaryDirectory() as temp:
            folder = Path(temp)
            old_output = folder / "output"
            old_output.mkdir()
            (old_output / "previous.gcode").write_text("G28\\n")
            output = main.prepare_slice_output(folder)
            self.assertTrue(output.is_dir())
            self.assertEqual(list(output.iterdir()), [])

    def test_health_exposes_addon_version_and_update_state_without_secrets(self):
        with tempfile.TemporaryDirectory() as temp:
            config = Path(temp)
            state_file = config / "auto_update_state.json"
            state_file.write_text(json.dumps({
                "commit": "a" * 40, "status": "rebuilt", "updated_at": 1760000000
            }))
            with mock.patch.object(main, "CONFIG", config), \
                 mock.patch.object(main, "UPDATE_STATE_FILE", state_file), \
                 mock.patch.object(main, "ADDON_VERSION", "0.5.8"), \
                 mock.patch.object(main, "profile_status", return_value={
                     "engine": True, "machine": True, "process_count": 1, "filament_count": 1
                 }):
                result = main.health()
            self.assertEqual(result["addon_version"], "0.5.8")
            self.assertEqual(result["update_status"], "rebuilt")
            self.assertEqual(result["updated_at"], 1760000000)
            self.assertNotIn("commit", result)

    def test_job_identifier_requires_generated_lowercase_hex_format(self):
        with tempfile.TemporaryDirectory() as temp:
            with mock.patch.object(main, "JOBS", Path(temp)):
                for invalid in ("../0123456789abcde", "G123456789abcdef", "１２３４５６７８９０１２３４５"):
                    with self.assertRaises(main.HTTPException) as err:
                        main.job_folder(invalid)
                    self.assertEqual(err.exception.status_code, 400)

    def test_job_metadata_corruption_returns_client_conflict(self):
        with tempfile.TemporaryDirectory() as temp:
            folder = Path(temp) / "0123456789abcdef"
            folder.mkdir()
            token = "expected-test-token-0123456789-ABCDEFGHIJKLMNOPQRSTUVWXYZ"
            with mock.patch.object(main, "TOKEN", token), mock.patch.object(main, "JOBS", Path(temp)):
                with self.assertRaises(main.HTTPException) as err:
                    main.get_job(folder.name, "Bearer " + token)
            self.assertEqual(err.exception.status_code, 409)

    def test_gcode_download_rejects_path_traversal_in_metadata(self):
        with tempfile.TemporaryDirectory() as temp:
            folder = Path(temp) / "0123456789abcdef"
            folder.mkdir()
            (folder / "job.json").write_text(json.dumps({
                "status": "sliced", "gcode": "../../outside.gcode"
            }))
            token = "expected-test-token-0123456789-ABCDEFGHIJKLMNOPQRSTUVWXYZ"
            with mock.patch.object(main, "TOKEN", token), mock.patch.object(main, "JOBS", Path(temp)):
                with self.assertRaises(main.HTTPException) as err:
                    main.download_gcode(folder.name, "Bearer " + token)
            self.assertEqual(err.exception.status_code, 409)

    def test_job_metadata_symlink_is_rejected(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            folder = root / "0123456789abcdef"
            folder.mkdir()
            outside = root / "outside.json"
            outside.write_text('{"status":"sliced"}')
            try:
                (folder / "job.json").symlink_to(outside)
            except (OSError, NotImplementedError):
                self.skipTest("Symbolic links are unavailable on this platform")
            token = "expected-test-token-0123456789-ABCDEFGHIJKLMNOPQRSTUVWXYZ"
            with mock.patch.object(main, "TOKEN", token), mock.patch.object(main, "JOBS", root):
                with self.assertRaises(main.HTTPException) as err:
                    main.get_job(folder.name, "Bearer " + token)
            self.assertEqual(err.exception.status_code, 409)

    def test_gcode_download_rejects_symlinked_output_directory(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            folder = root / "0123456789abcdef"
            folder.mkdir()
            outside = root / "outside"
            outside.mkdir()
            (outside / "print.gcode").write_text("G28\\n")
            (folder / "job.json").write_text(json.dumps({"status": "sliced", "gcode": "print.gcode"}))
            try:
                (folder / "output").symlink_to(outside, target_is_directory=True)
            except (OSError, NotImplementedError):
                self.skipTest("Symbolic links are unavailable on this platform")
            token = "expected-test-token-0123456789-ABCDEFGHIJKLMNOPQRSTUVWXYZ"
            with mock.patch.object(main, "TOKEN", token), mock.patch.object(main, "JOBS", root):
                with self.assertRaises(main.HTTPException) as err:
                    main.download_gcode(folder.name, "Bearer " + token)
            self.assertEqual(err.exception.status_code, 404)

    def test_printer_identity_fails_closed_without_http_request(self):
        import urllib.request
        with mock.patch.object(
            urllib.request, "urlopen",
            side_effect=AssertionError("Unencrypted printer HTTP must never be called")
        ) as urlopen:
            with self.assertRaises(main.HTTPException) as err:
                main.identify_printer()
        self.assertEqual(err.exception.status_code, 503)
        self.assertIn("jeton LAN tournant", str(err.exception))
        urlopen.assert_not_called()

    def test_printer_status_fails_closed_without_contacting_printer(self):
        with mock.patch.object(main, "TOKEN", "expected-test-token-0123456789-ABCDEFGHIJKLMNOPQRSTUVWXYZ"), \
             mock.patch.object(main.monitor, "connect_readonly",
                               side_effect=AssertionError("Printer must not be contacted")) as connect:
            with self.assertRaises(main.HTTPException) as err:
                main.printer_status("Bearer expected-test-token-0123456789-ABCDEFGHIJKLMNOPQRSTUVWXYZ")
        self.assertEqual(err.exception.status_code, 503)
        self.assertIn("HTTP non chiffré", str(err.exception))
        connect.assert_not_called()

    def test_rejects_short_api_token(self):
        with mock.patch.object(main, "TOKEN", "too-short"):
            with self.assertRaises(main.HTTPException) as err:
                main.authorize("Bearer too-short")
        self.assertEqual(err.exception.status_code, 503)
        self.assertIn("32 caractères", str(err.exception))

    def test_requires_api_token(self):
        request = make_request({})
        with mock.patch.object(main, "TOKEN", "expected-test-token-0123456789-ABCDEFGHIJKLMNOPQRSTUVWXYZ"):
            with self.assertRaises(main.HTTPException) as err:
                asyncio.run(main.install_printer_certificate(request, "Bearer wrong-test-token-0123456789-ABCDEFGHIJKLMNOPQRSTUVWXYZ"))
        self.assertEqual(err.exception.status_code, 401)

    def test_rejects_oversized_request(self):
        request = make_request({"padding": "x" * (main.MAX_CERT_REQUEST_BYTES + 1)})
        with mock.patch.object(main, "TOKEN", "expected-test-token-0123456789-ABCDEFGHIJKLMNOPQRSTUVWXYZ"):
            with self.assertRaises(main.HTTPException) as err:
                asyncio.run(main.install_printer_certificate(request, "Bearer expected-test-token-0123456789-ABCDEFGHIJKLMNOPQRSTUVWXYZ"))
        self.assertEqual(err.exception.status_code, 413)

    def test_rejects_malformed_pem_without_writing_files(self):
        with tempfile.TemporaryDirectory() as temp:
            request = make_request({
                "certificates": [base64.b64encode(b"not a certificate").decode()],
                "keys": [base64.b64encode(b"not a private key").decode()],
            })
            with mock.patch.object(main, "TOKEN", "expected-test-token-0123456789-ABCDEFGHIJKLMNOPQRSTUVWXYZ"), \
                 mock.patch.object(main, "CONFIG", Path(temp)):
                with self.assertRaises(main.HTTPException) as err:
                    asyncio.run(main.install_printer_certificate(request, "Bearer expected-test-token-0123456789-ABCDEFGHIJKLMNOPQRSTUVWXYZ"))
            self.assertEqual(err.exception.status_code, 400)
            self.assertEqual(list(Path(temp).iterdir()), [])

    def test_installs_matching_anycubic_certificate_and_key(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            cert_path, key_path = root / "client.pem", root / "client-key.pem"
            subprocess.run([
                "openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes",
                "-keyout", str(key_path), "-out", str(cert_path), "-days", "1",
                "-subj", "/CN=AnycubicSlicer",
            ], check=True, capture_output=True)
            cert = cert_path.read_text()
            key = key_path.read_text()
            payload = {
                "certificates": [base64.b64encode(cert.encode()).decode()],
                "keys": [base64.b64encode(key.encode()).decode()],
            }
            request = make_request(payload)
            with mock.patch.object(main, "TOKEN", "expected-test-token-0123456789-ABCDEFGHIJKLMNOPQRSTUVWXYZ"), \
                 mock.patch.object(main, "CONFIG", root / "config"):
                result = asyncio.run(main.install_printer_certificate(request, "Bearer expected-test-token-0123456789-ABCDEFGHIJKLMNOPQRSTUVWXYZ"))
            self.assertTrue(result["ok"])
            installed_cert = root / "config" / "anycubic_slicer.pem"
            installed_key = root / "config" / "anycubic_slicer_key.pem"
            self.assertTrue(installed_cert.is_file())
            self.assertTrue(installed_key.is_file())
            context = main.ssl.SSLContext(main.ssl.PROTOCOL_TLS_CLIENT)
            context.check_hostname = False
            context.verify_mode = main.ssl.CERT_NONE
            context.load_cert_chain(str(installed_cert), str(installed_key))
            self.assertEqual(os.stat(installed_key).st_mode & 0o777, 0o600)


if __name__ == "__main__":
    unittest.main()
