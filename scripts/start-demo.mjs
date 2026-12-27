// Local smoke-test server only. Creates a random temporary password, never production credentials.
import { createApp } from "../apps/server/dist/apps/server/src/app.js";
import { hashPassword } from "../apps/server/dist/apps/server/src/auth.js";
import { randomBytes } from "node:crypto";
import { mkdtemp, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
const root = await mkdtemp(join(tmpdir(), "car-music-smoke-"));
const password = randomBytes(24).toString("hex");
await writeFile(
  join(root, "credentials.json"),
  JSON.stringify({ username: "admin", password }),
  { mode: 0o600 },
);
const { app } = await createApp({
  storageDir: join(root, "storage"),
  user: "admin",
  passwordHash: hashPassword(password),
  jwtSecret: randomBytes(32).toString("hex"),
  refreshSecret: randomBytes(32).toString("hex"),
  origin: "http://localhost:5173",
});
app.listen(3000, "127.0.0.1", () =>
  console.log(
    `Local smoke server: http://localhost:3000. Credentials file: ${join(root, "credentials.json")}`,
  ),
);
