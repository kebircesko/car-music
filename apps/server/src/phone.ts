import type { Express } from "express";
import { z } from "zod";
import { createHash } from "node:crypto";
import type { Db } from "./db.js";
import type { MusicStorage } from "./storage.js";
// A phone offers the list of its songs; nothing is sent until the panel asks for it.
// Kept in memory only: the phone repeats its offer whenever the server does not know it.
const song = z.object({
  key: z.string().min(1).max(100),
  title: z.string().max(300),
  artist: z.string().max(300),
  size: z.number().int().positive(),
  print: z.string().regex(/^[a-f0-9]{64}$/),
});
type Song = z.infer<typeof song>;
type Phone = {
  name: string;
  songs: Map<string, Song>;
  wanted: Set<string>;
  failed: Map<string, string>;
  lastSeen: number;
};
const deviceId = z.string().uuid();
const ONLINE_MS = 30_000;
async function middlePrint(storage: MusicStorage, key: string, size: number) {
  const start = Math.floor(size / 2);
  const hash = createHash("sha256");
  for await (const chunk of storage.stream(key, start, start + 65535))
    hash.update(chunk);
  return hash.digest("hex");
}
export function phoneRoutes(app: Express, db: Db, storage: MusicStorage) {
  const phones = new Map<string, Phone>();
  const parse = <T>(schema: z.ZodType<T>, value: unknown): T => {
    const result = schema.safeParse(value);
    if (!result.success)
      throw Object.assign(new Error("Invalid request"), { status: 400 });
    return result.data;
  };
  const known = (id: string) => {
    const phone = phones.get(id);
    if (!phone)
      throw Object.assign(new Error("Phone not connected"), { status: 404 });
    return phone;
  };
  // Same size and same 64 KB in the middle: certain enough without the phone reading every
  // file completely. The upload itself still compares SHA-256.
  const prints = new Map<string, string>();
  async function inLibrary(songs: Song[]) {
    const rows = new Map<number, { id: string; filename: string }[]>();
    for (const row of db
      .prepare("SELECT id,filename,size FROM songs WHERE deleted=0")
      .all() as { id: string; filename: string; size: number }[])
      rows.set(row.size, [...(rows.get(row.size) ?? []), row]);
    const found = new Set<string>();
    for (const s of songs)
      for (const row of rows.get(s.size) ?? []) {
        let print = prints.get(row.id);
        if (!print) {
          print = await middlePrint(storage, row.filename, s.size).catch(
            () => "",
          );
          prints.set(row.id, print);
        }
        if (print === s.print) found.add(s.key);
      }
    return found;
  }
  app.post("/api/phone/offer", (req, res) => {
    const data = parse(
      z.object({
        deviceId,
        name: z.string().trim().min(1).max(120),
        songs: z.array(song).max(5000),
      }),
      req.body,
    );
    const songs = new Map(data.songs.map((s) => [s.key, s]));
    const old = phones.get(data.deviceId);
    if (!old && phones.size >= 20) {
      const [oldest] = [...phones].sort(
        (a, b) => a[1].lastSeen - b[1].lastSeen,
      );
      phones.delete(oldest[0]);
    }
    phones.set(data.deviceId, {
      name: data.name,
      songs,
      wanted: new Set([...(old?.wanted ?? [])].filter((k) => songs.has(k))),
      failed: new Map([...(old?.failed ?? [])].filter(([k]) => songs.has(k))),
      lastSeen: Date.now(),
    });
    res.status(204).end();
  });
  app.get("/api/phone/wanted", (req, res) => {
    const phone = known(parse(deviceId, req.query.deviceId));
    phone.lastSeen = Date.now();
    res.set("Cache-Control", "no-store").json({ wanted: [...phone.wanted] });
  });
  app.post("/api/phone/done", (req, res) => {
    const data = parse(
      z.object({
        deviceId,
        key: z.string().max(100),
        error: z.string().max(300).optional(),
      }),
      req.body,
    );
    const phone = known(data.deviceId);
    phone.lastSeen = Date.now();
    if (phone.wanted.delete(data.key) && data.error !== undefined)
      phone.failed.set(data.key, data.error);
    res.status(204).end();
  });
  app.get("/api/phone/offers", async (_req, res) => {
    const offers = await Promise.all(
      [...phones].map(async ([id, phone]) => {
        const all = [...phone.songs.values()];
        const present = await inLibrary(all);
        const songs = all
          .filter((s) => phone.wanted.has(s.key) || !present.has(s.key))
          .map((s) => ({
            ...s,
            queued: phone.wanted.has(s.key),
            error: phone.failed.get(s.key) ?? null,
          }));
        return {
          deviceId: id,
          name: phone.name,
          online: Date.now() - phone.lastSeen < ONLINE_MS,
          total: all.length,
          songs,
        };
      }),
    );
    res.set("Cache-Control", "no-store").json(offers);
  });
  app.post("/api/phone/request", (req, res) => {
    const data = parse(
      z.object({
        deviceId,
        keys: z.array(z.string().max(100)).max(5000),
        cancel: z.boolean().default(false),
      }),
      req.body,
    );
    const phone = known(data.deviceId);
    if (data.cancel) phone.wanted.clear();
    for (const key of data.keys)
      if (phone.songs.has(key)) {
        phone.failed.delete(key);
        phone.wanted.add(key);
      }
    res.status(204).end();
  });
}
