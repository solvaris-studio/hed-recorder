"""After kill-test.sh, power-test.sh or fault-test.sh with `--el notes_ms 40` added to every START: is each name and note still there?
Usage: python scripts/notes_check.py <output folder of the test>. The recorder writes "name N" and then "note N", so they may differ by one."""
import json
import pathlib
import sys

bad = seen = notes = 0
for d in sorted(p.parent for p in pathlib.Path(sys.argv[1]).glob("recordings/*/recording.json")):
    if not (d / "user.json").exists():
        print(d.name, "ended before the first name")
        continue
    problem = None
    try:
        user = json.loads((d / "user.json").read_text("utf-8"))
        n = int(user["title"].removeprefix("name "))
        kept = json.loads((d / "notes.json").read_text("utf-8"))["notes"] if (d / "notes.json").exists() else []
        marked = {m["frame"]: m.get("text") for m in json.loads((d / "recording.json").read_text("utf-8"))["markers"]}
        numbers = sorted(int(k["text"].removeprefix("note ")) for k in kept)
        if user["folder"] != f"folder {n}":
            problem = "the name and the folder are not from the same moment"
        elif numbers != list(range(1, n + 1)) and numbers != list(range(1, n)):
            problem = f"{len(numbers)} notes after name {n}"
        elif any(marked.get(k["frame"]) != k["text"] for k in kept):
            problem = "a note is not in the finished recording"
        seen, notes = seen + 1, notes + len(kept)
    except (ValueError, KeyError, AttributeError) as e:
        problem = f"cannot be read: {type(e).__name__}"
    if problem:
        bad += 1
        print(d.name, "BAD:", problem)
print(f"{seen} recordings with a name, {notes} notes, {bad} bad")
sys.exit(1 if bad or not seen else 0)
