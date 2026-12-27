import { execFile } from "node:child_process";
import { promisify } from "node:util";
import type { Db } from "./db.js";
import { bumpVersion } from "./db.js";
import type { LocalStorage } from "./storage.js";
const run = promisify(execFile);
export function normalizationGain(integrated: number, peak: number) {
  if (!Number.isFinite(integrated) || !Number.isFinite(peak)) return 0;
  return Math.max(-24, Math.min(6, -16 - integrated, -1.5 - peak));
}
export async function analyzeLoudness(path: string) {
  const { stderr } = await run(
    "ffmpeg",
    [
      "-nostdin",
      "-hide_banner",
      "-nostats",
      "-threads",
      "1",
      "-i",
      path,
      "-vn",
      "-af",
      "loudnorm=I=-16:TP=-1.5:LRA=11:print_format=json",
      "-f",
      "null",
      "-",
    ],
    { timeout: 120_000, maxBuffer: 1024 * 1024 },
  );
  const block = /\{\s*"input_i"[\s\S]*?\}/.exec(stderr)?.[0];
  if (!block) throw new Error("Loudness measurement unavailable");
  const values = JSON.parse(block);
  return normalizationGain(Number(values.input_i), Number(values.input_tp));
}
export function loudnessQueue(db: Db, storage: LocalStorage, enabled: boolean) {
  const queue: string[] = [];
  const scheduled = new Set<string>();
  let running = false;
  async function drain() {
    if (running) return;
    running = true;
    try {
      while (queue.length) {
        const id = queue.shift()!;
        const song = db
          .prepare(
            "SELECT filename FROM songs WHERE id=? AND deleted=0 AND loudnessGainDb IS NULL",
          )
          .get(id) as { filename: string } | undefined;
        if (!song) continue;
        try {
          const gain = await analyzeLoudness(storage.path(song.filename));
          db.transaction(() => {
            const current = db
              .prepare(
                "SELECT id FROM songs WHERE id=? AND deleted=0 AND loudnessGainDb IS NULL",
              )
              .get(id);
            if (current)
              db.prepare(
                "UPDATE songs SET loudnessGainDb=?,version=?,updatedAt=? WHERE id=?",
              ).run(gain, bumpVersion(db), new Date().toISOString(), id);
          })();
        } catch {
          // Missing FFmpeg or malformed audio must never prevent playback/upload.
          if (process.env.NODE_ENV !== "test")
            console.warn("Loudness analysis unavailable", id);
        }
      }
    } finally {
      running = false;
    }
  }
  return (id: string) => {
    if (enabled && !scheduled.has(id)) {
      scheduled.add(id);
      queue.push(id);
      void drain();
    }
  };
}
