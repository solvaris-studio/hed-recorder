#!/usr/bin/env bash
# Full disk, storage that fails suddenly, and a permission taken away, all in the middle of a recording.
# Usage: scripts/fault-test.sh <emulator port> <output folder>. Emulators only. Needs the debug build installed.
set -u
export ADB_MDNS_AUTO_CONNECT=0 MSYS_NO_PATHCONV=1
port=$1 out=$2 K=io.github.solvaris_studio.hed
adb="${ANDROID_HOME:-$LOCALAPPDATA/Android/Sdk}/platform-tools/adb"
a() { "$adb" -s "emulator-$port" "$@"; }
rec() { a shell am start -n $K/app.hed.recorder.TestActivity --es action START --es test_source pattern --es profile music --el notes_ms 40 >/dev/null 2>&1; }
last() { a shell "run-as $K ls files/recordings" | tr -d '\r' | tail -1; }
mark() { echo "$(last) $(a shell date +%s%3N | tr -d '\r') recording"; }
files() { a shell "run-as $K ls files/recordings/$1" | tr -d '\r' | tr '\n' ' '; echo; }
free_mb() { a shell df -k /data/local/tmp | awk 'NR==2 {print int($4 / 1024)}'; }
fill() { a shell "fallocate -l $(( ($(free_mb) - $1) * 1048576 )) /data/local/tmp/hed-filler$2"; }
clean() { a shell "rm -f /data/local/tmp/hed-filler*"; }
trap clean EXIT
mkdir -p "$out"; : > "$out/kills.txt"
a shell am force-stop $K; clean
a shell pm grant $K android.permission.RECORD_AUDIO; a shell pm grant $K android.permission.POST_NOTIFICATIONS 2>/dev/null  # without it the warning is not shown

echo "1. space runs out slowly"
fill 96 1
# Android answers a full disk by clearing caches, which gives space back. Take it again until it stays taken.
for i in 2 3 4 5; do sleep 4; [ "$(free_mb)" -gt 98 ] && fill 96 $i; done
echo "   free: $(free_mb) MB"; before=$(last); rec; sleep 2; d=$(last)
[ "$d" != "$before" ] || { echo "   no recording started, so nothing was tried: more room is needed"; exit 1; }
for _ in $(seq 1 150); do sleep 1; a shell "run-as $K cat files/recordings/$d/journal.jsonl" | grep -q '"stop"' && break; done
a shell "run-as $K cat files/recordings/$d/journal.jsonl" | tail -1; sleep 3; echo "   free at the end: $(free_mb) MB"; files "$d"
echo "$d $(a shell "run-as $K cat files/recordings/$d/journal.jsonl" | tail -1 | grep -oE '"t":[0-9]+' | cut -d: -f2) recording" >> "$out/kills.txt"
echo "   a new recording now:"; rec; sleep 2; a shell dumpsys notification --noredact | grep -A25 "pkg=$K" | grep -E 'android.title=|android.text=' | tail -2
clean

echo "2. storage fails at once"
rec; sleep 5; d=$(last); fill 0 1; a shell "dd if=/dev/zero of=/data/local/tmp/hed-filler2 bs=4096 2>/dev/null"
for _ in $(seq 1 20); do sleep 1; a shell "run-as $K cat files/recordings/$d/journal.jsonl" | grep -q '"stop"' && break; [ -z "$(a shell pidof $K:rec)" ] && break; done
echo "   free: $(free_mb) MB, recorder: $(a shell pidof $K:rec | tr -d '\r')"; files "$d"; echo "$d - full" >> "$out/kills.txt"
clean; a shell am force-stop $K

echo "3. permission taken away"
rec; sleep 5; mark >> "$out/kills.txt"; a shell pm revoke $K android.permission.RECORD_AUDIO; sleep 2
echo "   recorder: $(a shell pidof $K:rec | tr -d '\r')"
a shell am start -n $K/app.hed.recorder.MainActivity >/dev/null; sleep 6; a shell pm grant $K android.permission.RECORD_AUDIO
a exec-out "run-as $K tar -C files -cf - recordings" > "$out/all.tar"; (cd "$out" && tar -xf all.tar)
python "$(dirname "$0")/kill_check.py" "$out"
