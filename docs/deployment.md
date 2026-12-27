# Deployment and security

## Local personal setup

Run the laptop server with `HOST=0.0.0.0` only on your trusted LAN if the unit must reach it. Music and artwork always require bearer authentication. The APK-sharing script exposes only one APK and its installation page, not the workspace or music directory. Stop it after use. HTTP debug sends credentials/tokens in cleartext within the LAN; production must use HTTPS. The signed release manifest blocks cleartext connections.

## Production

Use a dedicated unprivileged Linux account, persistent private storage and a reverse proxy with a valid TLS certificate. Do not deploy `.env`, keystores or `storage/music` as public web assets. Backups must include the database and binaries consistently; stop writes while copying or use SQLite's backup API. Keep JWT/refresh secrets stable across restarts and backed up securely. Rotating them deliberately logs out clients, but does not remove offline music.

Build `npm ci && npm run build`. The web build is `apps/admin/dist`; server build entry is `apps/server/dist/apps/server/src/index.js`. Point the backend `.env` storage path to an absolute durable path in production.

Example `.env` values (replace domains and paths; secrets are never examples):

```
HOST=127.0.0.1
PORT=3000
ADMIN_ORIGIN=https://music.example.com
STORAGE_DIR=/srv/car-music-private
STORAGE_DRIVER=local
TRUST_PROXY=1
```

`TRUST_PROXY=1` assumes exactly one trusted reverse proxy and no public access to port 3000. Restrict that port to loopback. Configure upload limits intentionally; 100 songs can easily exceed default proxy body limits.

Example Nginx HTTPS server block; obtain a certificate for your own domain before enabling it:

```nginx
server {
    listen 443 ssl;
    server_name music.example.com;
    ssl_certificate /etc/letsencrypt/live/music.example.com/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/music.example.com/privkey.pem;
    root /srv/car-music/apps/admin/dist;
    client_max_body_size 10g;
    client_body_timeout 600s;

    location /api/ {
        proxy_pass http://127.0.0.1:3000;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_set_header X-Forwarded-For $remote_addr;
        proxy_request_buffering off;
        proxy_buffering off;
        proxy_read_timeout 1800s;
        proxy_send_timeout 1800s;
    }
    location / { try_files $uri $uri/ /index.html; }
}
```

Add your normal port-80-to-HTTPS redirect. Do not add a `/music` alias: it would bypass authentication. The reverse proxy preserves Range/If-Range headers and the backend streams private files. Avoid shared caching of authenticated API responses. Production deployment itself has not been performed by this project build.

Example systemd service after arranging correct ownership and `.env` permissions:

```ini
[Unit]
Description=Car Music private API
After=network.target

[Service]
Type=simple
User=car-music
WorkingDirectory=/srv/car-music/apps/server
ExecStart=/usr/bin/node --env-file=.env dist/apps/server/src/index.js
Restart=on-failure
NoNewPrivileges=true
PrivateTmp=true
ProtectSystem=strict
ReadWritePaths=/srv/car-music-private

[Install]
WantedBy=multi-user.target
```

Install/configure services yourself according to your host layout; the project does not mutate system services or expose an internet deployment automatically.

## Authentication and validation

- Password stored as salted scrypt hash, timing-safe verification.
- Independently generated JWT and refresh secrets, explicit token type/issuer/audience/subject checks.
- Login/refresh rate limits. Refresh tokens stored only as hashes, rotated transactionally and expire.
- Android tokens encrypted with Keystore-backed AES-GCM; app backup disabled.
- Admin tokens held in sessionStorage; protect production site against script injection and keep dependencies updated.
- Uploaded extension and actual MPEG Layer 3 metadata/container are validated; fake/unsupported content rejected. Audio cannot be guaranteed decodable on every head unit until tested there.
- File upload is disk-backed with per-file and file-count limits. Deployment quotas/free-space monitoring remain host responsibilities.
- SQL uses bound parameters, storage keys are generated UUIDs, errors return safe messages.
- Logs omit passwords, authorization headers and bodies. Log access itself must be restricted on production.
- Soft-deleted backend files are retained intentionally; storage usage and retention policy should be monitored. No automatic destructive purge is included.
