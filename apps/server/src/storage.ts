import { createReadStream } from "node:fs";
import { mkdir, rename, unlink, stat } from "node:fs/promises";
import { join } from "node:path";
import { createHash } from "node:crypto";
import type { ReadStream } from "node:fs";
// Keep cloud objects private. Future drivers must support durable commit and byte ranges.
export interface MusicStorage {
  commit(temp: string, key: string): Promise<void>;
  remove(key: string): Promise<void>;
  size(key: string): Promise<number>;
  stream(key: string, start?: number, end?: number): ReadStream;
}
export class LocalStorage implements MusicStorage {
  constructor(readonly root: string) {}
  path(key: string) {
    if (key === "." || key === ".." || !/^[a-zA-Z0-9.-]+$/.test(key))
      throw new Error("Invalid storage key");
    return join(this.root, key);
  }
  async init() {
    await mkdir(this.root, { recursive: true });
  }
  async commit(temp: string, key: string) {
    await rename(temp, this.path(key));
  }
  async remove(key: string) {
    await unlink(this.path(key)).catch(() => {});
  }
  async size(key: string) {
    return (await stat(this.path(key))).size;
  }
  stream(key: string, start?: number, end?: number) {
    return createReadStream(this.path(key), { start, end });
  }
}
export async function sha256File(path: string) {
  const hash = createHash("sha256");
  for await (const chunk of createReadStream(path)) hash.update(chunk);
  return hash.digest("hex");
}
