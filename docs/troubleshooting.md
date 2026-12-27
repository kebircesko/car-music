# Troubleshooting

## APK installation

- “App not installed”: check Android version (minimum 8.0), free space, file completeness and signing-key mismatch with a previously installed APK. Do not uninstall casually: it erases private downloaded songs.
- Enable install from the browser/file manager only when Android requests it during APK installation. No USB required.
- Debug permits HTTP on the local hotspot. Release requires valid HTTPS and a private release signature.
- The system may stop background work on car units. Allow background activity for Car Music in the unit's app/battery settings if needed. WorkManager cannot run with the unit powered off.

## Wi-Fi/hotspot

- Laptop and head unit must share the same network and be able to communicate. A phone hotspot may isolate clients; try a laptop hotspot/router if this happens.
- Use the laptop's displayed IP, not `localhost`, in the unit's browser or settings.
- Port 8080 is APK transfer; port 3000 is the backend; port 5173 is the admin panel. For the admin panel, keep both `npm run dev:admin` and `npm run dev:server` running, then open `http://LAPTOP_IP:5173` from the head unit.
- For Android sync, backend `.env` needs `HOST=0.0.0.0`; default 127.0.0.1 is intentionally laptop-only.
- Some Wi-Fi hotspots are marked metered. “Wi-Fi only” here means Android's **unmetered** network constraint; enable metered downloads in app settings for such a hotspot.
- Check UFW with `sudo ufw status`. If active, allow just the trusted network, using your actual subnet:

```bash
sudo ufw allow from YOUR_LAN_SUBNET to any port 3000 proto tcp
sudo ufw allow from YOUR_LAN_SUBNET to any port 8080 proto tcp
sudo ufw allow from YOUR_LAN_SUBNET to any port 5173 proto tcp
```

Do not substitute a broad internet-wide allow rule. Remove temporary APK-transfer access when done. Project scripts do not change the firewall automatically.

## Download failures

- Credential error: log in again. Refresh sessions expire after 30 days; offline playback remains available.
- Low storage: the worker checks the remaining entire batch plus 64 MB. Free space, then retry. Partial files count as occupied storage.
- HTTP 413: file/count/proxy upload limits. Increase backend `MAX_FILE_MB` or proxy limits appropriately, not blindly.
- Corrupt file: upload validation rejects non-MP3s; failed SHA-256 or audio metadata validation leaves no finalized new playable file. Retry after fixing the source/server.
- Interrupted download: partial file remains; retry after network restoration or use “Vazhdo”. If the server cannot provide matching ranges, it restarts that file safely.
- Server cannot be found: laptop powered off, wrong IP, bind address, isolated hotspot or firewall. Server IP may change when reconnecting to a hotspot; update app settings and log in.
- Large uploads remain at 100%: browser transfer finished but the server is still parsing, hashing and committing all files. Wait for the accepted/rejected result.

## Storage lifecycle

Songs live in application-specific internal files; no broad storage permission or USB is needed. App close/reboot preserves them. **Uninstall / Clear app data erases them.** Admin deletion preserves Android copies until explicit confirmation. Server soft-delete retains binary storage; active totals exclude deleted files. The verification script creates separate laptop copies under `storage/verification-downloads`.

## Build

- Use SDK 35, build-tools 35.0.0, Gradle Wrapper 8.11.1, Java 17/21 and the committed npm lockfile.
- First Android build can take several minutes while downloading dependencies; inspect `.tooling/android-build.log` if invoked with redirection.
- Failed download to Maven/Google: verify internet/proxy access, retry the same build; do not invent success from partial outputs.
- Signed release requires a keystore and all four signing environment variables; otherwise the output is unsigned.
- If no controllable browser/device is available, automated builds/API tests can still run, but visual/head-unit acceptance must be reported as pending.
