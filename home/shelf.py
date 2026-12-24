"""Keeps the backups of phones, as files in one folder. The phone encrypts them before, so nothing here can read them, unless its owner chose a backup without encryption.

    <folder>/<backup>/<file>
    <folder>/removed/<day>/<backup>/<file>    what a phone deleted or replaced, for thirty more days
"""
import hashlib
import os
import re
import shutil
import threading
import time
from pathlib import Path

VAULT = re.compile(r"[0-9a-f]{32}")
NAME = re.compile(r"[a-z0-9][a-z0-9-]{0,99}")


def on_system_disk(folder: Path) -> bool:
    """A backup next to Windows is lost together with it."""
    return bool(folder.drive) and folder.drive.upper() == os.environ.get("SystemDrive", "C:").upper()


def digest(path: Path) -> str:
    with open(path, "rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()


class Shelf:
    MOST = 80 << 20  # bytes in one file
    LEAVE = 5 << 30  # bytes that stay free on the disk
    KEEP = 30  # days

    def __init__(self, folder: Path, allow_system_disk=False):
        folder = folder.absolute()
        if on_system_disk(folder.resolve()) and not allow_system_disk:
            raise ValueError("The backup folder has to be on another disk than Windows.")
        if not Path(folder.anchor).exists():
            raise ValueError(f"The disk {folder.anchor} is not connected.")
        folder.mkdir(parents=True, exist_ok=True)
        self.folder = folder
        self.lock = threading.Lock()
        self.cleaned = 0.0
        self.clean()

    def room(self) -> int:
        try:
            return max(0, shutil.disk_usage(self.folder).free - self.LEAVE)
        except OSError:
            return -1  # the disk was taken out

    def serve(self, method: str, path: list[str], sha: bool, data: bytes, want: str):
        """Answers with a code, and with bytes or something to tell."""
        # The folder is not made again here: when a disk is taken out, nothing may be written in its place.
        if not self.folder.is_dir():
            return 503, {"error": "the disk is not there"}
        with self.lock:
            self.clean()  # also when nothing was deleted lately
        if len(path) > 2 or path and not VAULT.fullmatch(path[0]) or len(path) == 2 and not NAME.fullmatch(path[1]):
            return 400, {"error": "bad name"}
        try:
            if method == "GET" and len(path) < 2:
                if not path:
                    return 200, {"vaults": sorted(p.name for p in self.folder.iterdir() if p.is_dir() and VAULT.fullmatch(p.name))}
                here = self.folder / path[0]
                return 200, {"files": {p.name: p.stat().st_size for p in here.iterdir() if NAME.fullmatch(p.name)} if here.is_dir() else {}}
            if len(path) < 2:
                return 400, {"error": "bad request"}
            file = self.folder / path[0] / path[1]
            if method == "PUT":
                return self.put(file, data, want)
            if not file.is_file():
                return (200, {}) if method == "DELETE" else (404, {"error": "nothing here"})
            if method == "DELETE":
                with self.lock:
                    self.aside(file)
                return 200, {}
            return 200, {"sha": digest(file)} if sha else file.read_bytes()
        except OSError as e:
            return (507 if e.errno == 28 else 500), {"error": type(e).__name__}

    def put(self, file: Path, data: bytes, want: str):
        if not data or hashlib.sha256(data).hexdigest() != want:
            return 400, {"error": "arrived damaged"}
        if len(data) > self.room():
            return 507, {"error": "no room"}
        file.parent.mkdir(exist_ok=True)
        tmp = file.with_name(f"{file.name}.{threading.get_ident()}.tmp")
        try:
            with open(tmp, "wb") as f:
                f.write(data)
                f.flush()
                os.fsync(f.fileno())
            there = digest(tmp)
            if there != want:
                return 500, {"error": "the disk did not keep it"}
            with self.lock:
                if file.exists():
                    self.aside(file)
                tmp.replace(file)
            return 200, {"sha": there}
        finally:
            tmp.unlink(missing_ok=True)

    def aside(self, file: Path):
        """Not deleted at once: a phone in the wrong hands could ask for that."""
        to = self.folder / "removed" / time.strftime("%Y-%m-%d") / file.parent.name
        to.mkdir(parents=True, exist_ok=True)
        n, target = 0, to / file.name
        while target.exists():
            n += 1
            target = to / f"{file.name}.{n}"
        file.replace(target)
        self.clean()

    def clean(self):
        if time.time() - self.cleaned < 3600:
            return
        self.cleaned = time.time()
        removed = self.folder / "removed"
        for day in removed.iterdir() if removed.is_dir() else ():
            if not re.fullmatch(r"\d{4}-\d\d-\d\d", day.name):
                continue
            if time.time() - time.mktime(time.strptime(day.name, "%Y-%m-%d")) > self.KEEP * 86400:
                shutil.rmtree(day, ignore_errors=True)
