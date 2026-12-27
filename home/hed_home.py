"""Transcribes, summarizes and answers for the Hed app on this computer.

    uv run hed_home.py --pair          shows a code to scan with the phone, then waits for work
    uv run hed_home.py --lan --pair    the same, open to the home network (without it only this computer can connect)

A phone gets in only with a secret it received while pairing, over TLS, and it accepts only the certificate it saw then.
The sound is written to a temporary file, transcribed and deleted. Neither sound nor text is kept or logged, and nothing goes to the internet.
Only with --backup it keeps files. The phone encrypts them before, unless its owner chose a backup without encryption.
"""
import argparse
import base64
import glob
import hashlib
import hmac
import ipaddress
import json
import os
import secrets
import shutil
import socket
import ssl
import subprocess
import sys
import tempfile
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlencode

from shelf import Shelf
from speakers import Speakers, quiet
from thinker import Gone, Thinker

PORT = 47110
MOST = 4 << 30  # bytes of sound in one request
MOST_TEXT = 8 << 20
SPARE = 2 << 30  # room that stays free on the disk
GUESTS = 32  # connections at the same time, and half of that from one address
PAIRING = 600  # seconds a new code can be used
RATE = 16_000


class Phones:
    """Who may come in. Only a fingerprint of each secret is kept, so this file does not open the door."""

    def __init__(self, folder: Path):
        self.file = folder / "phones.json"
        self.lock = threading.Lock()
        self.known: list[str] = json.loads(self.file.read_text()) if self.file.exists() else []
        self.shown: tuple[str, float] | None = None

    def save(self):
        tmp = self.file.with_suffix(".tmp")
        tmp.write_text(json.dumps(self.known))
        tmp.replace(self.file)

    def code(self) -> str:
        """What the screen shows. It is not the secret itself: a picture of the screen is worth nothing once a phone has come in."""
        self.shown = (secrets.token_urlsafe(32), time.time() + PAIRING)
        return self.shown[0]

    def pair(self, code: str) -> str | None:
        """Exchanges the code for a secret that was never on any screen. Works once."""
        with self.lock:
            if not self.shown or time.time() > self.shown[1] or not hmac.compare_digest(code.encode(), self.shown[0].encode()):
                return None
            self.shown = None
            secret = secrets.token_urlsafe(32)
            self.known.append(mark(secret))
            self.save()
            return secret

    def forget(self):
        with self.lock:
            self.known = []
            self.save()

    def allows(self, secret: str) -> bool:
        here = mark(secret)
        with self.lock:
            return any(hmac.compare_digest(p, here) for p in self.known)


def mark(secret: str) -> str:
    return hashlib.sha256(secret.encode()).hexdigest()


def certificate(folder: Path) -> tuple[Path, Path, str]:
    """Made once on this computer. The phone knows it by its fingerprint, so no outside authority is involved."""
    cert, key = folder / "cert.pem", folder / "key.pem"
    if not cert.exists() or not key.exists():
        tool = shutil.which("openssl") or next(iter(glob.glob(r"C:\Program Files\Git\*\bin\openssl.exe")), None)
        if not tool:
            sys.exit("openssl was not found. It comes with Git for Windows.")
        subprocess.run(
            [tool, "req", "-x509", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:prime256v1", "-nodes", "-days", "3650", "-subj", "/CN=hed-home",
             "-keyout", str(key), "-out", str(cert)], check=True, capture_output=True, env={**os.environ, "MSYS_NO_PATHCONV": "1"},
        )
        os.chmod(key, 0o600)
    return cert, key, hashlib.sha256(ssl.PEM_cert_to_DER_cert(cert.read_text())).hexdigest()


def addresses(lan: bool) -> list[str]:
    if not lan:
        return ["127.0.0.1"]
    found = {i[4][0] for i in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET)}
    # 169.254 is what a card without a network gives itself. The address may change, and then the name still finds the computer.
    return sorted(a for a in found if ipaddress.ip_address(a).is_private and not a.startswith(("127.", "169.254."))) + [socket.gethostname().lower() + ".local"]


def read_sound(path: str):
    """One channel at 16 kHz, from any format. Not with faster-whisper's own reader, which breaks with newer versions of PyAV."""
    import av
    import numpy as np
    parts = []
    with av.open(path) as f:
        to = av.AudioResampler(format="s16", layout="mono", rate=RATE)
        for frame in f.decode(audio=0):
            parts += [r.to_ndarray().reshape(-1) for r in to.resample(frame)]
        parts += [r.to_ndarray().reshape(-1) for r in to.resample(None)]
    return np.concatenate(parts).astype(np.float32) / 32768 if parts else np.zeros(0, np.float32)


class Voice:
    """How loud it is every 10 ms. After a pause the model says that a word begins up to half a second too early, and here a word begins where the voice does."""

    def __init__(self, pcm):
        import numpy as np
        n = len(pcm) // 160
        power = np.square(pcm[: n * 160]).reshape(n, 160).mean(axis=1) if n else np.zeros(0)
        self.db = 10 * np.log10(power + 1e-10)
        self.percentile = np.percentile

    def start(self, start: int, end: int) -> int:
        a, b = start // 10, end // 10
        around = self.db[max(0, a - 200): b + 200]
        if len(around) < 50 or b - a < 5:
            return start
        loud = self.percentile(around, 90)
        quiet = max(self.percentile(around, 10), loud - 45)  # a clean recording is silent far below the end of a word
        if loud - quiet < 10:
            return start  # too noisy to tell
        limit = quiet + 0.35 * (loud - quiet)
        voice = self.db[a:b] > limit
        # The end of the word before may still be heard, and then comes the pause. Shorter ones belong to the word, like before a "t".
        for i in range(min(15, len(voice) - 10)):
            if not voice[i: i + 10].any():
                a += i
                break
        for i in range(a, b - 3):
            if (self.db[i: i + 3] > limit).all():
                return start if i == start // 10 else max(start, i * 10 - 20)
        return start


class Listener:
    """The model. One recording at a time, and it leaves the graphics card after ten quiet minutes."""

    def __init__(self, folder: Path, device: str, speakers: Speakers | None, card, before):
        """[card]: held by whoever uses the graphics card. [before]: makes room on it."""
        self.speakers = speakers
        self.folder, self.device = folder, device
        self.name = folder.name.replace("-ct2", "")
        self.lock, self.before = card, before
        self.model = None
        self.early = 30 if "turbo" in self.name else 75  # how much before the word this model points, measured in milliseconds
        self.last = 0.0
        threading.Thread(target=self.rest, daemon=True).start()

    def load(self):
        if self.model is None:
            self.before()
            # The libraries of the graphics card come as Python packages, and Windows has to be told where they are.
            import site
            for d in [p for s in site.getsitepackages() for p in glob.glob(os.path.join(s, "nvidia", "*", "bin"))]:
                os.add_dll_directory(d)
                os.environ["PATH"] = d + os.pathsep + os.environ["PATH"]
            from faster_whisper import WhisperModel
            self.model = WhisperModel(str(self.folder), device=self.device, compute_type="int8_float16" if self.device == "cuda" else "int8", local_files_only=True)
        return self.model

    def rest(self):
        while True:
            time.sleep(30)
            if self.model is not None and time.time() - self.last > 600 and self.lock.acquire(blocking=False):
                try:
                    self.model = None
                finally:
                    self.lock.release()

    def leave(self):
        self.model = None

    def transcribe(self, sound: str, terms: str, people: bool, voices: bool, tell):
        """[people]: also who speaks when. [voices]: also what each of them sounds like, for a phone that remembers people. Calls [tell] with what is ready. When it raises, the phone is gone and the work stops."""
        gone = threading.Event()
        with self.lock:
            try:
                model = self.load()
                quiet()
                from faster_whisper.vad import VadOptions, get_speech_timestamps
                pcm = read_sound(sound)
                total = max(len(pcm), 1) / RATE
                options = VadOptions(min_silence_duration_ms=500, speech_pad_ms=200)
                speech = [[s["start"] * 1000 // RATE, s["end"] * 1000 // RATE] for s in get_speech_timestamps(pcm, options)]
                voice = Voice(pcm)
                tell({"speech": speech, "seconds": round(total, 1)})
                # Who speaks is found on the processor, while the graphics card writes the words.
                who = []

                def listen():
                    def alive():
                        if gone.is_set():
                            raise Gone()
                    try:
                        who.append(self.speakers.tell(pcm, alive))
                    except Gone:
                        pass
                    except Exception as e:  # the text is worth having without it
                        print(f"speakers failed: {type(e).__name__}", flush=True)
                other = threading.Thread(target=listen, daemon=True)
                if speech and people and self.speakers:
                    other.start()
                if speech:
                    # Hebrew is fixed, because this model was trained that way. English words in a sentence still come out in English.
                    segments, _ = model.transcribe(
                        pcm, language="he", beam_size=5, word_timestamps=True, vad_filter=True, vad_parameters=options, condition_on_previous_text=False,
                        hotwords=terms or None, no_speech_threshold=0.6, hallucination_silence_threshold=2.0,
                    )
                    for s in segments:
                        tell({"done": round(min(1.0, s.end / total), 4), "words": [
                            [w.word.strip(), voice.start(int(w.start * 1000) + self.early, int(w.end * 1000)), int(w.end * 1000), round(w.probability, 2)] for w in s.words or []]})
                if other.ident:
                    other.join()
                    if who:
                        turns, sounds = who[0]
                        tell({"turns": turns, **({"voices": sounds} if voices else {})})
                tell({"end": True})
            finally:
                gone.set()
                self.last = time.time()


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server_version, sys_version = "hed", ""
    timeout = 60
    phones: Phones
    listener: Listener
    phone_model: Path | None
    packs: dict[str, Path] = {}  # the small models for the phone, each as one zip file
    thinker: Thinker | None
    shelf: Shelf | None
    incoming: Path  # sound that is being heard now, and nothing else
    uploads = threading.BoundedSemaphore(2)

    def log_message(self, format, *args):
        pass  # not even addresses

    def answer(self, code: int, body: dict):
        data = json.dumps(body).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Connection", "close")
        self.end_headers()
        self.wfile.write(data)
        self.close_connection = True

    def no(self, code: int, why: str, size: int):
        """Says no, then takes what the phone is still sending. Closing at once would reset the connection, and the phone would not hear the answer."""
        self.answer(code, {"error": why})
        try:
            while size > 0 and (b := self.rfile.read(min(size, 1 << 20))):
                size -= len(b)
        except OSError:  # the phone left, or said nothing for too long
            pass

    def size(self) -> int:
        """How much is coming, or -1 when that is not said in numbers."""
        try:
            return int(self.headers.get("Content-Length", "0") or 0)
        except ValueError:
            return -1

    def token(self) -> str:
        kind, _, token = self.headers.get("Authorization", "").partition(" ")
        return token if kind == "Bearer" else ""

    def refuse(self):
        time.sleep(1)
        # A stranger that goes on sending is cut off by the timer of the server.
        self.no(401, "not paired", self.size())

    def welcome(self) -> bool:
        if self.phones.allows(self.token()):
            self.connection.known()
            return True
        self.refuse()
        return False

    def do_GET(self):
        if self.path == "/pair":
            secret = self.phones.pair(self.token())
            return self.answer(200, {"secret": secret}) if secret else self.refuse()
        if not self.welcome():
            return
        if self.path == "/hello":
            m = self.phone_model
            return self.answer(200, {"name": socket.gethostname(), "model": self.listener.name, "phoneModel": m.stat().st_size if m else 0,
                                     "thinks": self.thinker.name if self.thinker else "", "people": self.listener.speakers is not None, "backup": self.shelf.room() if self.shelf else -1, "packs": {k: p.stat().st_size for k, p in self.packs.items()}})
        if self.path.startswith("/shelf"):
            return self.keep()
        pack = self.packs.get(self.path.removeprefix("/pack/")) if self.path.startswith("/pack/") else None
        if pack or self.path == "/model" and self.phone_model:
            with open(pack or self.phone_model, "rb") as f:
                self.send_response(200)
                self.send_header("Content-Length", str(os.fstat(f.fileno()).st_size))
                self.send_header("Connection", "close")
                self.end_headers()
                shutil.copyfileobj(f, self.wfile, 1 << 20)
            self.close_connection = True
            return
        self.answer(404, {"error": "nothing here"})

    def do_PUT(self):
        if self.welcome():
            self.keep()

    def do_DELETE(self):
        if self.welcome():
            self.keep()

    def keep(self):
        """The backup. What is inside the files is not known here."""
        path, _, ask = self.path.partition("?")
        size = self.size()
        if not path.startswith("/shelf") or not 0 <= size <= Shelf.MOST:
            return self.no(400, "bad request", size)
        if not self.shelf:
            return self.no(503, "no backup folder", size)
        try:
            code, body = self.shelf.serve(self.command, path[6:].strip("/").split("/") if path[6:].strip("/") else [], ask == "sha",
                                          self.rfile.read(size) if size else b"", self.headers.get("X-Sha", ""))
        except ssl.SSLError:
            self.close_connection = True
            return
        if isinstance(body, dict):
            return self.answer(code, body)
        self.send_response(code)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Connection", "close")
        self.end_headers()
        self.wfile.write(body)
        self.close_connection = True

    def do_POST(self):
        if not self.welcome():
            return
        size = self.size()
        if self.path == "/transcribe" and 0 < size <= MOST:
            return self.transcribe(size)
        if self.path == "/think" and self.thinker and 0 < size <= MOST_TEXT:
            return self.think(size)
        self.no(400, "bad request", size)

    def transcribe(self, size: int):
        terms = base64.b64decode(self.headers.get("X-Terms", ""), validate=False).decode("utf-8", "replace")[:400]
        people, voices = self.headers.get("X-People") == "1", self.headers.get("X-Voices") == "1"
        if shutil.disk_usage(self.incoming).free < size + SPARE:
            return self.no(507, "no room", size)
        if not self.uploads.acquire(blocking=False):
            return self.no(503, "busy", size)
        sound = None
        try:
            fd, sound = tempfile.mkstemp(prefix="hed-", dir=self.incoming)
            with os.fdopen(fd, "wb") as f:
                left = size
                while left:
                    b = self.rfile.read(min(left, 1 << 20))
                    if not b:
                        return  # the phone is gone
                    f.write(b)
                    left -= len(b)
            self.lines("sound", lambda line: self.listener.transcribe(sound, terms, people, voices, line))
        except (OSError, ssl.SSLError):
            pass  # the phone left in the middle
        finally:
            self.close_connection = True
            if sound:
                os.unlink(sound)
            self.uploads.release()

    def think(self, size: int):
        try:
            o = json.loads(self.rfile.read(size))
            gone = threading.Event()
            self.lines("text", lambda line: self.thinker.work(o, line, gone.is_set), gone.set)
        except (OSError, ssl.SSLError):
            pass
        except (ValueError, TypeError):
            self.answer(400, {"error": "bad request"})
        finally:
            self.close_connection = True

    def lines(self, what: str, work, gone=lambda: None):
        """Answers with one line for each thing that is ready."""
        began = time.time()
        self.send_response(200)
        self.send_header("Content-Type", "application/x-ndjson")
        self.send_header("Transfer-Encoding", "chunked")
        self.send_header("Connection", "close")
        self.end_headers()
        sending = threading.Lock()

        def line(o: dict):
            data = json.dumps(o, ensure_ascii=False).encode() + b"\n"
            with sending:
                self.wfile.write(b"%x\r\n%s\r\n" % (len(data), data))
                self.wfile.flush()

        # Loading a model or waiting for another recording takes a while. An empty line tells the phone that we are here, and us that it is.
        quiet = threading.Event()

        def alive():
            while not quiet.wait(5):
                try:
                    line({})
                except OSError:
                    return gone()

        threading.Thread(target=alive, daemon=True).start()
        try:
            work(line)
        except (OSError, Gone):
            return
        except Exception as e:  # the kind of error, never the content
            print(f"failed: {type(e).__name__}", flush=True)
            line({"error": type(e).__name__})
        finally:
            quiet.set()
        with sending:
            self.wfile.write(b"0\r\n\r\n")
        print(f"{what}: {time.time() - began:.1f} s", flush=True)


def hang_up(held: list):
    try:
        held[0].shutdown(socket.SHUT_RDWR)
    except OSError:
        pass


def empty(folder: Path):
    """Sound that was on its way when the computer or this program stopped. Nothing else is ever written there."""
    folder.mkdir(parents=True, exist_ok=True)
    for f in folder.glob("hed-*"):
        try:
            f.unlink()
        except OSError:
            pass  # still open in a thread that is ending. The next start takes it


class Server(ThreadingHTTPServer):
    daemon_threads = True
    allow_reuse_address = False
    tls: ssl.SSLContext

    def __init__(self, *a, **k):
        self.guests, self.door = {}, threading.Lock()
        super().__init__(*a, **k)

    def process_request(self, request, client_address):
        who = client_address[0]
        with self.door:
            if sum(self.guests.values()) >= GUESTS or self.guests.get(who, 0) >= GUESTS // 2:
                return self.shutdown_request(request)
            self.guests[who] = self.guests.get(who, 0) + 1
        try:
            super().process_request(request, client_address)
        except BaseException:
            self.left(who)
            raise

    def process_request_thread(self, request, client_address):
        try:
            super().process_request_thread(request, client_address)
        finally:
            self.left(client_address[0])

    def left(self, who):
        with self.door:
            self.guests[who] -= 1
            if not self.guests[who]:
                del self.guests[who]

    def finish_request(self, request, client_address):
        # The handshake happens in the thread of the phone, so whoever connects and keeps silent does not stop the others.
        request.settimeout(15)
        # Whoever sends one letter now and then is let go too, unless it turns out to be a phone we know.
        held = [request]
        late = threading.Timer(20, hang_up, [held])
        late.daemon = True
        late.start()
        try:
            with self.tls.wrap_socket(request, server_side=True, do_handshake_on_connect=False) as s:
                held[0] = s
                s.known = late.cancel
                s.do_handshake()
                super().finish_request(s, client_address)
        finally:
            late.cancel()

    def handle_error(self, request, client_address):
        pass


def newest_engine() -> Path | None:
    """LM Studio brings one along. It is started by itself, because LM Studio writes what it is asked into a log."""
    found = (Path.home() / ".lmstudio/extensions/backends").glob("llama.cpp-*-nvidia-cuda12-*/llama-server.exe")
    return max(found, key=lambda p: [int(n) for n in p.parent.name.rsplit("-", 1)[1].split(".")], default=None)


def main():
    a = argparse.ArgumentParser(description="Transcribes, summarizes and answers for the Hed app on this computer.")
    a.add_argument("--model", required=True, type=Path, help="folder of a faster-whisper model")
    a.add_argument("--phone-model", type=Path, help="ggml file that a phone may take from here")
    a.add_argument("--packs", type=Path, help="folder with live.zip and meaning.zip, which a phone may take from here")
    a.add_argument("--speakers", type=Path, help="folder with the two models that tell who speaks")
    a.add_argument("--think", type=Path, help="gguf file of a language model, for summaries and questions")
    a.add_argument("--engine", type=Path, help="llama-server program. Without it, the one inside LM Studio is used")
    a.add_argument("--backup", type=Path, help="folder on another disk than Windows, where phones keep a backup")
    a.add_argument("--lan", action="store_true", help="open to the home network")
    a.add_argument("--port", type=int, default=PORT)
    a.add_argument("--pair", action="store_true", help="let a new phone in")
    a.add_argument("--forget", action="store_true", help="every phone has to pair again")
    a.add_argument("--host", action="append", help="another address the phone can use, for example 10.0.2.2 for an emulator")
    a.add_argument("--cpu", action="store_true", help="without the graphics card, much slower")
    a.add_argument("--data", type=Path, default=Path.home() / ".hed-home", help="where the certificate and the list of phones are")
    o = a.parse_args()
    if not (o.model / "model.bin").exists():
        sys.exit("There is no model in that folder.")
    if o.speakers and not Speakers(o.speakers).here():
        sys.exit("The two models that tell who speaks were not found. The folder needs wespeaker*.onnx, and a folder with segmentation in its name that holds model.onnx.")
    engine = o.engine or newest_engine()
    if o.think and not (o.think.exists() and engine):
        sys.exit("The language model or the program that runs it was not found.")
    try:
        Handler.shelf = Shelf(o.backup) if o.backup else None
    except ValueError as e:
        sys.exit(str(e))
    o.data.mkdir(parents=True, exist_ok=True)
    phones = Phones(o.data)
    if o.forget:
        phones.forget()
    cert, key, print_ = certificate(o.data)
    Handler.phones, Handler.phone_model = phones, o.phone_model
    Handler.packs = {k: p for k in ("live", "meaning") if o.packs and (p := o.packs / f"{k}.zip").is_file()}
    # The two models do not fit on a common graphics card together, so they take turns, and each makes room for the other.
    card = threading.Lock()
    Handler.thinker = Thinker(o.think, engine, card, lambda: Handler.listener.leave()) if o.think else None
    Handler.listener = Listener(o.model, "cpu" if o.cpu else "cuda", Speakers(o.speakers) if o.speakers else None, card, Handler.thinker.stop if o.think else lambda: None)
    server = Server(("0.0.0.0" if o.lan else "127.0.0.1", o.port), Handler)
    # Only now, because a second one on the same port has already failed, and the files may be of the first.
    Handler.incoming = o.data / "incoming"
    empty(Handler.incoming)
    server.tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    server.tls.minimum_version = ssl.TLSVersion.TLSv1_3
    server.tls.load_cert_chain(cert, key)
    if o.pair:
        link = "hed://pair?" + urlencode({"h": ",".join((o.host or []) + addresses(o.lan)), "p": o.port, "c": print_, "t": phones.code(), "n": socket.gethostname()})
        try:
            import segno
            segno.make(link, error="l").terminal(compact=True)
            print("Scan this with the camera of the phone. It works once, for ten minutes.")
        except ImportError:
            print(link)
    print(f"Ready on port {o.port}, {'for the home network' if o.lan else 'for this computer only'}.", flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        empty(Handler.incoming)


if __name__ == "__main__":
    main()
