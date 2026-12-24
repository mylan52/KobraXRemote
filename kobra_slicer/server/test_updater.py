import os
import sys
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import updater


class UpdaterConfigurationTests(unittest.TestCase):
    def test_invalid_update_interval_uses_safe_default(self):
        with mock.patch.dict(os.environ, {"KX_UPDATE_INTERVAL_HOURS": "invalid"}):
            self.assertEqual(updater.configured_interval_seconds(), 24 * 3600)

    def test_update_interval_is_bounded(self):
        with mock.patch.dict(os.environ, {"KX_UPDATE_INTERVAL_HOURS": "-50"}):
            self.assertEqual(updater.configured_interval_seconds(), 3600)
        with mock.patch.dict(os.environ, {"KX_UPDATE_INTERVAL_HOURS": "9999"}):
            self.assertEqual(updater.configured_interval_seconds(), 168 * 3600)

    def test_invalid_branch_is_rejected_before_network_request(self):
        with mock.patch.object(updater, "BRANCH", "../outside"), \
             mock.patch.object(updater, "request") as request:
            with self.assertRaises(RuntimeError):
                updater.fetch_latest()
        request.assert_not_called()

    def test_branch_slashes_are_url_encoded(self):
        expected = "a" * 40
        with mock.patch.object(updater, "BRANCH", "feature/pi-orcaslicer"), \
             mock.patch.object(updater, "request", return_value=((f'{{"sha":"{expected}"}}').encode(), {})) as request:
            self.assertEqual(updater.fetch_latest(), expected)
        self.assertIn("commits/feature%2Fpi-orcaslicer", request.call_args.args[0])

    def test_latest_commit_requires_full_git_sha(self):
        with mock.patch.object(updater, "request", return_value=(b'{"sha":"not-a-real-sha"}', {})):
            with self.assertRaises(RuntimeError):
                updater.fetch_latest()

    def test_latest_commit_accepts_full_git_sha(self):
        expected = "a" * 40
        with mock.patch.object(updater, "request", return_value=((f'{{"sha":"{expected}"}}').encode(), {})):
            self.assertEqual(updater.fetch_latest(), expected)


if __name__ == "__main__":
    unittest.main()
