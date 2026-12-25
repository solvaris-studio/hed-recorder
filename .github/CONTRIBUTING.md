# Contributing

Thank you. The most useful thing right now is a clear bug report: what you did, what happened, the phone and the Android version. Never attach a real recording or transcript.

Before a large change, open an issue first. When two goals collide, this is the order: never lose a recording, quick everyday use, privacy, design, more features.

- Crash recovery, automatic saving and retries are not removed or weakened.
- Nothing connects to the network outside of `features/transcribe/.../Gate.kt`.
- What was recorded never goes to a log.
- Every text on the screen is in both `values/strings.xml` (English, also what every other language gets) and `values-iw/strings.xml` (Hebrew).

Run the tests before you send a change:

```
./gradlew testDebugUnitTest lintDebug
```

After a change in `core/audio`, also run `scripts/kill-test.sh`, `scripts/power-test.sh` and `scripts/fault-test.sh` on an emulator. They fill and restart the device, so never on a real phone. They need `ANDROID_HOME`, `python` and the debug build on the emulator, and the first lines of each script say what to write after its name. `power-test.sh` runs only on Windows, in Git Bash.

Contributions are accepted under the Apache License 2.0.
