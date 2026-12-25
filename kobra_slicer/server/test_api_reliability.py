"""API regression coverage with synthetic data; never contacts a real printer or HA."""
import io
import subprocess
import stat
import os
import tempfile
import time
import unittest
import urllib.error
from pathlib import Path
from unittest import mock

from fastapi.testclient import TestClient

_TEST_DATA = tempfile.TemporaryDirectory(prefix="kobra-api-tests-")
os.environ.setdefault("KOBRA_DATA_DIR", _TEST_DATA.name)

import main

TOKEN = "test-only-token-0123456789-ABCDEFGHIJKLMNOPQRSTUVWXYZ"
AUTH = {"Authorization": f"Bearer {TOKEN}"}


class AuthenticationTests(unittest.TestCase):
    def test_ha_base_url_normalizes_api_path(self):
        for value in ("http://homeassistant:8123", "http://homeassistant:8123/",
                      "http://homeassistant:8123/api", "http://homeassistant:8123/api/"):
            with self.subTest(value=value):
                self.assertEqual(main.normalized_ha_url(value), "http://homeassistant:8123/api/")
        self.assertEqual(main.normalized_ha_url("https://[fd00::1]:8123"), "https://[fd00::1]:8123/api/")

    def test_invalid_ha_urls_are_rejected_before_network(self):
        values = ("ftp://ha.local/api/", "http://", "http://ha:zero/api/",
                  "http://ha:0/api/", "http://ha:99999/api/", "https://ha:/api/",
                  "http://user:pass@ha/api/", "http://ha/api/?token=bad",
                  "http://ha/api/#fragment", "http://ha/not-api", "http://bad host/api/",
                  "http://bad%20host/api/", "http://hôte/api/", "http://ha/api/\\")
        for value in values:
            with self.subTest(value=value), mock.patch.object(main, "HA_API_URL", value), \
                 mock.patch.object(main.HA_HTTP, "open") as opener:
                with self.assertRaises(main.HTTPException) as error:
                    main.authorize(AUTH["Authorization"])
                self.assertEqual(error.exception.status_code, 503)
                self.assertEqual(main.ha_connectivity(),
                                 {"error": "invalid_configured_url", "api_reachable": False})
                opener.assert_not_called()

    def test_malformed_bearer_is_rejected_before_network(self):
        for token in (TOKEN + " x", TOKEN + "\nX", TOKEN + "\u20ac"):
            with self.subTest(token=repr(token)), mock.patch.object(main.HA_HTTP, "open") as opener:
                with self.assertRaises(main.HTTPException) as error:
                    main.authorize("Bearer " + token)
                self.assertEqual(error.exception.status_code, 401)
                opener.assert_not_called()

    def test_valid_token_checks_ha_once(self):
        with mock.patch.object(main.HA_HTTP, "open") as opener:
            opener.return_value.__enter__.return_value.status = 200
            main.authorize(AUTH["Authorization"])
        request = opener.call_args.args[0]
        self.assertEqual(request.get_header("Authorization"), AUTH["Authorization"])
        self.assertEqual(opener.call_args.kwargs["timeout"], 4)

    def test_redirect_is_not_followed(self):
        request = main.urllib.request.Request(
            "https://ha.example.invalid/api/", headers=AUTH
        )
        self.assertIsNone(main.NoRedirect().redirect_request(
            request, io.BytesIO(), 302, "Found", {}, "https://elsewhere.example.invalid/"
        ))

    def test_redirect_response_is_not_authentication(self):
        with mock.patch.object(main.HA_HTTP, "open", side_effect=urllib.error.HTTPError(
            main.HA_API_URL, 302, "Found", {"Location": "https://elsewhere.example.invalid/"}, None
        )):
            with self.assertRaises(main.HTTPException) as error:
                main.authorize(AUTH["Authorization"])
        self.assertEqual(error.exception.status_code, 503)

    def test_unavailable_ha_returns_503(self):
        with mock.patch.object(main.HA_HTTP, "open", side_effect=urllib.error.URLError("offline")):
            with self.assertRaises(main.HTTPException) as error:
                main.authorize(AUTH["Authorization"])
        self.assertEqual(error.exception.status_code, 503)


class UploadTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        jobs = mock.patch.object(main, "JOBS", self.root)
        jobs.start()
        self.addCleanup(jobs.stop)
        self.client = TestClient(main.app)
        self.addCleanup(self.client.close)

    def upload(self, name, data, headers=AUTH):
        return self.client.post("/api/models", files={"file": (name, data)}, headers=headers)

    def test_empty_stl_and_3mf_leave_no_job(self):
        with mock.patch.object(main, "authorize", return_value=None):
            for name in ("empty.stl", "empty.3mf"):
                with self.subTest(name=name):
                    response = self.upload(name, b"")
                    self.assertEqual(response.status_code, 422)
                    self.assertEqual(list(self.root.iterdir()), [])

    def test_nonempty_upload_preserves_bytes_and_metadata(self):
        with mock.patch.object(main, "authorize", return_value=None):
            response = self.upload("sample.stl", b"solid sample\nendsolid sample\n")
        self.assertEqual(response.status_code, 200)
        result = response.json()
        self.assertEqual(result["status"], "uploaded")
        self.assertEqual(result["size"], len(b"solid sample\nendsolid sample\n"))
        self.assertEqual((self.root / result["job_id"] / "model.stl").read_bytes(),
                         b"solid sample\nendsolid sample\n")

    def test_oversize_upload_cleans_partial_directory(self):
        with mock.patch.object(main, "authorize", return_value=None), \
             mock.patch.object(main, "MAX_UPLOAD_MB", 1):
            response = self.upload("oversize.stl", b"x" * (1024 * 1024 + 1))
        self.assertEqual(response.status_code, 413)
        self.assertEqual(list(self.root.iterdir()), [])

    def test_no_token_cannot_create_job(self):
        with mock.patch.object(main.HA_HTTP, "open") as opener:
            response = self.upload("sample.stl", b"sample", headers={})
        self.assertEqual(response.status_code, 401)
        self.assertEqual(list(self.root.iterdir()), [])
        opener.assert_not_called()

    def test_expired_active_job_is_not_pruned(self):
        active = self.root / "0123456789abcdef"
        inactive = self.root / "fedcba9876543210"
        for folder in (active, inactive):
            folder.mkdir()
            old = time.time() - main.JOB_RETENTION_SECONDS - 60
            os.utime(folder, (old, old))
        with mock.patch.object(main, "ACTIVE_JOBS", {active.name}):
            main.prune_old_jobs()
        self.assertTrue(active.exists())
        self.assertFalse(inactive.exists())


class SliceLifecycleTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        root = Path(self.temp.name)
        jobs, config, machine, process, filament = [
            root / part for part in ("jobs", "config", "machine", "process", "filament")
        ]
        for folder in (jobs, config, machine, process, filament):
            folder.mkdir()
        orca = root / "orca-fixture"
        orca.touch()
        (machine / (main.MACHINE + ".json")).write_text("{}")
        self.process_file = process / main.PROCESS_PRESETS["0.20mm Standard"]
        self.filament_file = filament / main.FILAMENT_PRESETS["Anycubic PLA"]
        self.process_file.write_text('{"outer_wall_speed":"100"}')
        self.filament_file.write_text('{"nozzle_temperature":["215"]}')
        self.job_id = "0123456789abcdef"
        self.job = jobs / self.job_id
        self.job.mkdir()
        self.model = self.job / "model.stl"
        self.model.write_text("synthetic model fixture")
        main.write_job_metadata(self.job, {"id": self.job_id, "status": "uploaded"})
        patcher = mock.patch.multiple(main, JOBS=jobs, CONFIG=config, MACHINE_DIR=machine,
                                      PROCESS_DIR=process, FILAMENT_DIR=filament, ORCA=orca,
                                      ACTIVE_JOBS=set())
        patcher.start()
        self.addCleanup(patcher.stop)
        auth = mock.patch.object(main, "authorize", return_value=None)
        auth.start()
        self.addCleanup(auth.stop)

    def simulate(self, files):
        def fake_engine(command, **kwargs):
            output = Path(command[command.index("--outputdir") + 1])
            for name, content in files.items():
                (output / name).write_bytes(content)
            return subprocess.CompletedProcess(command, 0, stdout="fixture success", stderr="")
        return fake_engine

    def test_duplicate_request_cannot_overwrite_active_job_metadata(self):
        original_process = self.process_file.read_bytes()
        original_filament = self.filament_file.read_bytes()

        def engine(command, **kwargs):
            marker = {"id": self.job_id, "status": "slicing", "marker": "first-request"}
            main.write_job_metadata(self.job, marker)
            with self.assertRaises(main.HTTPException) as error:
                main.slice_model(self.job_id, {"infill": 80}, AUTH["Authorization"])
            self.assertEqual(error.exception.status_code, 409)
            self.assertEqual(main.read_job_metadata(self.job), marker)
            self.assertIn(self.job_id, main.ACTIVE_JOBS)
            return self.simulate({"plate_1.gcode": b"; fixture"})(command, **kwargs)

        with mock.patch.object(main.subprocess, "run", side_effect=engine):
            self.assertEqual(main.slice_model(self.job_id, {}, AUTH["Authorization"])["status"], "sliced")
        self.assertNotIn(self.job_id, main.ACTIVE_JOBS)
        self.assertEqual(self.process_file.read_bytes(), original_process)
        self.assertEqual(self.filament_file.read_bytes(), original_filament)

    def test_multi_plate_outputs_are_sorted_and_downloadable(self):
        outputs = {"plate_10.gcode": b"; plate ten", "plate_2.gcode": b"; plate two"}
        with mock.patch.object(main.subprocess, "run", side_effect=self.simulate(outputs)):
            result = main.slice_model(self.job_id, {}, AUTH["Authorization"])
        self.assertEqual([x["plate"] for x in result["gcodes"]], [2, 10])
        with TestClient(main.app) as client:
            response = client.get(f"/api/jobs/{self.job_id}/gcode?plate=10", headers=AUTH)
            self.assertEqual(response.status_code, 200)
            self.assertEqual(response.content, outputs["plate_10.gcode"])

    def test_arrangement_and_selected_plate_are_passed_to_engine(self):
        def engine(command, **kwargs):
            self.assertEqual(command[command.index("--arrange") + 1], "0")
            self.assertNotIn("--ensure-on-bed", command)
            self.assertEqual(command[command.index("--slice") + 1], "2")
            return self.simulate({"custom-name.gcode": b"; selected plate"})(command, **kwargs)
        with mock.patch.object(main.subprocess, "run", side_effect=engine):
            result = main.slice_model(self.job_id, {"arrange": False, "plate": 2}, AUTH["Authorization"])
        self.assertEqual(result["requested_plate"], 2)
        self.assertFalse(result["arrange"])
        self.assertEqual(result["gcodes"][0]["plate"], 2)
        with TestClient(main.app) as client:
            response = client.get(f"/api/jobs/{self.job_id}/gcode?plate=2", headers=AUTH)
            self.assertEqual(response.content, b"; selected plate")
            self.assertEqual(client.get(f"/api/jobs/{self.job_id}/gcode?plate=1", headers=AUTH).status_code, 404)

    def test_wrong_plate_output_is_not_accepted(self):
        for outputs in ({"plate_1.gcode": b"; wrong"}, {"plate_2.gcode": b"; correct", "plate_3.gcode": b"; extra"}):
            with self.subTest(outputs=outputs), mock.patch.object(main.subprocess, "run", side_effect=self.simulate(outputs)):
                with self.assertRaises(main.HTTPException) as error:
                    main.slice_model(self.job_id, {"plate": 2}, AUTH["Authorization"])
                self.assertEqual(error.exception.status_code, 500)
                self.assertEqual(main.read_job_metadata(self.job)["error"], "unexpected_plate")

    def test_arrangement_type_is_strict(self):
        with mock.patch.object(main.subprocess, "run") as engine:
            with self.assertRaises(main.HTTPException) as error:
                main.slice_model(self.job_id, {"arrange": "false"}, AUTH["Authorization"])
            self.assertEqual(error.exception.status_code, 400)
            engine.assert_not_called()

    def test_empty_or_ambiguous_gcode_does_not_mark_job_sliced(self):
        for outputs in ({"plate_1.gcode": b""},
                        {"plate_1.gcode": b"; fixture", "other_plate_1.gcode": b"; duplicate"}):
            with self.subTest(outputs=outputs), mock.patch.object(main.subprocess, "run",
                    side_effect=self.simulate(outputs)):
                with self.assertRaises(main.HTTPException) as error:
                    main.slice_model(self.job_id, {}, AUTH["Authorization"])
                self.assertEqual(error.exception.status_code, 500)
                self.assertEqual(main.read_job_metadata(self.job)["status"], "error")
                self.assertNotIn(self.job_id, main.ACTIVE_JOBS)

    def test_timeout_restores_presets_and_releases_job(self):
        original_process = self.process_file.read_bytes()
        original_filament = self.filament_file.read_bytes()
        with mock.patch.object(main.subprocess, "run", side_effect=subprocess.TimeoutExpired("fixture", 1800)):
            with self.assertRaises(main.HTTPException) as error:
                main.slice_model(self.job_id, {}, AUTH["Authorization"])
        self.assertEqual(error.exception.status_code, 504)
        self.assertEqual(main.read_job_metadata(self.job)["error"], "timeout")
        self.assertNotIn(self.job_id, main.ACTIVE_JOBS)
        self.assertEqual(self.process_file.read_bytes(), original_process)
        self.assertEqual(self.filament_file.read_bytes(), original_filament)

    def test_atomic_metadata_preserves_default_and_existing_permissions(self):
        metadata = self.job / "job.json"
        reference = self.job / "legacy.txt"
        reference.write_text("fixture")
        self.assertEqual(stat.S_IMODE(metadata.stat().st_mode),
                         stat.S_IMODE(reference.stat().st_mode))
        metadata.chmod(0o600)
        main.write_job_metadata(self.job, {"status": "sliced"})
        self.assertEqual(stat.S_IMODE(metadata.stat().st_mode), 0o600)

    def test_atomic_metadata_replacement_failure_retains_complete_old_document(self):
        old = main.read_job_metadata(self.job)
        with mock.patch.object(main.os, "replace", side_effect=OSError("synthetic write failure")):
            with self.assertRaises(OSError):
                main.write_job_metadata(self.job, {"status": "sliced"})
        self.assertEqual(main.read_job_metadata(self.job), old)
        self.assertEqual(list(self.job.glob(".job-*.tmp")), [])

    def test_legacy_empty_model_is_rejected_without_engine(self):
        self.model.write_bytes(b"")
        with mock.patch.object(main.subprocess, "run") as engine:
            with self.assertRaises(main.HTTPException) as error:
                main.slice_model(self.job_id, {}, AUTH["Authorization"])
        self.assertEqual(error.exception.status_code, 422)
        engine.assert_not_called()

    def test_legacy_corrupt_or_empty_download_fails_cleanly(self):
        output = self.job / "output"
        output.mkdir()
        (output / "plate_1.gcode").touch()
        main.write_job_metadata(self.job, {"status": "sliced", "gcode": "plate_1.gcode", "gcodes": None})
        with TestClient(main.app) as client:
            for suffix in ("", "?plate=1"):
                response = client.get(f"/api/jobs/{self.job_id}/gcode{suffix}", headers=AUTH)
                self.assertEqual(response.status_code, 409)


if __name__ == "__main__":
    unittest.main()
