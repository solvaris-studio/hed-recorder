# Security

Please do not open a public issue for a security problem. Use [Report a vulnerability](https://github.com/solvaris-studio/hed-recorder/security/advisories/new) instead: only the maintainers see it.

Say what an attacker could do, on which version and Android version, and how to repeat it. Do not attach real recordings.

Only the newest release gets fixes.

## What Hed protects, and what it does not

- Locked recordings are encrypted with AES-256-GCM. The key comes from the recovery code and is kept closed by the Android key store. The fingerprint is checked by the app and is not part of the key. Whoever controls the phone's system (root), after the phone was unlocked once, can get to the key, also when the app is closed.
- Recordings that are not locked are protected only by Android. Their second copy in `Recordings/Hed` can be read by other apps with permission to read audio.
- An encrypted backup can be opened only with its recovery key.
- The connection to the home computer accepts one certificate only, the one from the pairing code.
