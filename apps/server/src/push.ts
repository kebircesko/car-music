import type { Express } from "express";
import { z } from "zod";
import type { Db } from "./db.js";
// "Send to car": the panel marks a device, and the app picks the mark up while it is open.
// Marks are stored, so a car that is off now gets the songs when it comes back.
const deviceId = z.string().uuid();
const ONLINE_MS = 30_000;
type Push = { state: "waiting" | "sending" | "done"; baseline: string | null };
export function pushRoutes(app: Express, db: Db) {
  db.exec(
    "CREATE TABLE IF NOT EXISTS pushes (deviceId TEXT PRIMARY KEY, state TEXT NOT NULL, baseline TEXT)",
  );
  const seen = new Map<string, number>();
  const parse = <T>(schema: z.ZodType<T>, value: unknown): T => {
    const result = schema.safeParse(value);
    if (!result.success)
      throw Object.assign(new Error("Invalid request"), { status: 400 });
    return result.data;
  };
  const find = (id: string) =>
    db.prepare("SELECT state,baseline FROM pushes WHERE deviceId=?").get(id) as
      Push | undefined;
  const save = (id: string, state: Push["state"], baseline: string | null) =>
    db
      .prepare("INSERT OR REPLACE INTO pushes VALUES(?,?,?)")
      .run(id, state, baseline);
  app.get("/api/push", (_req, res) => {
    const devices = db
      .prepare(
        "SELECT id,name,downloadedSongs,totalSongs FROM devices ORDER BY lastSeenAt DESC",
      )
      .all() as { id: string }[];
    res.set("Cache-Control", "no-store").json(
      devices.map((d) => ({
        ...d,
        online: Date.now() - (seen.get(d.id) ?? 0) < ONLINE_MS,
        state: find(d.id)?.state ?? null,
      })),
    );
  });
  app.post("/api/push", (req, res) => {
    const data = parse(
      z.object({ deviceId, cancel: z.boolean().default(false) }),
      req.body,
    );
    if (!db.prepare("SELECT 1 FROM devices WHERE id=?").get(data.deviceId))
      throw Object.assign(new Error("Device not found"), { status: 404 });
    if (data.cancel)
      db.prepare("DELETE FROM pushes WHERE deviceId=?").run(data.deviceId);
    else save(data.deviceId, "waiting", null);
    res.status(204).end();
  });
  // The device repeats this while the app is open. A push is finished when its last completed
  // sync changes; comparing it with itself avoids trusting the clock of the head unit.
  app.post("/api/push/poll", (req, res) => {
    const data = parse(
      z.object({ deviceId, lastSyncAt: z.string().max(40) }),
      req.body,
    );
    seen.set(data.deviceId, Date.now());
    const push = find(data.deviceId);
    const start = push?.state === "waiting";
    if (start) save(data.deviceId, "sending", data.lastSyncAt);
    else if (push?.state === "sending" && push.baseline !== data.lastSyncAt)
      save(data.deviceId, "done", null);
    res.json({ start });
  });
}
