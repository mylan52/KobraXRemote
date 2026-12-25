"""API regression coverage with synthetic data; never contacts a real printer or HA."""
import io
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


if __name__ == "__main__":
    unittest.main()
