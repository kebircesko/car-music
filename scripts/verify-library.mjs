// Real-library server test, never a claim of Android/head-unit testing.
// Usage: CAR_MUSIC_URL=https://... CAR_MUSIC_USER=admin CAR_MUSIC_PASSWORD=... npm run test:library -- /path/to/mp3
import {
  readdir,
  stat,
  mkdir,
  open,
  writeFile,
  readFile,
} from "node:fs/promises";
import { createReadStream } from "node:fs";
import { Readable } from "node:stream";
import { join, resolve, basename } from "node:path";
import { createHash, randomBytes } from "node:crypto";
import { execFileSync } from "node:child_process";
const directory = process.argv[2];
if (!directory || !process.env.CAR_MUSIC_URL || !process.env.CAR_MUSIC_PASSWORD)
  throw Error(
    "Supply MP3 directory, CAR_MUSIC_URL and CAR_MUSIC_PASSWORD. This uploads your files to the configured server.",
  );
const base = process.env.CAR_MUSIC_URL.replace(/\/$/, "");
const files = (await readdir(directory))
  .filter((f) => f.toLowerCase().endsWith(".mp3"))
  .sort()
  .map((f) => resolve(directory, f));
if (files.length < 100)
  throw Error(`At least 100 MP3 songs are required; found ${files.length}.`);
async function sha(path) {
  const hash = createHash("sha256");
  for await (const chunk of createReadStream(path)) hash.update(chunk);
  return hash.digest("hex");
}
const hashes = new Set();
for (const path of files) {
  execFileSync(
    "ffmpeg",
    ["-v", "error", "-xerror", "-i", path, "-f", "null", "-"],
    { stdio: ["ignore", "ignore", "pipe"] },
  );
  hashes.add(await sha(path));
}
if (hashes.size < 100)
  throw Error(
    "Need at least 100 distinct real MP3 files, not duplicate copies.",
  );
const login = await fetch(base + "/api/auth/login", {
  method: "POST",
  headers: { "Content-Type": "application/json" },
  body: JSON.stringify({
    username: process.env.CAR_MUSIC_USER ?? "admin",
    password: process.env.CAR_MUSIC_PASSWORD,
  }),
});
if (!login.ok) throw Error(`Login HTTP ${login.status}`);
let tokens = await login.json();
async function authorized(path, options = {}) {
  const headers = {
    ...options.headers,
    Authorization: `Bearer ${tokens.accessToken}`,
  };
  let response = await fetch(base + path, { ...options, headers });
  if (response.status === 401) {
    const refreshed = await fetch(base + "/api/auth/refresh", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ refreshToken: tokens.refreshToken }),
    });
    if (!refreshed.ok) throw Error("Session expired");
    tokens = await refreshed.json();
    headers.Authorization = `Bearer ${tokens.accessToken}`;
    if (options.body) throw Error("Re-run upload after token refresh");
    response = await fetch(base + path, { ...options, headers });
  }
  return response;
}
const boundary = "car-music-" + randomBytes(20).toString("hex");
async function* multipart() {
  for (const path of files) {
    yield Buffer.from(
      `--${boundary}\r\nContent-Disposition: form-data; name="files"; filename="${basename(path).replace(/["\r\n]/g, "_")}"\r\nContent-Type: audio/mpeg\r\n\r\n`,
    );
    yield* createReadStream(path);
    yield Buffer.from("\r\n");
  }
  yield Buffer.from(`--${boundary}--\r\n`);
}
console.log(
  `Uploading ${files.length} validated user MP3 files in one streaming request…`,
);
const uploaded = await authorized("/api/songs/upload", {
  method: "POST",
  headers: { "Content-Type": `multipart/form-data; boundary=${boundary}` },
  body: Readable.from(multipart()),
  duplex: "half",
});
const result = await uploaded.json();
if (!uploaded.ok || result.rejected.length) throw Error(JSON.stringify(result));
const manifestResponse = await authorized("/api/sync/manifest");
const manifest = await manifestResponse.json();
const library = manifest.songs.filter((s) => hashes.has(s.sha256));
if (library.length < 100)
  throw Error("Manifest contains fewer than 100 supplied songs");
const local = resolve("storage", "verification-downloads");
await mkdir(local, { recursive: true });
let downloadRequests = 0,
  resumed = false;
for (const song of library) {
  const final = join(local, song.sha256 + ".mp3"),
    partial = final + ".part";
  try {
    if (
      (await stat(final)).size === song.size &&
      (await sha(final)) === song.sha256
    )
      continue;
  } catch {}
  if (!resumed) {
    const response = await authorized(song.downloadEndpoint);
    downloadRequests++;
    if (!response.ok) throw Error(`Download HTTP ${response.status}`);
    const reader = response.body.getReader();
    const file = await open(partial, "w");
    let count = 0;
    const stopAt = Math.max(1, Math.floor(song.size / 2));
    try {
      while (count < stopAt) {
        const { done, value } = await reader.read();
        if (done) break;
        const chunk = value.subarray(0, Math.min(value.length, stopAt - count));
        await file.write(chunk);
        count += chunk.length;
      }
    } finally {
      await file.sync();
      await file.close();
      await reader.cancel();
    }
    resumed = true;
  }
  let offset = 0;
  try {
    offset = (await stat(partial)).size;
  } catch {}
  const headers = offset
    ? { Range: `bytes=${offset}-`, "If-Range": `"${song.sha256}"` }
    : {};
  const response = await authorized(song.downloadEndpoint, { headers });
  downloadRequests++;
  if (!response.ok) throw Error(`Download HTTP ${response.status}`);
  const append = response.status === 206;
  if (
    append &&
    response.headers.get("content-range") !==
      `bytes ${offset}-${song.size - 1}/${song.size}`
  )
    throw Error("Range mismatch");
  const file = await open(partial, append ? "a" : "w");
  try {
    for await (const chunk of response.body) await file.write(chunk);
    await file.sync();
  } finally {
    await file.close();
  }
  if (
    (await stat(partial)).size !== song.size ||
    (await sha(partial)) !== song.sha256
  )
    throw Error(`Integrity failed: ${song.id}`);
  const { rename } = await import("node:fs/promises");
  await rename(partial, final);
  execFileSync(
    "ffmpeg",
    ["-v", "error", "-xerror", "-i", final, "-f", "null", "-"],
    { stdio: ["ignore", "ignore", "pipe"] },
  );
  console.log(`Verified ${song.title}`);
}
let secondPassDownloads = 0;
for (const song of library) {
  const file = join(local, song.sha256 + ".mp3");
  if (
    (await stat(file)).size !== song.size ||
    (await sha(file)) !== song.sha256
  )
    secondPassDownloads++;
}
if (secondPassDownloads !== 0) throw Error("Incremental download regression");
const report = {
  testedAt: new Date().toISOString(),
  source:
    process.env.CAR_MUSIC_FIXTURE_TEST === "1"
      ? "generated synthetic fixtures"
      : "user-supplied directory",
  songCount: library.length,
  totalBytes: library.reduce((n, s) => n + s.size, 0),
  downloadRequests,
  interruptedDownloadRecovered: resumed,
  secondPassDownloads,
  fullAudioDecode: true,
  androidDeviceTested: false,
};
await writeFile(join(local, "report.json"), JSON.stringify(report, null, 2));
console.log(report);
console.log(
  "Server/file workflow passed. Android real-device acceptance is still required.",
);
