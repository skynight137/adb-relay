# AdbRelay

Tiny Android foreground-service TCP relay for wireless ADB over Tailscale.

MIUI kills Termux relay processes in background. AdbRelay runs as a
foreground service (dataSync) with a persistent notification instead.

- Binds TCP 15000-45000 on 0.0.0.0 (NIO selector, single thread, skips failures)
- Forwards each connection to the same port on the phone Wi-Fi IP
  (auto-detected wlan0, fallback 127.0.0.1)
- Start/Stop button, shows bound count + Wi-Fi IP

Use: install dev APK, tap Start, keep Tailscale split tunneling OFF,
then pair/connect wireless debugging through the phone tailnet IP.

Java only, no external dependencies. MIT.
