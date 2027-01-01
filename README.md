# AdbRelay

Tiny Android foreground-service TCP relay for wireless ADB over Tailscale.

MIUI kills Termux relay processes in background. AdbRelay runs as a
foreground service (dataSync) with a persistent notification instead.

- Binds TCP 15000-45000 on 0.0.0.0 (NIO selector, single thread, skips failures)
- Forwards each connection to the same port on the phone Wi-Fi IP
  (auto-detected wlan0, fallback 127.0.0.1)
- Single Start/Stop toggle button, shows bound count + Wi-Fi IP
- In-app log with crash capture: Export log / Copy log buttons
- Check update on open + manual button (notify only, you install)
- Report Issues button opens the GitHub bug form with version + device prefilled

## Download

Rolling dev prerelease:
<https://github.com/xi-mobiles/adb-relay/releases/download/dev/AdbRelay-dev.apk>
(+ `AdbRelay-dev.apk.sha256`, `update.json` in the same release)

Obtainium: add app from URL
`https://github.com/xi-mobiles/adb-relay`, track the `dev` prerelease,
APK filter `AdbRelay-dev.apk`.

## Signing / install conflict

Every dev build is signed with one stable key, cert SHA-256
`8E:FA:04:36:5F:AC:BB:2E:FB:0E:CD:AD:74:0C:B7:21:10:3B:74:65:D2:05:F6:9B:C4:48:F4:6B:B3:B5:2A:43`.
CI fails instead of shipping a debug-signed APK if the signing secret
is missing, and verifies the cert before publishing.

Early builds (before stable signing) were debug-signed with a random
CI key. If you installed one of those, uninstall it **once**, then
install the current dev APK; every update after that installs over.

## Use

Install dev APK, tap Start, keep Tailscale split tunneling OFF,
then pair/connect wireless debugging through the phone tailnet IP.

Java only, no external dependencies. MIT.
