import type { Express, Request, Response } from "express";
import type { Db } from "./db.js";
import { bumpVersion, version } from "./db.js";
import { LocalStorage, sha256File } from "./storage.js";
import { randomUUID, randomBytes } from "node:crypto";
import { createWriteStream } from "node:fs";
import {
  mkdtemp,
  readFile,
  stat,
  rm,
  copyFile,
  unlink,
} from "node:fs/promises";
import { join } from "node:path";
import { pipeline } from "node:stream/promises";
import { ZipFile } from "yazl";
import * as yauzl from "yauzl";
import multer from "multer";
import { z } from "zod";
import { parseFile } from "music-metadata";
const keySchema = z
  .string()
  .regex(/^[a-zA-Z0-9][a-zA-Z0-9.-]{0,150}$/)
  .refine((v) => v !== ".." && v !== ".");
const songSchema = z.object({
  id: z.string().uuid(),
  title: z.string().max(300),
  artist: z.string().max(300),
  album: z.string().max(300),
  duration: z.number().positive(),
  size: z
    .number()
    .int()
    .positive()
    .max(100 * 1024 * 1024),
  sha256: z.string().regex(/^[a-f0-9]{64}$/),
  filename: keySchema,
  artwork: keySchema.nullable(),
  loudnessGainDb: z.number().min(-24).max(6).nullable().optional(),
});
const manifestSchema = z.object({
  format: z.literal("car-music-backup"),
  formatVersion: z.literal(1),
  songs: z.array(songSchema).max(2000),
  playlists: z
    .array(
      z.object({
        id: z.string().uuid(),
        name: z.string().min(1).max(100),
        songIds: z.array(z.string().uuid()).max(2000),
      }),
    )
    .max(2000),
});
export function backupRoutes(
  db: Db,
  storage: LocalStorage,
  tempDir: string,
  onSong: (id: string) => void,
) {
  const tickets = new Map<string, number>();
  const failure = (message: string) =>
    Object.assign(new Error(message), { status: 400 });
  const upload = multer({
    dest: tempDir,
    limits: { files: 1, fileSize: 20 * 1024 * 1024 * 1024, fields: 0 },
  });
  async function extract(path: string, staging: string) {
    await new Promise<void>((resolve, reject) => {
      yauzl.open(
        path,
        { lazyEntries: true, validateEntrySizes: true },
        (error, zip) => {
          if (error || !zip) {
            reject(failure("Invalid backup ZIP"));
            return;
          }
          let bytes = 0,
            entries = 0;
          const names = new Set<string>();
          const fail = (e: unknown) => {
            zip.close();
            reject(e);
          };
          zip.on("error", fail);
          zip.on("end", resolve);
          zip.on("entry", (entry: yauzl.Entry) => {
            void (async () => {
              const name = entry.fileName;
              if (
                ++entries > 5001 ||
                names.has(name) ||
                entry.isEncrypted() ||
                ((entry.externalFileAttributes >>> 16) & 0xf000) === 0xa000 ||
                !(
                  name === "manifest.json" ||
                  /^music\/[a-zA-Z0-9][a-zA-Z0-9.-]{0,150}$/.test(name)
                )
              )
                throw failure("Unsafe backup entry");
              names.add(name);
              bytes += entry.uncompressedSize;
              if (
                bytes > 10 * 1024 * 1024 * 1024 ||
                entry.uncompressedSize >
                  (name === "manifest.json"
                    ? 5 * 1024 * 1024
                    : 100 * 1024 * 1024)
              )
                throw failure("Backup exceeds storage limits");
              const input = await new Promise<NodeJS.ReadableStream>(
                (yes, no) =>
                  zip.openReadStream(entry, (err, stream) =>
                    err || !stream ? no(err) : yes(stream),
                  ),
              );
              await pipeline(
                input,
                createWriteStream(
                  join(
                    staging,
                    name === "manifest.json" ? name : name.substring(6),
                  ),
                  { flags: "wx" },
                ),
              );
              zip.readEntry();
            })().catch(fail);
          });
          zip.readEntry();
        },
      );
    });
  }
  const download = async (req: Request, res: Response) => {
    const ticket = String(req.query.ticket ?? "");
    const expires = tickets.get(ticket);
    tickets.delete(ticket);
    if (!expires || expires < Date.now()) {
      res.status(401).json({ error: "Backup link expired; create a new one" });
      return;
    }
    const songs = db
      .prepare("SELECT * FROM songs WHERE deleted=0 ORDER BY id")
      .all() as z.infer<typeof songSchema>[];
    const lists = db.prepare("SELECT * FROM playlists ORDER BY id").all() as {
      id: string;
      name: string;
    }[];
    const playlists = lists.map((list) => ({
      ...list,
      songIds: (
        db
          .prepare(
            "SELECT ps.songId FROM playlist_songs ps JOIN songs s ON s.id=ps.songId WHERE ps.playlistId=? AND s.deleted=0 ORDER BY position",
          )
          .all(list.id) as { songId: string }[]
      ).map((s) => s.songId),
    }));
    const archive = new ZipFile();
    const metadata = {
      format: "car-music-backup",
      formatVersion: 1,
      createdAt: new Date().toISOString(),
      manifestVersion: version(db),
      songs,
      playlists,
    };
    archive.addBuffer(Buffer.from(JSON.stringify(metadata)), "manifest.json");
    const files = new Set(
      songs.flatMap((s) => [s.filename, ...(s.artwork ? [s.artwork] : [])]),
    );
    for (const name of files)
      archive.addFile(storage.path(name), `music/${name}`, { compress: false });
    res.set({
      "Content-Type": "application/zip",
      "Content-Disposition": `attachment; filename="Car-Music-backup-${new Date().toISOString().slice(0, 10)}.zip"`,
      "Cache-Control": "no-store",
      "Referrer-Policy": "no-referrer",
    });
    archive.on("error", () => res.destroy());
    res.on("close", () =>
      (archive.outputStream as import("node:stream").Readable).destroy(),
    );
    archive.outputStream.pipe(res);
    archive.end();
  };
  function install(app: Express) {
    app.post("/api/backups/ticket", (_req, res) => {
      for (const [key, expiration] of tickets)
        if (expiration < Date.now()) tickets.delete(key);
      if (tickets.size > 100) tickets.clear();
      const ticket = randomBytes(32).toString("hex");
      tickets.set(ticket, Date.now() + 120000);
      res
        .set("Cache-Control", "no-store")
        .json({ url: `/api/backups/download?ticket=${ticket}` });
    });
    app.post(
      "/api/backups/restore",
      upload.single("backup"),
      async (req, res) => {
        if (!req.file) throw failure("Choose a Car Music backup ZIP");
        const staging = await mkdtemp(join(tempDir, "restore-"));
        const committed: string[] = [];
        try {
          await extract(req.file.path, staging);
          const parsed = manifestSchema.safeParse(
            JSON.parse(await readFile(join(staging, "manifest.json"), "utf8")),
          );
          if (!parsed.success)
            throw failure("Unsupported or invalid backup manifest");
          const data = parsed.data;
          if (
            new Set(data.songs.map((s) => s.id)).size !== data.songs.length ||
            new Set(data.songs.map((s) => s.sha256)).size !==
              data.songs.length ||
            new Set(data.playlists.map((s) => s.id)).size !==
              data.playlists.length
          )
            throw failure("Duplicate backup records");
          const ids = new Set(data.songs.map((s) => s.id));
          for (const list of data.playlists)
            if (
              new Set(list.songIds).size !== list.songIds.length ||
              list.songIds.some((id) => !ids.has(id))
            )
              throw failure("Invalid backup playlist");
          for (const song of data.songs) {
            const path = join(staging, song.filename);
            if (
              (await sha256File(path)) !== song.sha256 ||
              (await stat(path)).size !== song.size
            )
              throw failure("Backup audio checksum mismatch");
            const audio = await parseFile(path, { duration: true });
            if (
              audio.format.container !== "MPEG" ||
              !audio.format.codec?.includes("Layer 3") ||
              !(audio.format.duration! > 0)
            )
              throw failure("Invalid backup MP3");
            if (
              song.artwork &&
              (await readFile(join(staging, song.artwork))).length >
                2 * 1024 * 1024
            )
              throw failure("Backup artwork too large");
          }
          const mappings = new Map<string, string>();
          const staged = new Map<
            string,
            { filename: string; artwork: string | null }
          >();
          for (const song of data.songs) {
            const sameId = db
              .prepare("SELECT sha256 FROM songs WHERE id=?")
              .get(song.id) as { sha256: string } | undefined;
            if (sameId && sameId.sha256 !== song.sha256)
              throw failure("Song ID conflicts with existing library");
            const match = db
              .prepare("SELECT id,filename FROM songs WHERE sha256=?")
              .get(song.sha256) as { id: string; filename: string } | undefined;
            const id = match?.id ?? song.id;
            mappings.set(song.id, id);
            const filename = `${randomUUID()}.mp3`;
            await copyFile(
              join(staging, song.filename),
              storage.path(filename),
            );
            committed.push(filename);
            const artwork = song.artwork
              ? `${randomUUID()}${song.artwork.endsWith(".png") ? ".png" : ".jpg"}`
              : null;
            if (artwork) {
              await copyFile(
                join(staging, song.artwork!),
                storage.path(artwork),
              );
              committed.push(artwork);
            }
            staged.set(id, { filename, artwork });
          }
          db.transaction(() => {
            const v = bumpVersion(db),
              now = new Date().toISOString();
            for (const song of data.songs) {
              const id = mappings.get(song.id)!,
                files = staged.get(id)!;
              db.prepare(
                "INSERT INTO songs(id,title,artist,album,duration,size,sha256,version,updatedAt,filename,artwork,deleted,loudnessGainDb) VALUES(?,?,?,?,?,?,?,?,?,?,?,0,?) ON CONFLICT(id) DO UPDATE SET title=excluded.title,artist=excluded.artist,album=excluded.album,filename=excluded.filename,artwork=excluded.artwork,deleted=0,loudnessGainDb=COALESCE(excluded.loudnessGainDb,songs.loudnessGainDb),version=excluded.version,updatedAt=excluded.updatedAt",
              ).run(
                id,
                song.title,
                song.artist,
                song.album,
                song.duration,
                song.size,
                song.sha256,
                v,
                now,
                files.filename,
                files.artwork,
                song.loudnessGainDb ?? null,
              );
            }
            for (const list of data.playlists) {
              db.prepare(
                "INSERT INTO playlists(id,name,updatedAt) VALUES(?,?,?) ON CONFLICT(id) DO UPDATE SET name=excluded.name,updatedAt=excluded.updatedAt",
              ).run(list.id, list.name, now);
              db.prepare("DELETE FROM playlist_songs WHERE playlistId=?").run(
                list.id,
              );
              list.songIds.forEach((id, index) =>
                db
                  .prepare("INSERT INTO playlist_songs VALUES(?,?,?)")
                  .run(list.id, mappings.get(id), index),
              );
            }
          })();
          committed.length = 0;
          for (const id of mappings.values()) onSong(id);
          res.json({
            restoredSongs: data.songs.length,
            restoredPlaylists: data.playlists.length,
            version: version(db),
            mode: "merge",
          });
        } catch (error) {
          if (
            error instanceof SyntaxError ||
            (error as NodeJS.ErrnoException).code === "ENOENT"
          )
            throw failure("Incomplete or invalid backup");
          throw error;
        } finally {
          await Promise.all(committed.map((key) => storage.remove(key)));
          await rm(staging, { recursive: true, force: true });
          await unlink(req.file.path).catch(() => {});
        }
      },
    );
  }
  return { install, download };
}
