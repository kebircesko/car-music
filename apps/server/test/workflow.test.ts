import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { mkdtemp, readFile, writeFile, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { execFileSync } from "node:child_process";
import { createHash } from "node:crypto";
import request from "supertest";
import { createApp } from "../src/app.js";
import { hashPassword } from "../src/auth.js";
process.env.NODE_ENV = "test";
let root: string, fixture: Buffer, app: Awaited<ReturnType<typeof createApp>>;
let access: string, refresh: string;
const auth = () => ({ Authorization: `Bearer ${access}` });
before(async () => {
  root = await mkdtemp(join(tmpdir(), "car-music-test-"));
  const file = join(root, "tone.mp3");
  execFileSync("ffmpeg", [
    "-v",
    "error",
    "-f",
    "lavfi",
    "-i",
    "sine=frequency=440:duration=1",
    "-c:a",
    "libmp3lame",
    "-b:a",
    "64k",
    file,
  ]);
  fixture = await readFile(file);
  app = await createApp({
    storageDir: join(root, "storage"),
    user: "admin",
    passwordHash: hashPassword("test-password-only"),
    jwtSecret: "a".repeat(64),
    refreshSecret: "b".repeat(64),
    origin: "http://localhost:5173",
  });
});
after(async () => {
  app?.db.close();
  await rm(root, { recursive: true, force: true });
});
test("authentication, rotation and private files", async () => {
  await request(app.app).get("/api/songs").expect(401);
  await request(app.app)
    .post("/api/auth/login")
    .send({ username: "admin", password: "wrong" })
    .expect(401);
  const login = await request(app.app)
    .post("/api/auth/login")
    .send({ username: "admin", password: "test-password-only" })
    .expect(200);
  access = login.body.accessToken;
  refresh = login.body.refreshToken;
  const rotated = await request(app.app)
    .post("/api/auth/refresh")
    .send({ refreshToken: refresh })
    .expect(200);
  await request(app.app)
    .post("/api/auth/refresh")
    .send({ refreshToken: refresh })
    .expect(401);
  access = rotated.body.accessToken;
  refresh = rotated.body.refreshToken;
  await request(app.app)
    .get("/api/songs")
    .set("Authorization", `Bearer ${refresh}`)
    .expect(401);
});
test("rejects renamed non-MP3 and wrong extensions", async () => {
  await request(app.app)
    .post("/api/songs/upload")
    .set(auth())
    .attach("files", Buffer.from("not audio"), { filename: "fake.mp3" })
    .expect(422);
  await request(app.app)
    .post("/api/songs/upload")
    .set(auth())
    .attach("files", fixture, { filename: "fake.txt" })
    .expect(400);
  assert.equal(
    (await request(app.app).get("/api/sync/manifest").set(auth())).body.songs
      .length,
    0,
  );
});
let songIds: string[] = [];
test("one request uploads 100 valid generated MP3 fixtures; unicode metadata; durable manifest", async () => {
  // Each fixture has a distinct ID3 title and checksum. These are synthetic, not user songs.
  let upload = request(app.app).post("/api/songs/upload").set(auth());
  for (let n = 0; n < 100; n++) {
    const path = join(root, `song-${n}.mp3`);
    await writeFile(join(root, "source.mp3"), fixture);
    execFileSync("ffmpeg", [
      "-v",
      "error",
      "-y",
      "-i",
      join(root, "source.mp3"),
      "-c",
      "copy",
      "-metadata",
      `title=Kënga ${n}`,
      "-metadata",
      "artist=Artisti Ç",
      path,
    ]);
    upload = upload.attach("files", path, { filename: `Kënga-${n}.mp3` });
  }
  const result = await upload.expect(201);
  assert.equal(result.body.uploaded.length, 100);
  assert.deepEqual(result.body.rejected, []);
  const response = await request(app.app)
    .get("/api/sync/manifest")
    .set(auth())
    .expect(200);
  songIds = response.body.songs.map((s: { id: string }) => s.id);
  assert.equal(songIds.length, 100);
  assert.ok(
    response.body.songs.some((s: { title: string }) => s.title === "Kënga 0"),
  );
  assert.equal(
    response.body.totalBytes,
    response.body.songs.reduce(
      (n: number, s: { size: number }) => n + s.size,
      0,
    ),
  );
  await request(app.app)
    .get("/api/sync/manifest")
    .set(auth())
    .set("If-None-Match", response.headers.etag)
    .expect(304);
  const paged = await request(app.app)
    .get("/api/songs?limit=25&offset=25")
    .set(auth())
    .expect(200);
  assert.equal(paged.body.items.length, 25);
  assert.equal(paged.body.total, 100);
  await request(app.app).get("/api/songs?limit=-1").set(auth()).expect(400);
});
test("all 100 downloadable files verify SHA-256; resume ranges; incremental additions avoid existing audio requests", async () => {
  const manifest = (
    await request(app.app).get("/api/sync/manifest").set(auth())
  ).body;
  for (const song of manifest.songs) {
    await request(app.app).get(song.downloadEndpoint).expect(401);
    const first = await request(app.app)
      .get(song.downloadEndpoint)
      .set(auth())
      .set("Range", "bytes=0-999")
      .buffer(true)
      .expect(206);
    const second = await request(app.app)
      .get(song.downloadEndpoint)
      .set(auth())
      .set("Range", "bytes=1000-")
      .set("If-Range", `"${song.sha256}"`)
      .buffer(true)
      .expect(206);
    const resumed = Buffer.concat([first.body, second.body]);
    assert.equal(resumed.length, song.size);
    assert.equal(
      createHash("sha256").update(resumed).digest("hex"),
      song.sha256,
    );
  }
  const before = manifest.songs.map((s: { id: string; sha256: string }) => [
    s.id,
    s.sha256,
  ]);
  const addition = await request(app.app)
    .post("/api/songs/upload")
    .set(auth())
    .attach("files", fixture, { filename: "këngë-e-re.mp3" })
    .expect(201);
  assert.equal(addition.body.uploaded[0].duplicate, false);
  assert.equal(addition.body.uploaded[0].song.title, "këngë-e-re");
  const after = (await request(app.app).get("/api/sync/manifest").set(auth()))
    .body;
  const local = new Map(before);
  assert.equal(
    after.songs.filter(
      (s: { id: string; sha256: string }) => local.get(s.id) !== s.sha256,
    ).length,
    1,
  );
  const duplicate = await request(app.app)
    .post("/api/songs/upload")
    .set(auth())
    .attach("files", fixture, { filename: "same.mp3" })
    .expect(201);
  assert.equal(duplicate.body.uploaded[0].duplicate, true);
  assert.equal(
    (await request(app.app).get("/api/songs").set(auth())).body.total,
    101,
  );
  const id = songIds[0];
  const metadata = await request(app.app).get(`/api/songs/${id}`).set(auth());
  await request(app.app)
    .get(`/api/songs/${id}/download`)
    .set(auth())
    .set("Range", `bytes=${metadata.body.size}-`)
    .expect(416);
  await request(app.app)
    .get(`/api/songs/${id}/download`)
    .set(auth())
    .set("Range", "bytes=0-1,4-5")
    .expect(416);
  await request(app.app)
    .get(`/api/songs/${id}/download`)
    .set(auth())
    .set("Range", "bytes=100-")
    .set("If-Range", '"stale"')
    .expect(200);
});
test("playlist transactions, metadata updates and safe remote deletion", async () => {
  const ids = songIds.slice(0, 4);
  const made = await request(app.app)
    .post("/api/playlists")
    .set(auth())
    .send({ name: "Udhëtimi", songIds: ids })
    .expect(201);
  assert.deepEqual(made.body.songIds, ids);
  await request(app.app)
    .patch(`/api/playlists/${made.body.id}`)
    .set(auth())
    .send({ name: "Makina", songIds: ids.slice().reverse() })
    .expect(200);
  await request(app.app)
    .post("/api/playlists")
    .set(auth())
    .send({ name: "Bad", songIds: [ids[0], ids[0]] })
    .expect(400);
  const old = (await request(app.app).get(`/api/songs/${ids[0]}`).set(auth()))
    .body;
  const updated = (
    await request(app.app)
      .patch(`/api/songs/${ids[0]}`)
      .set(auth())
      .send({ title: "Titulli i ri" })
      .expect(200)
  ).body;
  assert.equal(updated.sha256, old.sha256);
  assert.ok(updated.version > old.version);
  await request(app.app).delete(`/api/songs/${ids[0]}`).set(auth()).expect(204);
  await request(app.app)
    .get(`/api/songs/${ids[0]}/download`)
    .set(auth())
    .expect(404);
  const manifest = (
    await request(app.app).get("/api/sync/manifest").set(auth())
  ).body;
  assert.ok(!manifest.songs.some((s: { id: string }) => s.id === ids[0]));
  assert.ok(!manifest.playlists[0].songIds.includes(ids[0]));
  assert.ok(app.db.prepare("SELECT deleted FROM songs WHERE id=?").get(ids[0]));
  await request(app.app)
    .delete(`/api/playlists/${made.body.id}`)
    .set(auth())
    .expect(204);
});
test("pairing code signs in once and dies after wrong guesses", async () => {
  await request(app.app).post("/api/pair").expect(401);
  const pair = (code: string) =>
    request(app.app).post("/api/auth/pair").send({ code });
  const create = async () =>
    (await request(app.app).post("/api/pair").set(auth()).expect(200)).body
      .code as string;
  await pair("123456").expect(401);
  const code = await create();
  const session = await pair(code).expect(200);
  await request(app.app)
    .get("/api/songs")
    .set("Authorization", `Bearer ${session.body.accessToken}`)
    .expect(200);
  await pair(code).expect(401);
  const next = await create();
  const wrong = next === "000000" ? "000001" : "000000";
  for (let i = 0; i < 5; i++) await pair(wrong).expect(401);
  await pair(next).expect(401);
});
test("phone offers songs and sends only what the panel requests", async () => {
  const deviceId = "0f0f0f0f-0000-4000-8000-000000000001";
  const get = (path: string) => request(app.app).get(path).set(auth());
  const post = (path: string, body: object) =>
    request(app.app).post(path).set(auth()).send(body);
  await request(app.app).get("/api/phone/offers").expect(401);
  await get(`/api/phone/wanted?deviceId=${deviceId}`).expect(404);
  const row = app.db
    .prepare("SELECT size,filename FROM songs WHERE deleted=0 LIMIT 1")
    .get() as { size: number; filename: string };
  const stored = await readFile(join(root, "storage/music", row.filename));
  const middle = Math.floor(row.size / 2);
  const print = createHash("sha256")
    .update(stored.subarray(middle, middle + 65536))
    .digest("hex");
  const song = (key: string, size: number, print: string) => ({
    key,
    title: key,
    artist: "",
    size,
    print,
  });
  const offer = {
    deviceId,
    name: "Telefoni",
    songs: [
      song("have", row.size, print),
      song("a", row.size, "a".repeat(64)),
      song("b", 999002, print),
    ],
  };
  await post("/api/phone/offer", offer).expect(204);
  const offers = async () =>
    (await get("/api/phone/offers").expect(200)).body[0];
  assert.deepEqual(
    (await offers()).songs.map((s: { key: string }) => s.key),
    ["a", "b"],
  );
  const wanted = async () =>
    (await get(`/api/phone/wanted?deviceId=${deviceId}`).expect(200)).body
      .wanted;
  assert.deepEqual(await wanted(), []);
  await post("/api/phone/request", { deviceId, keys: ["a", "unknown"] }).expect(
    204,
  );
  assert.deepEqual(await wanted(), ["a"]);
  await post("/api/phone/offer", offer).expect(204);
  assert.deepEqual(await wanted(), ["a"]);
  await post("/api/phone/done", { deviceId, key: "a", error: "bad" }).expect(
    204,
  );
  assert.deepEqual(await wanted(), []);
  assert.equal((await offers()).songs[0].error, "bad");
  await post("/api/phone/request", { deviceId, keys: ["b"] }).expect(204);
  await post("/api/phone/request", { deviceId, keys: [], cancel: true }).expect(
    204,
  );
  assert.deepEqual(await wanted(), []);
});
test("panel push reaches the device once and finishes with its next sync", async () => {
  const deviceId = "0f0f0f0f-0000-4000-8000-000000000002";
  const post = (path: string, body: object) =>
    request(app.app).post(path).set(auth()).send(body);
  const target = async () =>
    (await request(app.app).get("/api/push").set(auth()).expect(200)).body.find(
      (d: { id: string }) => d.id === deviceId,
    );
  const poll = async (lastSyncAt: string) =>
    (await post("/api/push/poll", { deviceId, lastSyncAt }).expect(200)).body
      .start;
  await request(app.app).post("/api/push").send({ deviceId }).expect(401);
  await post("/api/push", { deviceId }).expect(404);
  await post("/api/devices/report", {
    id: deviceId,
    name: "Kerri",
    appVersion: "0.16.0",
    androidVersion: 30,
    downloadedSongs: 0,
    totalSongs: 0,
    downloadedBytes: 0,
    totalBytes: 0,
    lastSyncAt: null,
  }).expect(204);
  assert.equal((await target()).online, false);
  assert.equal(await poll(""), false);
  assert.equal((await target()).online, true);
  await post("/api/push", { deviceId }).expect(204);
  assert.equal((await target()).state, "waiting");
  assert.equal(await poll(""), true);
  assert.equal(await poll(""), false);
  assert.equal((await target()).state, "sending");
  assert.equal(await poll("2020-01-01T00:00:00Z"), false);
  assert.equal((await target()).state, "done");
  await post("/api/push", { deviceId }).expect(204);
  await post("/api/push", { deviceId, cancel: true }).expect(204);
  assert.equal(await poll("2020-01-01T00:00:00Z"), false);
});
