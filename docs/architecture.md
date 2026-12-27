# Architecture and API

## Storage and identity

MP3 bytes are streamed to filesystem staging on authenticated uploads. Music metadata validates MPEG Layer 3 input; SHA-256 deduplicates the library. Stored filenames are random UUIDs, never user-controlled paths. User titles retain UTF-8, including Albanian characters. SQLite uses WAL, foreign keys and transactions for song, manifest-version and playlist changes. Binary upload publishes the file before recording it in the database; a failed database insert removes the newly committed MP3. Startup removes upload staging files older than 24 hours. A power loss between file publication and DB insert can leave an unpublished orphan; it is never publicly served.

The configured `STORAGE_DIR` contains `library.sqlite`, `music/`, `tmp/`. The SQLite DB stores filenames, not blobs. Deleting songs is a soft delete; retained backend binaries are available for restoring identical uploads. Active storage totals exclude tombstones. Actual disk usage can therefore exceed the dashboard's active library size. Backup the complete storage directory.

`MusicStorage` is an explicit private binary-storage boundary. `LocalStorage` is implemented. Cloud implementations must supply durable commit, size and authenticated range streaming; `STORAGE_DRIVER` fails closed for unimplemented drivers rather than pretending a cloud service is connected. SQLite metadata remains independent of the binary driver.

## Android

`CarMusicApp` initializes Room, settings, the authenticated HTTP client and WorkManager. `MusicViewModel` exposes lifecycle-aware StateFlows to Compose and controls a `MediaController`. `PlaybackService` owns ExoPlayer and MediaSession, with automatic audio focus and audio-becoming-noisy handling. Only local file URIs are queued; connectivity and authentication are irrelevant to downloaded playback. Position and queue are saved periodically, at playback events and clean shutdown. Unexpected power loss may lose the latest few seconds of position, but songs remain persistent.

Room holds remote metadata, local path and local checksum separately, along with favorites, remote-removal state and per-song download progress. Synced playlists are read-only on the device; local playlists are editable independently. The UI uses lazy lists; MP3s are not loaded into RAM. Album art is bounded on the server and decoded at reduced resolution in Compose.

`SyncWorker` serializes periodic and manual sync jobs through a process mutex. It fetches an ETag manifest, applies remote metadata and playlists transactionally, then processes up to two concurrent downloads. The whole pending batch is checked against free storage plus a reserve. `.part` files are keyed by ID/checksum, preventing a changed file from being resumed against old bytes. A completed content-addressed MP3 can repair Room after a crash between rename and DB commit.

`DownloadEngine` is ordinary Kotlin/JVM code shared with HTTP interruption unit tests. It validates range offsets, total length, SHA-256 and an injected audio validator before atomic same-filesystem rename. If a server ignores Range, the partial file is overwritten. Invalid hashes/ranges discard unsafe parts. Network interruptions retain valid partial bytes. Explicit pause is persisted; reboot does not override pause. Background scheduling is subject to Android/head-unit restrictions and requires the unit to be powered on.

Tokens are encrypted with AES-GCM and an Android Keystore key in private SharedPreferences; backup is disabled. Base URL is user-configured. Release disallows cleartext traffic; debug permits local HTTP to facilitate hotspot development. Passwords are used for login and discarded by the UI, never stored on the device.

## API

All `/api` routes except login/refresh require `Authorization: Bearer ACCESS_TOKEN`.

| Method | Route | Contract |
|---|---|---|
| POST | `/api/auth/login` | `{username,password}` → access token + refresh token |
| POST | `/api/auth/refresh` | `{refreshToken}` → rotated pair; previous refresh invalidated |
| GET | `/api/songs` | `q`, `limit=1..1000`, `offset`; returns `items,total,totalBytes,matched,version` |
| GET | `/api/songs/:id` | Public metadata for an active song |
| POST | `/api/songs/upload` | Multipart `files`, up to 1000 MP3; returns `uploaded,rejected,version` |
| PATCH | `/api/songs/:id` | Partial `{title,artist,album}` |
| DELETE | `/api/songs/:id` | Soft delete, increments manifest version |
| GET | `/api/songs/:id/download` | Private streaming audio; Range / If-Range / ETag |
| GET | `/api/songs/:id/artwork` | Private JPEG/PNG artwork if present |
| GET | `/api/sync/manifest` | Manifest and playlists, ETag / 304 |
| GET | `/api/sync/version` | `{version}` |
| GET | `/api/playlists` | Ordered playlist membership |
| POST | `/api/playlists` | `{name,songIds}` |
| PATCH | `/api/playlists/:id` | Partial name / complete ordered songIds |
| DELETE | `/api/playlists/:id` | Removes playlist and memberships |
| GET | `/health` | Non-sensitive liveness check |

Each song includes `id,title,artist,album,duration,size,sha256,version,updatedAt,downloadEndpoint,artworkEndpoint`. The manifest also includes `version,totalBytes,generatedAt,playlists`. Manifest version is global; song version changes only when that song changes. A metadata edit changes song version but leaves the checksum, so no audio redownload is necessary.

Login access tokens expire in 15 minutes; refresh tokens expire in 30 days. Refresh token hashes are stored in SQLite and rotate once. Clients serialize refresh to avoid reusing an invalidated token. Refresh requires logging in again after expiry. Previously downloaded music remains offline usable.

## Capacity

There is no 10/100-song code limit. The admin paginates its API reads until the full library is loaded. Android stores the complete compact manifest in Room and displays lists lazily. Uploaded binaries and downloads stream in bounded buffers. The initial 100-song tests exercise this data path; a real 500-song / 5 GB library still requires capacity and head-unit testing. Total upload duration, storage speed and available RAM depend on the laptop and unit. Do not assert measured performance for a device that was not tested.

## Official implementation references

- [Media3 background playback and MediaSessionService](https://developer.android.com/media/media3/session/background-playback)
- [WorkManager constraints, retry and periodic work](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work)
- [AGP 8.9 compatibility: Gradle 8.11.1 and SDK 35](https://developer.android.com/build/releases/agp-8-9-0-release-notes)
