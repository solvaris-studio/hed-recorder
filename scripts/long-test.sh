#!/usr/bin/env bash
# One long recording from the microphone, screen off, on battery, in deep idle. Logs length against the clock, and memory.
# Usage: scripts/long-test.sh <emulator port> <minutes> <minutes between readings>. Emulators only. Needs the debug build installed.
set -u
export ADB_MDNS_AUTO_CONNECT=0 MSYS_NO_PATHCONV=1
port=$1 minutes=$2 every=$3 K=io.github.solvaris_studio.hed
adb="${ANDROID_HOME:-$LOCALAPPDATA/Android/Sdk}/platform-tools/adb"
a() { "$adb" -s "emulator-$port" "$@"; }
a shell am start -n $K/app.hed.recorder.TestActivity --es action START --es profile meeting >/dev/null 2>&1; sleep 3
d=$(a shell "run-as $K ls files/recordings" | tr -d '\r' | tail -1)
begin=$(a shell "run-as $K cat files/recordings/$d/journal.jsonl" | grep '"begin"' | grep -oE '"t":[0-9]+' | cut -d: -f2)
a shell input keyevent HOME; a shell dumpsys battery unplug; a shell input keyevent SLEEP; sleep 2; a shell dumpsys deviceidle force-idle | tail -1
read_now() {
  local r; r=$(a shell "run-as $K sh -c 'cd files/recordings/$d; date +%s%3N; cat seg-*.pcm | wc -c'" | tr -d '\r' | tr '\n' ' '); set -- $r
  local pid; pid=$(a shell pidof $K:rec | tr -d '\r')
  echo "$(( ($1 - begin) / 60000 )) min: clock $(( $1 - begin )) ms, audio $(( $2 / 96 )) ms, pid $pid, memory $(a shell dumpsys meminfo "$pid" | awk '/TOTAL PSS/ {print $3}') KB, $(a shell "run-as $K ls /proc/$pid/fd" | wc -l) files, $(a shell "run-as $K ls /proc/$pid/task" | wc -l) threads"
}
sleep 20; read_now
for _ in $(seq 1 $((minutes / every))); do sleep $((every * 60)); read_now; done
a shell am start -n $K/app.hed.recorder.TestActivity --es action STOP >/dev/null 2>&1
for _ in $(seq 1 3600); do sleep 2; a shell "run-as $K ls files/recordings/$d/recording.json" 2>/dev/null | grep -q json && break; done
a shell dumpsys battery reset; a shell dumpsys deviceidle unforce >/dev/null
a shell "run-as $K cat files/recordings/$d/journal.jsonl" | tail -20
a shell "run-as $K cat files/recordings/$d/recording.json" | grep -oE '"(frames|bytes|recovered)":[a-z0-9]+'
