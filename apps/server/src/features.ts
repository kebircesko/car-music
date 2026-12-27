import type { Express } from "express";
import type { Db } from "./db.js";
import { bumpVersion, version } from "./db.js";
import { LocalStorage } from "./storage.js";
import multer from "multer";
import { z } from "zod";
import { randomUUID } from "node:crypto";
import { readFile, unlink, writeFile } from "node:fs/promises";
import { imageSize } from "image-size";
export function installFeatures(
  app: Express,
  db: Db,
  storage: LocalStorage,
  tempDir: string,
) {
  const bad = (message: string) =>
    Object.assign(new Error(message), { status: 400 });
  function parse<T>(schema: z.ZodType<T>, body: unknown) {
    const result = schema.safeParse(body);
    if (!result.success) throw bad("Invalid request");
    return result.data;
  }
  app.patch("/api/songs/bulk", (req, res) => {
    const data = parse(
      z
        .object({
          songIds: z.array(z.string().uuid()).min(1).max(2000),
          artist: z.string().trim().max(300).optional(),
          album: z.string().trim().max(300).optional(),
          playlistIds: z.array(z.string().uuid()).max(100).optional(),
          playlistMode: z.enum(["add", "remove"]).default("add"),
        })
        .strict(),
      req.body,
    );
    if (
      data.artist === undefined &&
      data.album === undefined &&
      !data.playlistIds?.length
    )
      throw bad("Choose at least one change");
    db.transaction(() => {
      const ids = [...new Set(data.songIds)],
        playlists = [...new Set(data.playlistIds ?? [])];
      for (const id of ids)
        if (
          !db.prepare("SELECT id FROM songs WHERE id=? AND deleted=0").get(id)
        )
          throw bad("Unknown song");
      for (const id of playlists)
        if (!db.prepare("SELECT id FROM playlists WHERE id=?").get(id))
          throw bad("Unknown playlist");
      const v = bumpVersion(db),
        now = new Date().toISOString();
      if (data.artist !== undefined || data.album !== undefined)
        for (const id of ids)
          db.prepare(
            "UPDATE songs SET artist=COALESCE(?,artist),album=COALESCE(?,album),version=?,updatedAt=? WHERE id=?",
          ).run(data.artist ?? null, data.album ?? null, v, now, id);
      for (const listId of playlists) {
        let position = (
          db
            .prepare(
              "SELECT COALESCE(MAX(position),-1)+1 AS n FROM playlist_songs WHERE playlistId=?",
            )
            .get(listId) as { n: number }
        ).n;
        for (const id of ids) {
          if (data.playlistMode === "remove")
            db.prepare(
              "DELETE FROM playlist_songs WHERE playlistId=? AND songId=?",
            ).run(listId, id);
          else
            db.prepare(
              "INSERT OR IGNORE INTO playlist_songs VALUES(?,?,?)",
            ).run(listId, id, position++);
        }
        db.prepare("UPDATE playlists SET updatedAt=? WHERE id=?").run(
          now,
          listId,
        );
      }
    })();
    res.json({ updated: new Set(data.songIds).size, version: version(db) });
  });
  app.post("/api/songs/check-duplicates", (req, res) => {
    const { hashes } = parse(
      z
        .object({
          hashes: z.array(z.string().regex(/^[a-f0-9]{64}$/)).max(1000),
        })
        .strict(),
      req.body,
    );
    const duplicates = hashes
      .map((sha256) =>
        db
          .prepare(
            "SELECT id,title,sha256 FROM songs WHERE sha256=? AND deleted=0",
          )
          .get(sha256),
      )
      .filter(Boolean);
    res.json({ duplicates });
  });
  const images = multer({
    dest: tempDir,
    limits: { files: 1, fileSize: 2 * 1024 * 1024, fields: 0 },
  });
  app.post(
    "/api/songs/:id/artwork",
    images.single("artwork"),
    async (req, res) => {
      if (!req.file) throw bad("Choose a PNG or JPEG cover");
      let key: string | undefined;
      try {
        const song = db
          .prepare("SELECT id FROM songs WHERE id=? AND deleted=0")
          .get(String(req.params.id));
        if (!song) throw bad("Unknown song");
        const bytes = await readFile(req.file.path);
        let image: ReturnType<typeof imageSize>;
        try {
          image = imageSize(bytes);
        } catch {
          throw bad("Invalid cover image");
        }
        if (
          !["png", "jpg"].includes(image.type ?? "") ||
          !image.width ||
          !image.height ||
          image.width > 8000 ||
          image.height > 8000
        )
          throw bad("Use a PNG/JPEG cover up to 2 MB and 8000 pixels");
        key = `${randomUUID()}.${image.type === "png" ? "png" : "jpg"}`;
        await writeFile(storage.path(key), bytes, { flag: "wx" });
        db.transaction(() =>
          db
            .prepare(
              "UPDATE songs SET artwork=?,version=?,updatedAt=? WHERE id=?",
            )
            .run(
              key,
              bumpVersion(db),
              new Date().toISOString(),
              String(req.params.id),
            ),
        )();
        key = undefined;
        res.json({ version: version(db) });
      } finally {
        if (key) await storage.remove(key);
        await unlink(req.file.path).catch(() => {});
      }
    },
  );
  const report = z
    .object({
      id: z.string().uuid(),
      name: z.string().trim().min(1).max(120),
      appVersion: z.string().max(30),
      androidVersion: z.number().int().min(26).max(100),
      downloadedSongs: z.number().int().min(0).max(100000),
      totalSongs: z.number().int().min(0).max(100000),
      downloadedBytes: z.number().int().min(0).max(Number.MAX_SAFE_INTEGER),
      totalBytes: z.number().int().min(0).max(Number.MAX_SAFE_INTEGER),
      // Android leaves the field out before the first finished sync.
      lastSyncAt: z.iso.datetime().nullish().default(null),
    })
    .strict()
    .refine(
      (s) =>
        s.downloadedSongs <= s.totalSongs && s.downloadedBytes <= s.totalBytes,
    );
  app.post("/api/devices/report", (req, res) => {
    const data = parse(report, req.body);
    db.prepare(
      "INSERT INTO devices VALUES(?,?,?,?,?,?,?,?,?,?) ON CONFLICT(id) DO UPDATE SET name=excluded.name,appVersion=excluded.appVersion,androidVersion=excluded.androidVersion,downloadedSongs=excluded.downloadedSongs,totalSongs=excluded.totalSongs,downloadedBytes=excluded.downloadedBytes,totalBytes=excluded.totalBytes,lastSyncAt=excluded.lastSyncAt,lastSeenAt=excluded.lastSeenAt",
    ).run(
      data.id,
      data.name,
      data.appVersion,
      data.androidVersion,
      data.downloadedSongs,
      data.totalSongs,
      data.downloadedBytes,
      data.totalBytes,
      data.lastSyncAt,
      new Date().toISOString(),
    );
    res.status(204).end();
  });
  app.get("/api/devices", (_req, res) =>
    res.json(
      db.prepare("SELECT * FROM devices ORDER BY lastSeenAt DESC").all(),
    ),
  );
}
