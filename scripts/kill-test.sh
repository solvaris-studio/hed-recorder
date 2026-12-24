#!/usr/bin/env bash
# Kills the recorder process at random moments and checks that every sample written before the kill is still there.
# Usage: scripts/kill-test.sh <emulator port> <count> <output folder>. Emulators only. Needs the debug build installed.
set -u
export ADB_MDNS_AUTO_CONNECT=0 MSYS_NO_PATHCONV=1
port=$1 count=$2 out=$3 K=io.github.solvaris_studio.hed
adb="${ANDROID_HOME:-$LOCALAPPDATA/Android/Sdk}/platform-tools/adb"
a() { "$adb" -s "emulator-$port" "$@"; }
go() { a shell am start -n $K/app.hed.recorder.TestActivity --es action "$@" >/dev/null 2>&1; }
mkdir -p "$out"; : > "$out/kills.txt"
a shell pm grant $K android.permission.RECORD_AUDIO
a shell am force-stop $K
# Android 12 does not let the app's own user kill it from here, but its emulator image has root.
as="run-as $K"; dir=.
a shell su 0 id 2>/dev/null | grep -q uid=0 && as="su 0" && dir=/data/data/$K
# The first start after a boot or an installation can take many seconds in an emulator, and a kill before it ends tests nothing.
go START --es test_source pattern --es profile music --el notes_ms 40
heard=0
for _ in $(seq 1 60); do
  heard=$(a shell "run-as $K sh -c 'cat files/recordings/*/seg-* 2>/dev/null | wc -c'" | tr -d '\r'); [ "${heard:-0}" -gt 10000 ] && break; sleep 1
done
[ "${heard:-0}" -gt 10000 ] || { echo "no sound within a minute"; exit 1; }
go STOP; sleep 4
for i in $(seq 1 "$count"); do
  # Every third one starts from what was heard before it.
  [ $((i % 3)) = 0 ] && go READY --es test_source pattern --es profile music --ei back_seconds 30 && sleep "2.$((RANDOM % 9))"
  go START --es test_source pattern --es profile music --el notes_ms 40
  ms=$((1500 + RANDOM % 7000)); [ $((i % 10)) = 0 ] && ms=$((29000 + RANDOM % 4000))   # some cross a segment boundary
  sleep "$(printf '%d.%03d' $((ms / 1000)) $((ms % 1000)))"
  mode=recording
  if [ $((i % 5)) = 0 ]; then mode=saving; go STOP; sleep "0.0$((RANDOM % 90 + 10))"; fi
  a shell "$as sh -c 'd=\$(ls $dir/files/recordings | tail -1); p=\$(pidof $K:rec); t=\$(date +%s%3N); kill -9 \$p; echo \$d \$t'" | tr -d '\r' | sed "s/\$/ $mode/" >> "$out/kills.txt"
done
a shell am start -n $K/app.hed.recorder.MainActivity >/dev/null
for _ in $(seq 1 60); do
  sleep 1
  left=$(a shell "run-as $K sh -c 'cd files/recordings; for d in *; do [ -e \$d/recording.json ] || [ -e \$d/empty ] || echo \$d; ls \$d | grep -q seg- && echo \$d; done'" | tr -d '\r' | wc -l)
  [ "$left" = 0 ] && break
done
echo "not finished: $left"
a exec-out "run-as $K tar -C files -cf - recordings" > "$out/all.tar"
(cd "$out" && tar -xf all.tar)
python "$(dirname "$0")/kill_check.py" "$out"
