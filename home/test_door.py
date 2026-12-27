import os
import socket
import ssl
import tempfile
import threading
import time
import unittest
from pathlib import Path
from unittest import mock

import hed_home
from hed_home import GUESTS, Handler, Server, certificate, empty
from speakers import Speakers


class QuietTest(unittest.TestCase):
    def test_the_library_does_not_report(self):
        self.assertEqual(os.environ.get("ORT_DISABLE_TELEMETRY"), "1")

    def test_both_speaker_models_are_needed(self):
        with tempfile.TemporaryDirectory() as t:
            at = Path(t)
            (at / "wespeaker_x.onnx").touch()
            (at / "model.onnx").touch()
            self.assertIsNone(Speakers(at).here())
            (at / "a-segmentation-b").mkdir()
            (at / "a-segmentation-b" / "model.onnx").touch()
            self.assertEqual([p.name for p in Speakers(at).here()], ["wespeaker_x.onnx", "model.onnx"])


class Phones:
    def allows(self, token):
        return token == "good"


class Listener:
    name = "test"
    speakers = None

    def __init__(self):
        self.heard = []

    def transcribe(self, sound, terms, people, voices, line):
        self.heard.append(Path(sound))
        line({"words": []})


class Door(unittest.TestCase):
    def setUp(self):
        d = tempfile.TemporaryDirectory()
        self.addCleanup(d.cleanup)
        self.dir = Path(d.name)
        cert, key, _ = certificate(self.dir)
        Handler.phones, Handler.phone_model, Handler.thinker, Handler.shelf, Handler.listener = Phones(), None, None, None, Listener()
        Handler.incoming = self.dir / "incoming"
        empty(Handler.incoming)
        self.server = Server(("127.0.0.1", 0), Handler)
        self.server.tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        self.server.tls.load_cert_chain(cert, key)
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.addCleanup(self.server.server_close)
        self.addCleanup(self.server.shutdown)

    def ask(self, head, body=b"", token="good"):
        c = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
        c.check_hostname, c.verify_mode = False, ssl.CERT_NONE
        with socket.create_connection(self.server.server_address, 10) as raw, c.wrap_socket(raw) as s:
            s.sendall(f"{head} HTTP/1.1\r\nHost: x\r\nAuthorization: Bearer {token}\r\nContent-Length: {len(body)}\r\n\r\n".encode() + body)
            got = b""
            while b := s.recv(65536):
                got += b
        return int(got.split()[1])

    def test_sound_is_heard_and_not_kept(self):
        self.assertEqual(self.ask("POST /transcribe", b"x" * 1000), 200)
        self.assertEqual(Handler.listener.heard[0].parent, Handler.incoming)
        for _ in range(50):
            if not any(Handler.incoming.iterdir()):
                break
            time.sleep(0.05)
        self.assertEqual(list(Handler.incoming.iterdir()), [])

    def test_what_a_crash_left_is_deleted_and_nothing_else(self):
        (Handler.incoming / "hed-old").write_bytes(b"sound")
        (Handler.incoming / "other").write_bytes(b"mine")
        empty(Handler.incoming)
        self.assertEqual([p.name for p in Handler.incoming.iterdir()], ["other"])

    def test_a_pack_is_given_only_by_its_name(self):
        live = self.dir / "live.zip"
        live.write_bytes(b"PK" + b"x" * 5000)
        with mock.patch.object(Handler, "packs", {"live": live}):
            self.assertEqual(self.ask("GET /pack/live"), 200)
            self.assertNotEqual(self.ask("GET /pack/live", token="bad"), 200)
            for other in ("/pack/meaning", "/pack/", "/pack/../key.pem", "/pack/live.zip"):
                self.assertEqual(self.ask("GET " + other), 404)

    def test_a_full_disk_is_said_before_the_sound_comes(self):
        with mock.patch.object(hed_home.shutil, "disk_usage", return_value=mock.Mock(free=1000)):
            self.assertEqual(self.ask("POST /transcribe", b"x"), 507)

    def test_no_reaches_a_phone_that_is_still_sending(self):
        with mock.patch.object(hed_home.shutil, "disk_usage", return_value=mock.Mock(free=1000)):
            self.assertEqual(self.ask("POST /transcribe", bytes(8 << 20)), 507)
        for _ in range(2):
            self.assertTrue(Handler.uploads.acquire(blocking=False))
            self.addCleanup(Handler.uploads.release)
        self.assertEqual(self.ask("POST /transcribe", bytes(8 << 20)), 503)

    def test_every_no_reaches_a_phone_that_is_still_sending(self):
        sound = bytes(8 << 20)
        with mock.patch.object(hed_home.time, "sleep"):
            self.assertEqual(self.ask("POST /transcribe", sound, token="bad"), 401)
            self.assertEqual(self.ask("PUT /shelf/a/b", sound, token="bad"), 401)
        self.assertEqual(self.ask("PUT /shelf/a/b", sound), 503)  # no backup folder
        self.assertEqual(self.ask("PUT /elsewhere", sound), 400)
        self.assertEqual(self.ask("POST /think", sound), 400)  # nothing that thinks

    def test_silent_guests_do_not_fill_the_house(self):
        quiet = [socket.create_connection(self.server.server_address, 5) for _ in range(GUESTS)]
        self.addCleanup(lambda: [q.close() for q in quiet])
        time.sleep(0.3)
        self.assertEqual(self.server.guests, {"127.0.0.1": GUESTS // 2})
        for q in quiet:
            q.close()
        for _ in range(100):
            if not self.server.guests:
                break
            time.sleep(0.05)
        self.assertEqual(self.server.guests, {})
        self.assertEqual(self.ask("GET /hello"), 200)

    def test_a_stranger_that_drips_is_let_go(self):
        real = threading.Timer
        with mock.patch.object(hed_home.threading, "Timer", lambda s, f, a: real(1, f, a)):
            with socket.create_connection(self.server.server_address, 5) as s:
                began = time.time()
                try:
                    while time.time() - began < 6:
                        s.sendall(b"\x16")
                        time.sleep(0.2)
                except OSError:
                    pass
                self.assertLess(time.time() - began, 4)


if __name__ == "__main__":
    unittest.main()
