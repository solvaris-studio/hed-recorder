#!/usr/bin/env bash
# Cuts the power: ends the emulator process in the middle of a recording, boots again and checks what survived.
# Usage: scripts/power-test.sh <emulator port> <avd> <count> <output folder>. The emulator must not be running. Needs the debug build installed in it.
set -u
export ADB_MDNS_AUTO_CONNECT=0
port=$1 avd=$2 count=$3 out=$4 K=io.github.solvaris_studio.hed
sdk="${ANDROID_HOME:-$LOCALAPPDATA/Android/Sdk}"
a() { "$sdk/platform-tools/adb" -s "emulator-$port" "$@"; }
boot() {
  "$sdk/emulator/emulator" -avd "$avd" -port "$port" -no-window -no-snapshot -no-boot-anim -gpu host > "$out/emulator.txt" 2>&1 &
  for _ in $(seq 1 90); do [ "$(a shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && return; sleep 1; done
  echo "did not boot"; exit 1
}
emulator_pid() { # only the process that serves this port
  powershell.exe -NoProfile -Command "(Get-CimInstance Win32_Process -Filter \"Name like 'qemu-system%'\" | Where-Object { \$_.CommandLine -match '-avd $avd .*-port $port( |\$)' }).ProcessId" | tr -d '\r'
}
begun_so_far() { a shell "run-as $K sh -c 'grep -l begin files/recordings/*/journal.jsonl 2>/dev/null | wc -l'" 2>/dev/null | tr -d '\r'; }
mkdir -p "$out"; : > "$out/kills.txt"
boot
before=$(begun_so_far) # recordings that are already on this device
[[ "$before" =~ ^[0-9]+$ ]] || { echo "cannot read the recordings: is the debug build installed?"; exit 1; }
for i in $(seq 1 "$count"); do
  sleep 15
  # Android writes a permission down only after a while, so a cut may take it away.
  a shell pm grant $K android.permission.RECORD_AUDIO
  begin() { a shell am start -n $K/app.hed.recorder.TestActivity --es action START --es test_source pattern --es profile music --el notes_ms 40 >/dev/null 2>&1; }
  begin
  # Right after a boot the system may take its time. The cut has to come while sound is being saved, so wait for the first of it.
  begun= asked=$(date +%s%3N)
  for n in $(seq 1 240); do
    [ "$(begun_so_far)" = "$((before + i))" ] && { begun=1; break; }
    # An emulator that has just booted may be so busy that Android gives up on the app before it runs. That is said, and tried once more.
    [ $n = 120 ] && { echo "no sound yet, started again"; begin; }
    sleep 0.25
  done
  [ -n "$begun" ] || { echo "no sound a minute after the start"; exit 1; }
  echo "sound $(($(date +%s%3N) - asked)) ms after the command"
  sleep $((1 + RANDOM % 8)).$((RANDOM % 10))
  pid=$(emulator_pid)
  [[ "$pid" =~ ^[0-9]+$ ]] || { echo "no single emulator process on port $port"; exit 1; }
  # The clock inside stops with the power, so the moment of the cut is the last reading plus the time the cut took. A little too late, never too early.
  last=$(a shell "run-as $K sh -c 'echo \$(ls files/recordings | tail -1) \$(date +%s%3N)'" | tr -d '\r'); t0=$(date +%s%3N)
  MSYS_NO_PATHCONV=1 taskkill /F /PID "$pid" >/dev/null || { echo "could not cut the power (process $pid)"; exit 1; }
  t1=$(date +%s%3N)
  echo "${last% *} $((${last#* } + t1 - t0)) recording" >> "$out/kills.txt"
  while a get-state >/dev/null 2>&1; do sleep 0.2; done
  boot
done
# Right after the boot Android may not know the app's screens yet, so ask until it opens.
opened=
for _ in $(seq 1 20); do a shell am start -W -n $K/app.hed.recorder.MainActivity 2>&1 | grep -q 'Status: ok' && { opened=1; break; }; sleep 1; done
[ -n "$opened" ] || { echo "the app did not open after the boot"; exit 1; }
sleep 15
a exec-out "run-as $K tar -C files -cf - recordings" > "$out/all.tar"
(cd "$out" && tar -xf all.tar)
python "$(dirname "$0")/kill_check.py" "$out" 2000
