"""Checks what scripts/kill-test.sh or power-test.sh collected: every sample, and how much was lost before each kill."""
import array, json, pathlib, sys

out = pathlib.Path(sys.argv[1])
limit = int(sys.argv[2]) if len(sys.argv) > 2 else 500
expected = array.array("H")
tail = heard = 0
bad, losses, saved_losses, rows = 0, [], [], [l.split() for l in (out / "kills.txt").read_text().splitlines()]
seen, late, early = set(), 0, 0
for row in rows:
    if len(row) == 2:  # killed before the recorder made a folder
        print("NO FOLDER YET", *row); late += 1; continue
    name, killed, mode, *_ = row
    d = out / "recordings" / name
    if name in seen:  # the newest folder was still the one before: the system had not started this recording yet
        print("STARTED AFTER THE KILL", name); late += 1; continue
    seen.add(name)
    if (d / "empty").exists() and (d / "journal.jsonl").exists():
        first = next((json.loads(l)["t"] for l in (d / "journal.jsonl").read_text().splitlines() if '"begin"' in l), None)
        if first and int(killed) - first < 100:  # nothing was there to save yet
            print("CUT", int(killed) - first, "ms after the first sound", name); early += 1; continue
    if d.is_dir() and [f.name for f in d.iterdir()] == ["empty"]:  # a folder, and not one line in the journal: it had not begun
        print("NOT BEGUN YET", name); late += 1; continue
    if not (d / "recording.json").exists():
        print("NOT OPENED", name, [f.name for f in d.iterdir()]); bad += 1; continue
    info = json.loads((d / "recording.json").read_text())
    data = array.array("H"); data.frombytes((d / info["file"]).read_bytes()[80:])
    frames = len(data) // info["channels"]
    while len(expected) < frames:
        expected.append(((len(expected) * 2654435761) >> 16) & 0xFFFF)
    # After a power cut the system may know the new length of a file whose last bytes never arrived. Those zeros count as lost.
    values = data[::info["channels"]]
    if mode == "recording" and values != expected[:frames]:
        good = next(i for i in range(frames) if values[i] != expected[i])
        if not any(data[good * info["channels"]:]):
            tail = max(tail, (frames - good) * 1000 / info["rate"])
            frames = good
            data = data[:good * info["channels"]]
    for c in range(info["channels"]):
        if data[c::info["channels"]] != expected[:frames]:
            print("WRONG SAMPLES", name); bad += 1; break
    events = [json.loads(l) for l in (d / "journal.jsonl").read_text().splitlines()]
    if mode == "full":  # nobody knows when the storage refused, so only the samples are checked
        print(f"{name}: {frames / info['rate']:.1f} s saved"); continue
    back = next((e["frames"] for e in events if e["e"] == "back"), 0)  # heard before the start
    heard += back > 0
    begin = next(e["t"] for e in events if e["e"] == "begin") - 20 - back * 1000 / info["rate"]
    end = next((e["t"] for e in events if e["e"] == "stop"), int(killed)) if mode == "saving" else int(killed)
    (saved_losses if mode == "saving" else losses).append(end - begin - frames * 1000 / info["rate"])
print(f"{len(rows)} kills, {heard} started from the past, {bad} bad files, longest tail of zeros {tail:.0f} ms" + (f", {late} not started yet, {early} cut at the first sound" if late or early else ""))
for label, l in (("while recording", losses), ("while saving", saved_losses)):
    if l: print(f"{label}: {len(l)}, lost ms: max {max(l):.0f}, average {sum(l) / len(l):.0f}")
sys.exit(1 if bad or late > len(rows) // 10 or max(losses + saved_losses) > limit else 0)
