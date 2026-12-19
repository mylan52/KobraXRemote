import base64
import hashlib
import json
import unittest
from unittest import mock

from Crypto.Cipher import AES
from Crypto.Util.Padding import pad

import printer_lan


class PrinterLanTests(unittest.TestCase):
    def test_credentials_reject_cloud_mode(self):
        with mock.patch.object(printer_lan, "_http_json", return_value={"ctrlType": "cloud", "modelId": "20030"}):
            with self.assertRaises(printer_lan.PrinterLanError) as err:
                printer_lan.fetch_credentials("192.168.1.33")
        self.assertEqual(err.exception.status, 409)

    def test_credentials_reject_wrong_model(self):
        with mock.patch.object(printer_lan, "_http_json", return_value={"ctrlType": "lan", "modelId": "20025"}):
            with self.assertRaises(printer_lan.PrinterLanError) as err:
                printer_lan.fetch_credentials("192.168.1.33")
        self.assertEqual(err.exception.status, 409)

    def test_credentials_handshake_and_aes_decryption(self):
        lan_token = "0123456789abcdef0123456789abcdef"
        key, iv = lan_token[16:32].encode(), b"1234567890abcdef"
        secret = {"username": "u-test", "password": "p-test", "deviceId": "device-test",
                  "modeId": "20030", "modelName": "Anycubic Kobra X"}
        encrypted = AES.new(key, AES.MODE_CBC, iv).encrypt(pad(json.dumps(secret).encode(), 16))
        ctrl = {"data": {"info": base64.b64encode(encrypted).decode(), "token": iv.decode()}}
        with mock.patch.object(printer_lan, "_http_json", side_effect=[
            {"ctrlType": "lan", "modelId": "20030", "token": lan_token}, ctrl
        ]) as http:
            result = printer_lan.fetch_credentials("192.168.1.33")
        self.assertEqual(result["device_id"], "device-test")
        # Credentials are needed internally by the MQTT client; only the public status/API must hide them.
        self.assertEqual(result["password"], "p-test")
        public_status = json.dumps(printer_lan.ReadOnlyMonitor().status())
        self.assertNotIn("p-test", public_status)
        self.assertNotIn("u-test", public_status)
        self.assertEqual(http.call_count, 2)
        self.assertTrue(http.call_args_list[1].args[2].startswith("/ctrl?"))

    def test_tls_fingerprint_requires_valid_sha256_pin(self):
        certificate = b"test-certificate"
        fingerprint = hashlib.sha256(certificate).hexdigest()
        self.assertEqual(printer_lan.verify_peer_fingerprint(certificate, fingerprint), fingerprint)
        with self.assertRaises(printer_lan.PrinterLanError):
            printer_lan.verify_peer_fingerprint(certificate, "")
        with self.assertRaises(printer_lan.PrinterLanError):
            printer_lan.verify_peer_fingerprint(certificate, "0" * 64)

    def test_tls_pin_mismatch_aborts_socket_open_before_mqtt_connect(self):
        monitor = printer_lan.ReadOnlyMonitor()
        client = mock.Mock()
        sock = mock.Mock()
        sock.getpeercert.return_value = b"untrusted-certificate"
        with mock.patch.object(
            printer_lan, "verify_peer_fingerprint",
            side_effect=printer_lan.PrinterLanError("TLS pin mismatch", 502)
        ):
            with self.assertRaises(printer_lan.PrinterLanError):
                monitor._on_socket_open(client, None, sock)
        self.assertEqual(monitor._tls_error, "TLS pin mismatch")
        client.disconnect.assert_not_called()

    def test_unencrypted_bootstrap_fails_closed_before_credentials(self):
        monitor = printer_lan.ReadOnlyMonitor()
        with mock.patch.object(printer_lan, "TLS_FINGERPRINT", "a" * 64):
            with mock.patch.object(printer_lan, "CERT_PATH") as cert:
                with mock.patch.object(printer_lan, "KEY_PATH") as key:
                    with mock.patch.object(printer_lan, "fetch_credentials") as fetch:
                        cert.is_file.return_value = True
                        key.is_file.return_value = True
                        with self.assertRaises(printer_lan.PrinterLanError) as err:
                            monitor.connect_readonly()
        self.assertEqual(err.exception.status, 503)
        self.assertIn("HTTP non chiffré", str(err.exception))
        fetch.assert_not_called()
    def test_missing_tls_pin_fails_before_lan_authentication(self):
        monitor = printer_lan.ReadOnlyMonitor()
        with mock.patch.object(printer_lan, "TLS_FINGERPRINT", ""), \
             mock.patch("pathlib.Path.is_file", return_value=True), \
             mock.patch.object(printer_lan, "fetch_credentials") as fetch:
            with self.assertRaises(printer_lan.PrinterLanError) as err:
                monitor.connect_readonly()
        self.assertEqual(err.exception.status, 409)
        fetch.assert_not_called()

    def test_host_rejects_non_private_addresses(self):
        with mock.patch.object(printer_lan, "PRINTER_HOST", "8.8.8.8"):
            with self.assertRaises(printer_lan.PrinterLanError):
                printer_lan._host()

    def test_status_never_contains_credentials(self):
        status = printer_lan.ReadOnlyMonitor().status()
        serialized = json.dumps(status)
        self.assertNotIn("password", serialized)
        self.assertNotIn("username", serialized)
        self.assertNotIn("token", serialized)


if __name__ == "__main__":
    unittest.main()
