# Real head-unit acceptance — 100 user MP3 songs

**Status: not performed.** The user currently plans to obtain MP3 files; no real songs or head unit are connected in this workspace. USB is unavailable. APK transfer uses the local Wi-Fi/hotspot page described in README. Record actual results here after performing the test, including device model, Android version, APK checksum/version, dates, song count/bytes and observed failures. Do not treat this checklist as completed work.

Only use real MP3 files provided by the user for this acceptance. Generated FFmpeg fixtures prove automated server behavior; they do not satisfy real-song/device acceptance. Keep evidence in a separate dated report. A failed item prevents the first version from being declared complete.

## Setup and transfer without USB

1. Record Android version from Settings → About device and available internal storage. This build requires Android 8.0+ and reserves 64 MB beyond planned audio size.
2. Build the debug APK and calculate `sha256sum apps/android/app/build/outputs/apk/debug/app-debug.apk`.
3. Connect the laptop and unit to the same Wi-Fi/hotspot, then use `npm run share:apk` to download/install the APK on the unit. Confirm laptop reachability. Some hotspots isolate clients.
4. Run the authenticated backend with `HOST=0.0.0.0`; enter the laptop's LAN IP and port 3000 in Android settings. A phone's Wi-Fi hotspot can be metered; allow metered downloads only if needed. Keep background playback audio volume appropriate for testing while parked.
5. Prepare at least 100 distinct MP3 files obtained/provided by the user. Include Albanian filenames, different bitrates/durations, artwork where available and at least one long song. Keep a checksum list of originals.

## Required checks

| Check | Procedure | Pass evidence |
|---|---|---|
| Bulk upload | Select all 100+ files in one admin upload | Accepted count ≥100; no unexpected rejections or duplicates |
| Manifest | Compare file hashes, metadata, duration, bytes | Count/bytes/hashes match originals |
| Initial sync | Login on head unit and wait for completed downloads | At least 100 ready; correct final bytes/progress |
| Two download lanes | Observe server logs/download screen | At most two simultaneous audio requests |
| Accurate progress | Compare known size totals and partially downloaded files | No >100%, consistent completed/remaining counts and storage usage |
| Interrupted connection | During a large file, disconnect hotspot for ≥1 minute, reconnect | Partial stays; automatic retry uses Range; correct final SHA |
| Power interruption | Power off normally during download, then power on | Pending files recover; no broken file is offered as ready |
| Explicit pause/resume | Pause midway, close/reopen app, resume | Pause persists; resume continues partial bytes |
| Additions | Upload at least five new files after first 100 are ready | Only new files download; original audio download count stays zero |
| Metadata-only change | Edit title/artist in admin and sync | Metadata updates; audio does not download again |
| Duplicate prevention | Upload the same song again under a new filename | No new song/file; no additional device download |
| Offline complete playback | Disconnect all networks, play all 100 songs from start to end | Every full song plays, no streaming or network dependency |
| Offline restart | Close app/reboot without network | All 100 remain available; last position restored; no unexpected autoplay |
| Search | Search by title and artist, including ë/ç | Correct songs, smooth list interactions |
| Playlists | Create server/local lists, add/remove songs, play while offline | Membership/order persists and correct queue plays |
| Favorites | Toggle, restart, filter favorites | Favorites persist |
| Shuffle and repeat | Shuffle queue; repeat one and all through track end | Correct modes, no skipped/duplicated queue entries beyond repeat |
| Background/media controls | Leave app screen, use notification controls/hardware buttons | Playback continues; supported controls work |
| Audio focus | Trigger another audio app/call/navigation interruption | Duck/pause/restore follows device Android audio-focus behavior |
| Seek/volume | Seek several times and use system volume | Correct position/duration and volume |
| Safe deletion | Delete server song and sync | Local copy retained/marked; deletion only after local confirmation |
| Low storage | Test insufficient free space without filling system completely | Clear error; existing playback unaffected; retry after space freed |
| Corruption | Use a deliberately invalid input; where feasible alter a test-local file | Server rejects fake input; bad downloads never finalize; playback errors surfaced |
| Capacity | Extend to 500+ songs / about 5 GB when available | Smooth scrolling, bounded RAM, correct totals, no repeated audio downloads |

To prove **full** offline playback, allow every song to finish; seeking near the end is only a quick smoke check. Background, reboot and audio focus require observation on the actual head unit. Without USB, use screenshots taken on the head unit and server logs; do not claim ADB measurements that were not collected. Test while parked.

## Completion gate

The first version is accepted only after upload → sync → interrupted recovery → additions → complete offline playback of 100 real user songs all pass on the real unit, together with playlists/search/shuffle/repeat/background controls. Record remaining device-specific issues explicitly. APK compilation alone is insufficient.
