import { resolve } from "node:path";
import { createApp } from "./app.js";
const required = [
  "ADMIN_USER",
  "ADMIN_PASSWORD_HASH",
  "JWT_SECRET",
  "REFRESH_SECRET",
];
for (const key of required)
  if (!process.env[key])
    throw new Error(`Missing ${key}: configure .env first`);
if (
  process.env.JWT_SECRET!.length < 32 ||
  process.env.REFRESH_SECRET!.length < 32 ||
  process.env.JWT_SECRET === process.env.REFRESH_SECRET
)
  throw new Error("Use independent random secrets of at least 32 characters");
if (process.env.STORAGE_DRIVER && process.env.STORAGE_DRIVER !== "local")
  throw new Error(
    "Only local storage is implemented; configure a private cloud adapter before changing STORAGE_DRIVER",
  );
const { app, db } = await createApp({
  storageDir: resolve(process.env.STORAGE_DIR ?? "../../storage"),
  user: process.env.ADMIN_USER!,
  passwordHash: process.env.ADMIN_PASSWORD_HASH!,
  jwtSecret: process.env.JWT_SECRET!,
  refreshSecret: process.env.REFRESH_SECRET!,
  origin: process.env.ADMIN_ORIGIN ?? "http://localhost:5173",
  maxFileMb: Number(process.env.MAX_FILE_MB ?? 100),
  adminDir: resolve("../admin/dist"),
  trustProxy: process.env.TRUST_PROXY === "1",
});
const server = app.listen(
  Number(process.env.PORT ?? 3000),
  process.env.HOST ?? "127.0.0.1",
  () =>
    console.log(
      `Car Music është gati. Hape panelin: http://localhost:${process.env.PORT ?? 3000}`,
    ),
);
for (const signal of ["SIGINT", "SIGTERM"])
  process.on(signal, () =>
    server.close(() => {
      db.close();
      process.exit(0);
    }),
  );
