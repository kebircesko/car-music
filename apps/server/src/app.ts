import express, {
  type Request,
  type Response,
  type NextFunction,
} from "express";
import helmet from "helmet";
import cors from "cors";
import { rateLimit } from "express-rate-limit";
import multer from "multer";
import { parseFile } from "music-metadata";
import { z } from "zod";
import { installFeatures } from "./features.js";
import { backupRoutes } from "./backups.js";
import { phoneRoutes } from "./phone.js";
import { pushRoutes } from "./push.js";
import { loudnessQueue } from "./loudness.js";
import { randomInt, randomUUID } from "node:crypto";
import { mkdir, unlink, writeFile, readdir, stat, rm } from "node:fs/promises";
import { join, basename } from "node:path";
import { openDb, version, bumpVersion } from "./db.js";
import { verifyPassword, signTokens, verifyToken, tokenHash } from "./auth.js";
import { LocalStorage, sha256File } from "./storage.js";
export interface Config {
  storageDir: string;
  user: string;
  passwordHash: string;
  jwtSecret: string;
  refreshSecret: string;
  origin: string;
  maxFileMb?: number;
  trustProxy?: boolean;
  adminDir?: string;
  analyzeLoudness?: boolean;
}
type SongRow = {
  id: string;
  title: string;
  artist: string;
  album: string;
  duration: number;
  size: number;
  sha256: string;
  version: number;
  updatedAt: string;
  filename: string;
  artwork: string | null;
  deleted: number;
  loudnessGainDb: number | null;
};
export async function createApp(config: Config) {
  const tempDir = join(config.storageDir, "tmp");
  await mkdir(tempDir, { recursive: true });
  // Stale upload staging files from crashes are never published.
  for (const file of await readdir(tempDir)) {
    const path = join(tempDir, file);
    if (Date.now() - (await stat(path)).mtimeMs > 24 * 60 * 60 * 1000)
      await rm(path, { recursive: true, force: true });
  }
  const storage = new LocalStorage(join(config.storageDir, "music"));
  await storage.init();
  const db = openDb(join(config.storageDir, "library.sqlite"));
  const analyze = loudnessQueue(
    db,
    storage,
    config.analyzeLoudness ?? process.env.NODE_ENV !== "test",
  );
  const backups = backupRoutes(db, storage, tempDir, analyze);
  for (const row of db
    .prepare("SELECT id FROM songs WHERE deleted=0 AND loudnessGainDb IS NULL")
    .all() as { id: string }[])
    analyze(row.id);
  const app = express();
  app.disable("x-powered-by");
  if (config.trustProxy) app.set("trust proxy", 1);
  // The panel is served over plain HTTP on the local network, so never upgrade its requests.
  app.use(
    helmet({
      contentSecurityPolicy: { directives: { upgradeInsecureRequests: null } },
    }),
  );
  app.use(cors({ origin: config.origin }));
  // A long song list from a phone is larger than any other request.
  app.use("/api/phone/offer", express.json({ limit: "5mb" }));
  app.use(express.json({ limit: "1mb" }));
  app.use((req, res, next) => {
    const start = Date.now();
    res.on("finish", () => {
      if (process.env.NODE_ENV !== "test")
        console.log(
          JSON.stringify({
            method: req.method,
            path: req.path,
            status: res.statusCode,
            ms: Date.now() - start,
          }),
        );
    });
    next();
  });
  const bad = (status: number, message: string) =>
    Object.assign(new Error(message), { status });
  const parse = <T>(schema: z.ZodType<T>, value: unknown): T => {
    const result = schema.safeParse(value);
    if (!result.success)
      throw bad(400, result.error.issues.map((i) => i.message).join("; "));
    return result.data;
  };
  const tokens = () => {
    const result = signTokens(
      config.user,
      config.jwtSecret,
      config.refreshSecret,
    );
    db.prepare("DELETE FROM refresh_tokens WHERE expires < ?").run(Date.now());
    db.prepare("INSERT INTO refresh_tokens VALUES (?, ?)").run(
      tokenHash(result.refreshToken),
      Date.now() + 30 * 86400000,
    );
    return result;
  };
  const authLimit = rateLimit({
    windowMs: 15 * 60 * 1000,
    limit: 30,
    standardHeaders: "draft-8",
    legacyHeaders: false,
  });
  app.get("/health", (_req, res) => res.json({ ok: true, app: "car-music" }));
  app.post("/api/auth/login", authLimit, (req, res) => {
    const body = parse(
      z.object({
        username: z.string().max(100),
        password: z.string().max(1024),
      }),
      req.body,
    );
    const valid = verifyPassword(body.password, config.passwordHash);
    if (body.username !== config.user || !valid)
      throw bad(401, "Invalid credentials");
    res.set("Cache-Control", "no-store").json(tokens());
  });
  app.post("/api/auth/refresh", authLimit, (req, res) => {
    const { refreshToken } = parse(
      z.object({ refreshToken: z.string().max(4096) }),
      req.body,
    );
    try {
      verifyToken(refreshToken, config.refreshSecret, "refresh", config.user);
    } catch {
      throw bad(401, "Session expired");
    }
    const result = db.transaction(() => {
      const removed = db
        .prepare("DELETE FROM refresh_tokens WHERE hash=? AND expires>?")
        .run(tokenHash(refreshToken), Date.now());
      if (!removed.changes)
        throw bad(401, "Refresh token already used or expired");
      return tokens();
    })();
    res.set("Cache-Control", "no-store").json(result);
  });
  // One-time code: the head unit signs in without typing an address or password.
  let pairing: { hash: string; expires: number; attempts: number } | null =
    null;
  app.post("/api/auth/pair", authLimit, (req, res) => {
    const { code } = parse(
      z.object({ code: z.string().regex(/^\d{6}$/) }),
      req.body,
    );
    if (pairing && (pairing.expires < Date.now() || ++pairing.attempts > 5))
      pairing = null;
    if (!pairing || pairing.hash !== tokenHash(code))
      throw bad(401, "Invalid or expired code");
    pairing = null;
    res.set("Cache-Control", "no-store").json(tokens());
  });
  app.get("/api/backups/download", backups.download);
  app.use("/api", (req, res, next) => {
    try {
      verifyToken(
        req.headers.authorization?.replace(/^Bearer /, "") ?? "",
        config.jwtSecret,
        "access",
        config.user,
      );
      next();
    } catch {
      res.status(401).json({ error: "Authentication required" });
    }
  });
  app.post("/api/pair", (_req, res) => {
    const code = String(randomInt(0, 1_000_000)).padStart(6, "0");
    const seconds = 300;
    pairing = {
      hash: tokenHash(code),
      expires: Date.now() + seconds * 1000,
      attempts: 0,
    };
    res.set("Cache-Control", "no-store").json({ code, seconds });
  });
  backups.install(app);
  installFeatures(app, db, storage, tempDir);
  phoneRoutes(app, db, storage);
  pushRoutes(app, db);
  const publicSong = (s: SongRow) => ({
    id: s.id,
    title: s.title,
    artist: s.artist,
    album: s.album,
    duration: s.duration,
    size: s.size,
    sha256: s.sha256,
    version: s.version,
    updatedAt: s.updatedAt,
    downloadEndpoint: `/api/songs/${s.id}/download`,
    artworkEndpoint: s.artwork ? `/api/songs/${s.id}/artwork` : null,
    loudnessGainDb: s.loudnessGainDb,
  });
  const playlists = () =>
    (
      db.prepare("SELECT * FROM playlists ORDER BY name").all() as {
        id: string;
        name: string;
        updatedAt: string;
      }[]
    ).map((p) => ({
      ...p,
      songIds: (
        db
          .prepare(
            "SELECT ps.songId FROM playlist_songs ps JOIN songs s ON s.id=ps.songId WHERE ps.playlistId=? AND s.deleted=0 ORDER BY ps.position",
          )
          .all(p.id) as { songId: string }[]
      ).map((x) => x.songId),
    }));
  const song = (id: unknown) => {
    const s = db
      .prepare("SELECT * FROM songs WHERE id=? AND deleted=0")
      .get(String(id)) as SongRow | undefined;
    if (!s) throw bad(404, "Song not found");
    return s;
  };
  app.get("/api/sync/version", (_req, res) =>
    res.json({ version: version(db) }),
  );
  app.get("/api/sync/manifest", (req, res) => {
    const etag = `"manifest-${version(db)}"`;
    res.set({ ETag: etag, "Cache-Control": "private, no-cache" });
    if (req.headers["if-none-match"] === etag) {
      res.status(304).end();
      return;
    }
    const songs = (
      db
        .prepare("SELECT * FROM songs WHERE deleted=0 ORDER BY id")
        .all() as SongRow[]
    ).map(publicSong);
    res.json({
      version: version(db),
      songs,
      playlists: playlists(),
      totalBytes: songs.reduce((n, s) => n + s.size, 0),
      generatedAt: new Date().toISOString(),
    });
  });
  app.get("/api/songs", (req, res) => {
    const q = parse(z.string().max(200), req.query.q ?? "");
    const limit = parse(
      z.coerce.number().int().min(1).max(1000),
      req.query.limit ?? 100,
    );
    const offset = parse(z.coerce.number().int().min(0), req.query.offset ?? 0);
    const filter = `%${q.replace(/[\\%_]/g, "\\$&")}%`;
    const where =
      "deleted=0 AND (title LIKE ? ESCAPE '\\' OR artist LIKE ? ESCAPE '\\')";
    const items = (
      db
        .prepare(
          `SELECT * FROM songs WHERE ${where} ORDER BY title LIMIT ? OFFSET ?`,
        )
        .all(filter, filter, limit, offset) as SongRow[]
    ).map(publicSong);
    const totals = db
      .prepare(
        "SELECT COUNT(*) AS total, COALESCE(SUM(size),0) AS totalBytes FROM songs WHERE deleted=0",
      )
      .get();
    res.json({
      items,
      ...(totals as object),
      matched: (
        db
          .prepare(`SELECT COUNT(*) AS n FROM songs WHERE ${where}`)
          .get(filter, filter) as { n: number }
      ).n,
      version: version(db),
    });
  });
  const upload = multer({
    dest: tempDir,
    limits: {
      fileSize: (config.maxFileMb ?? 100) * 1024 * 1024,
      files: 1000,
      fields: 0,
    },
    fileFilter: (_req, file, cb) => {
      // Multer/Busboy decodes multipart filenames as Latin-1; browsers send UTF-8.
      const utf8 = Buffer.from(file.originalname, "latin1").toString("utf8");
      if (!utf8.includes("\uFFFD")) file.originalname = utf8;
      if (!/\.mp3$/i.test(file.originalname))
        cb(bad(400, "Only .mp3 files are accepted"));
      else cb(null, true);
    },
  });
  app.post(
    "/api/songs/upload",
    upload.array("files", 1000),
    async (req, res) => {
      const files = (req.files as Express.Multer.File[]) ?? [];
      if (!files.length) throw bad(400, "Select MP3 files");
      const uploaded: unknown[] = [],
        rejected: unknown[] = [];
      for (const file of files) {
        let committedKey: string | undefined;
        try {
          const metadata = await parseFile(file.path, { duration: true });
          if (
            metadata.format.container !== "MPEG" ||
            (metadata.format.codec !== "MPEG 1 Layer 3" &&
              !metadata.format.codec?.includes("Layer 3")) ||
            !(metadata.format.duration! > 0)
          )
            throw bad(400, "Invalid or unsupported MP3 contents");
          const sha256 = await sha256File(file.path);
          const existing = db
            .prepare("SELECT * FROM songs WHERE sha256=?")
            .get(sha256) as SongRow | undefined;
          if (existing) {
            if (existing.deleted)
              db.transaction(() => {
                const v = bumpVersion(db);
                db.prepare(
                  "UPDATE songs SET deleted=0,version=?,updatedAt=? WHERE id=?",
                ).run(v, new Date().toISOString(), existing.id);
              })();
            uploaded.push({
              song: publicSong(song(existing.id)),
              duplicate: true,
            });
            continue;
          }
          const id = randomUUID();
          const filename = `${id}.mp3`;
          await storage.commit(file.path, filename);
          committedKey = filename;
          let artwork: string | null = null;
          const picture = metadata.common.picture?.find(
            (p) =>
              ["image/jpeg", "image/png"].includes(p.format) &&
              p.data.length < 2 * 1024 * 1024,
          );
          if (picture) {
            artwork = `${id}.${picture.format === "image/png" ? "png" : "jpg"}`;
            await writeFile(storage.path(artwork), picture.data);
          }
          const fallback = basename(file.originalname)
            .replace(/\.mp3$/i, "")
            .replace(/_/g, " ")
            .trim();
          const parts = fallback.split(/\s[-–—]\s/, 2);
          const inferredArtist =
            !metadata.common.title && parts.length === 2
              ? parts[0]
              : "Unknown artist";
          const inferredTitle =
            !metadata.common.artist &&
            !metadata.common.title &&
            parts.length === 2
              ? parts[1]
              : fallback;
          db.transaction(() => {
            db.prepare(
              "INSERT INTO songs (id,title,artist,album,duration,size,sha256,version,updatedAt,filename,artwork) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
            ).run(
              id,
              metadata.common.title?.slice(0, 300) || inferredTitle,
              metadata.common.artist?.slice(0, 300) ||
                inferredArtist.slice(0, 300),
              metadata.common.album?.slice(0, 300) || "",
              metadata.format.duration,
              file.size,
              sha256,
              bumpVersion(db),
              new Date().toISOString(),
              filename,
              artwork,
            );
          })();
          uploaded.push({ song: publicSong(song(id)), duplicate: false });
          analyze(id);
          committedKey = undefined;
        } catch (error) {
          if (committedKey) await storage.remove(committedKey);
          rejected.push({
            filename: file.originalname,
            error: error instanceof Error ? error.message : "Upload failed",
          });
        } finally {
          await unlink(file.path).catch(() => {});
        }
      }
      res
        .status(uploaded.length ? 201 : 422)
        .json({ uploaded, rejected, version: version(db) });
    },
  );
  app.get("/api/songs/:id", (req, res) =>
    res.json(publicSong(song(req.params.id))),
  );
  app.patch("/api/songs/:id", (req, res) => {
    const s = song(req.params.id);
    const data = parse(
      z
        .object({
          title: z.string().trim().min(1).max(300).optional(),
          artist: z.string().trim().max(300).optional(),
          album: z.string().trim().max(300).optional(),
        })
        .strict(),
      req.body,
    );
    db.transaction(() =>
      db
        .prepare(
          "UPDATE songs SET title=?,artist=?,album=?,version=?,updatedAt=? WHERE id=?",
        )
        .run(
          data.title ?? s.title,
          data.artist ?? s.artist,
          data.album ?? s.album,
          bumpVersion(db),
          new Date().toISOString(),
          s.id,
        ),
    )();
    res.json(publicSong(song(s.id)));
  });
  app.delete("/api/songs/:id", (req, res) => {
    const s = song(req.params.id);
    db.transaction(() => {
      db.prepare(
        "UPDATE songs SET deleted=1,version=?,updatedAt=? WHERE id=?",
      ).run(bumpVersion(db), new Date().toISOString(), s.id);
      db.prepare("DELETE FROM playlist_songs WHERE songId=?").run(s.id);
    })();
    // Soft-delete preserves file for safe in-flight requests and explicit re-upload restoration.
    res.status(204).end();
  });
  app.get("/api/songs/:id/download", async (req, res) => {
    const s = song(req.params.id);
    const size = await storage.size(s.filename);
    if (size !== s.size) throw bad(500, "Stored file size mismatch");
    const etag = `"${s.sha256}"`;
    res.set({
      "Content-Type": "audio/mpeg",
      "Accept-Ranges": "bytes",
      ETag: etag,
      "Cache-Control": "private, no-cache",
      "Content-Disposition": `attachment; filename="${s.id}.mp3"`,
    });
    if (req.headers["if-none-match"] === etag && !req.headers.range) {
      res.status(304).end();
      return;
    }
    let start = 0,
      end = size - 1;
    if (
      req.headers.range &&
      (!req.headers["if-range"] || req.headers["if-range"] === etag)
    ) {
      const match = /^bytes=(\d*)-(\d*)$/.exec(req.headers.range);
      if (!match || (!match[1] && !match[2])) {
        res.status(416).set("Content-Range", `bytes */${size}`).end();
        return;
      }
      if (!match[1]) start = Math.max(0, size - Number(match[2]));
      else {
        start = Number(match[1]);
        if (match[2]) end = Math.min(Number(match[2]), end);
      }
      if (
        !Number.isSafeInteger(start) ||
        !Number.isSafeInteger(end) ||
        start >= size ||
        end < start
      ) {
        res.status(416).set("Content-Range", `bytes */${size}`).end();
        return;
      }
      res.status(206).set("Content-Range", `bytes ${start}-${end}/${size}`);
    }
    res.set("Content-Length", String(end - start + 1));
    const stream = storage.stream(s.filename, start, end);
    stream.on("error", () => res.destroy());
    res.on("close", () => stream.destroy());
    stream.pipe(res);
  });
  app.get("/api/songs/:id/artwork", (req, res) => {
    const s = song(req.params.id);
    if (!s.artwork) throw bad(404, "No artwork");
    res.set({
      "Content-Type": s.artwork.endsWith(".png") ? "image/png" : "image/jpeg",
      "Cache-Control": "private, max-age=86400",
    });
    const stream = storage.stream(s.artwork);
    stream.on("error", () => res.destroy());
    res.on("close", () => stream.destroy());
    stream.pipe(res);
  });
  const playlistSchema = z
    .object({
      name: z.string().trim().min(1).max(100),
      songIds: z
        .array(z.string().uuid())
        .max(2000)
        .refine((ids) => new Set(ids).size === ids.length, "Duplicate songs"),
    })
    .strict();
  function savePlaylist(id: string, data: z.infer<typeof playlistSchema>) {
    for (const songId of data.songIds) song(songId);
    db.transaction(() => {
      db.prepare(
        "INSERT INTO playlists VALUES (?,?,?) ON CONFLICT(id) DO UPDATE SET name=excluded.name,updatedAt=excluded.updatedAt",
      ).run(id, data.name, new Date().toISOString());
      db.prepare("DELETE FROM playlist_songs WHERE playlistId=?").run(id);
      data.songIds.forEach((songId, index) =>
        db
          .prepare("INSERT INTO playlist_songs VALUES (?,?,?)")
          .run(id, songId, index),
      );
      bumpVersion(db);
    })();
    return playlists().find((p) => p.id === id);
  }
  app.get("/api/playlists", (_req, res) => res.json(playlists()));
  app.post("/api/playlists", (req, res) =>
    res
      .status(201)
      .json(savePlaylist(randomUUID(), parse(playlistSchema, req.body))),
  );
  app.patch("/api/playlists/:id", (req, res) => {
    const current = playlists().find((p) => p.id === req.params.id);
    if (!current) throw bad(404, "Playlist not found");
    const data = parse(playlistSchema.partial(), req.body);
    res.json(
      savePlaylist(current.id, {
        name: data.name ?? current.name,
        songIds: data.songIds ?? current.songIds,
      }),
    );
  });
  app.delete("/api/playlists/:id", (req, res) => {
    if (!playlists().some((p) => p.id === req.params.id))
      throw bad(404, "Playlist not found");
    db.transaction(() => {
      db.prepare("DELETE FROM playlists WHERE id=?").run(String(req.params.id));
      bumpVersion(db);
    })();
    res.status(204).end();
  });
  if (config.adminDir) app.use(express.static(config.adminDir));
  app.use((_req, _res, next) => next(bad(404, "Endpoint not found")));
  app.use(
    (
      error: Error & { status?: number; code?: string },
      _req: Request,
      res: Response,
      _next: NextFunction,
    ) => {
      const status =
        error instanceof multer.MulterError ? 413 : (error.status ?? 500);
      if (status >= 500) console.error(error);
      res.status(status).json({
        error: status >= 500 ? "Internal server error" : error.message,
      });
    },
  );
  return { app, db, storage };
}
