import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { mkdtemp, readFile, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { execFileSync } from "node:child_process";
import { randomUUID } from "node:crypto";
import request from "supertest";
import { ZipFile } from "yazl";
import { createApp } from "../src/app.js";
import { hashPassword } from "../src/auth.js";
import { analyzeLoudness, normalizationGain } from "../src/loudness.js";
process.env.NODE_ENV = "test";
let root: string,
  source: Awaited<ReturnType<typeof createApp>>,
  destination: Awaited<ReturnType<typeof createApp>>,
  token: string,
  targetToken: string;
let audio: Buffer,
  otherAudio: Buffer,
  ids: string[],
  listId: string,
  backup: Buffer;
const auth = () => ({ Authorization: `Bearer ${token}` }),
  targetAuth = () => ({ Authorization: `Bearer ${targetToken}` });
const png = Buffer.from(
  "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+j4i8AAAAASUVORK5CYII=",
  "base64",
);
const binary = (
  res: any,
  done: (error: Error | null, body?: Buffer) => void,
) => {
  const chunks: Buffer[] = [];
  res.on("data", (part: Buffer) => chunks.push(Buffer.from(part)));
  res.on("end", () => done(null, Buffer.concat(chunks)));
  res.on("error", done);
};
async function zip(entries: Record<string, Buffer>) {
  const file = new ZipFile(),
    chunks: Buffer[] = [];
  const output = new Promise<Buffer>((yes, no) => {
    file.outputStream.on("data", (c) => chunks.push(c));
    file.outputStream.on("end", () => yes(Buffer.concat(chunks)));
    file.on("error", no);
  });
  for (const [name, bytes] of Object.entries(entries))
    file.addBuffer(bytes, name);
  file.end();
  return output;
}
before(async () => {
  root = await mkdtemp(join(tmpdir(), "car-music-features-"));
  for (let i = 0; i < 2; i++)
    execFileSync("ffmpeg", [
      "-v",
      "error",
      "-f",
      "lavfi",
      "-i",
      `sine=frequency=${440 + i * 100}:duration=2`,
      "-af",
      "volume=0.2",
      "-c:a",
      "libmp3lame",
      "-metadata",
      `title=Track ${i}`,
      join(root, `${i}.mp3`),
    ]);
  audio = await readFile(join(root, "0.mp3"));
  otherAudio = await readFile(join(root, "1.mp3"));
  const config = {
    user: "admin",
    passwordHash: hashPassword("feature-test-password"),
    jwtSecret: "x".repeat(64),
    refreshSecret: "y".repeat(64),
    origin: "http://localhost:5173",
    analyzeLoudness: false,
  };
  source = await createApp({ ...config, storageDir: join(root, "source") });
  destination = await createApp({
    ...config,
    storageDir: join(root, "destination"),
  });
  token = (
    await request(source.app)
      .post("/api/auth/login")
      .send({ username: "admin", password: "feature-test-password" })
  ).body.accessToken;
  targetToken = (
    await request(destination.app)
      .post("/api/auth/login")
      .send({ username: "admin", password: "feature-test-password" })
  ).body.accessToken;
  const upload = await request(source.app)
    .post("/api/songs/upload")
    .set(auth())
    .attach("files", audio, "first.mp3")
    .attach("files", otherAudio, "second.mp3")
    .expect(201);
  ids = upload.body.uploaded.map((v: any) => v.song.id);
  listId = (
    await request(source.app)
      .post("/api/playlists")
      .set(auth())
      .send({ name: "Drive", songIds: [ids[1]] })
      .expect(201)
  ).body.id;
});
after(async () => {
  source?.db.close();
  destination?.db.close();
  await rm(root, { recursive: true, force: true });
});
test("bulk changes are atomic and preserve MP3 checksums; playlist addition/removal", async () => {
  const before = (
    await request(source.app).get("/api/sync/manifest").set(auth())
  ).body;
  await request(source.app)
    .patch("/api/songs/bulk")
    .set(auth())
    .send({ songIds: [ids[0], randomUUID()], artist: "Wrong" })
    .expect(400);
  assert.equal(
    (await request(source.app).get("/api/sync/version").set(auth())).body
      .version,
    before.version,
  );
  await request(source.app)
    .patch("/api/songs/bulk")
    .set(auth())
    .send({
      songIds: ids,
      artist: "New artist",
      album: "Road",
      playlistIds: [listId],
      playlistMode: "add",
    })
    .expect(200);
  const after = (
    await request(source.app).get("/api/sync/manifest").set(auth())
  ).body;
  assert.ok(
    after.songs.every(
      (s: any) => s.artist === "New artist" && s.album === "Road",
    ),
  );
  assert.deepEqual(
    after.songs.map((s: any) => s.sha256),
    before.songs.map((s: any) => s.sha256),
  );
  assert.deepEqual(after.playlists[0].songIds, [ids[1], ids[0]]);
  await request(source.app)
    .patch("/api/songs/bulk")
    .set(auth())
    .send({ songIds: [ids[0]], playlistIds: [listId], playlistMode: "remove" })
    .expect(200);
  assert.deepEqual(
    (await request(source.app).get("/api/playlists").set(auth())).body[0]
      .songIds,
    [ids[1]],
  );
});
test("preflight detects duplicates by content; custom covers update metadata only", async () => {
  const song = (
    await request(source.app).get(`/api/songs/${ids[0]}`).set(auth())
  ).body;
  await request(source.app)
    .post("/api/songs/check-duplicates")
    .send({ hashes: [song.sha256] })
    .expect(401);
  const result = await request(source.app)
    .post("/api/songs/check-duplicates")
    .set(auth())
    .send({ hashes: [song.sha256, "a".repeat(64)] })
    .expect(200);
  assert.equal(result.body.duplicates.length, 1);
  await request(source.app)
    .post(`/api/songs/${ids[0]}/artwork`)
    .set(auth())
    .attach("artwork", Buffer.from("invalid"), "wrong.jpg")
    .expect(400);
  await request(source.app)
    .post(`/api/songs/${ids[0]}/artwork`)
    .set(auth())
    .attach("artwork", png, "cover.png")
    .expect(200);
  const changed = (
    await request(source.app).get(`/api/songs/${ids[0]}`).set(auth())
  ).body;
  assert.equal(changed.sha256, song.sha256);
  assert.ok(changed.artworkEndpoint);
  const cover = await request(source.app)
    .get(changed.artworkEndpoint)
    .set(auth())
    .buffer(true)
    .parse(binary)
    .expect(200);
  assert.deepEqual(cover.body, png);
});
test("device reports are authenticated, upserted and do not change manifests", async () => {
  const v = (await request(source.app).get("/api/sync/version").set(auth()))
    .body.version;
  const report = {
    id: randomUUID(),
    name: "Simulated test device",
    appVersion: "0.4.0",
    androidVersion: 26,
    downloadedSongs: 1,
    totalSongs: 2,
    downloadedBytes: audio.length,
    totalBytes: audio.length + otherAudio.length,
    lastSyncAt: null,
  };
  await request(source.app)
    .post("/api/devices/report")
    .send(report)
    .expect(401);
  await request(source.app)
    .post("/api/devices/report")
    .set(auth())
    .send({ ...report, downloadedSongs: 3 })
    .expect(400);
  await request(source.app)
    .post("/api/devices/report")
    .set(auth())
    .send(report)
    .expect(204);
  await request(source.app)
    .post("/api/devices/report")
    .set(auth())
    .send({
      ...report,
      name: "Car unit test",
      downloadedSongs: 2,
      downloadedBytes: report.totalBytes,
      lastSyncAt: new Date().toISOString(),
    })
    .expect(204);
  const devices = (await request(source.app).get("/api/devices").set(auth()))
    .body;
  assert.equal(devices.length, 1);
  assert.equal(devices[0].downloadedSongs, 2);
  assert.ok(devices[0].lastSeenAt);
  assert.ok(devices[0].lastSyncAt);
  assert.equal(
    (await request(source.app).get("/api/sync/version").set(auth())).body
      .version,
    v,
  );
});
test("backup ticket is one-use; restore roundtrip preserves songs, artwork and playlist order", async () => {
  await request(source.app).get("/api/backups/download").expect(401);
  const ticket = (
    await request(source.app)
      .post("/api/backups/ticket")
      .set(auth())
      .expect(200)
  ).body.url;
  backup = (
    await request(source.app).get(ticket).buffer(true).parse(binary).expect(200)
  ).body;
  await request(source.app).get(ticket).expect(401);
  await request(destination.app)
    .post("/api/backups/restore")
    .set(targetAuth())
    .attach("backup", backup, "backup.zip")
    .expect(200);
  const from = (await request(source.app).get("/api/sync/manifest").set(auth()))
      .body,
    to = (
      await request(destination.app).get("/api/sync/manifest").set(targetAuth())
    ).body;
  for (const song of from.songs) {
    const restored = to.songs.find((s: any) => s.id === song.id);
    assert.equal(restored.title, song.title);
    assert.equal(restored.sha256, song.sha256);
    assert.equal(restored.artist, song.artist);
    const downloaded = await request(destination.app)
      .get(restored.downloadEndpoint)
      .set(targetAuth())
      .buffer(true)
      .parse(binary);
    assert.deepEqual(downloaded.body, song.id === ids[0] ? audio : otherAudio);
  }
  assert.deepEqual(
    to.playlists,
    from.playlists.map((p: any) => ({
      ...p,
      updatedAt: to.playlists[0].updatedAt,
    })),
  );
  assert.deepEqual(
    (
      await request(destination.app)
        .get(to.songs.find((s: any) => s.id === ids[0]).artworkEndpoint)
        .set(targetAuth())
        .buffer(true)
        .parse(binary)
    ).body,
    png,
  );
  await request(destination.app)
    .post("/api/backups/restore")
    .set(targetAuth())
    .attach("backup", backup, "again.zip")
    .expect(200);
  assert.equal(
    (await request(destination.app).get("/api/songs").set(targetAuth())).body
      .total,
    2,
  );
});
test("unsafe and incomplete archives leave the live library unchanged", async () => {
  const before = (
    await request(destination.app).get("/api/sync/manifest").set(targetAuth())
  ).body;
  const unsafe = await zip({
    "manifest.json": Buffer.from("{}"),
    "unexpected.txt": Buffer.from("bad"),
  });
  await request(destination.app)
    .post("/api/backups/restore")
    .set(targetAuth())
    .attach("backup", unsafe, "unsafe.zip")
    .expect(400);
  const rows = source.db.prepare("SELECT * FROM songs WHERE deleted=0").all();
  const incomplete = await zip({
    "manifest.json": Buffer.from(
      JSON.stringify({
        format: "car-music-backup",
        formatVersion: 1,
        songs: rows,
        playlists: [],
      }),
    ),
  });
  await request(destination.app)
    .post("/api/backups/restore")
    .set(targetAuth())
    .attach("backup", incomplete, "missing.zip")
    .expect(400);
  const after = (
    await request(destination.app).get("/api/sync/manifest").set(targetAuth())
  ).body;
  assert.equal(after.version, before.version);
  assert.deepEqual(after.songs, before.songs);
});
test("loudness measurement uses real decoded audio, bounded gain and peak headroom", async () => {
  assert.equal(normalizationGain(-10, -1), -6);
  assert.equal(normalizationGain(-30, -10), 6);
  assert.equal(normalizationGain(-30, -1), -0.5);
  assert.equal(normalizationGain(-Infinity, -Infinity), 0);
  const gain = await analyzeLoudness(join(root, "0.mp3"));
  assert.ok(Number.isFinite(gain));
  assert.ok(gain >= -24 && gain <= 6);
});
