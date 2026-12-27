// Isolated browser verification; never uses the user's library or credentials.
import { chromium } from "@playwright/test";
import { createServer as createViteServer } from "vite";
import { createApp } from "../apps/server/dist/apps/server/src/app.js";
import { hashPassword } from "../apps/server/dist/apps/server/src/auth.js";
import { mkdtemp, readFile, rm, mkdir, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join, resolve } from "node:path";
import { randomBytes, randomUUID } from "node:crypto";
import { execFileSync } from "node:child_process";
import assert from "node:assert/strict";
process.env.NODE_ENV = "test";
const temp = await mkdtemp(join(tmpdir(), "car-music-browser-"));
const password = randomBytes(24).toString("hex");
let service, vite, browser, db;
const report = {
  environment: "isolated Chromium browser with synthetic MP3s",
  androidDeviceTested: false,
  checks: [],
};
try {
  const created = await createApp({
    storageDir: join(temp, "storage"),
    user: "admin",
    passwordHash: hashPassword(password),
    jwtSecret: randomBytes(32).toString("hex"),
    refreshSecret: randomBytes(32).toString("hex"),
    origin: "http://127.0.0.1:5174",
    analyzeLoudness: false,
  });
  db = created.db;
  service = await new Promise((yes) => {
    const server = created.app.listen(3400, "127.0.0.1", () => yes(server));
  });
  const login = await fetch("http://127.0.0.1:3400/api/auth/login", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ username: "admin", password }),
  });
  const tokens = await login.json();
  const call = async (path, body) => {
    const response = await fetch("http://127.0.0.1:3400/api" + path, {
      method: body ? "POST" : "GET",
      headers: {
        Authorization: `Bearer ${tokens.accessToken}`,
        ...(body && !(body instanceof FormData)
          ? { "Content-Type": "application/json" }
          : {}),
      },
      body:
        body instanceof FormData
          ? body
          : body
            ? JSON.stringify(body)
            : undefined,
    });
    assert.ok(response.ok, `${path}: ${response.status}`);
    return response.status === 204 ? null : response.json();
  };
  const fixtures = [];
  for (let i = 0; i < 2; i++) {
    const path = join(temp, `${i}.mp3`);
    execFileSync("ffmpeg", [
      "-v",
      "error",
      "-f",
      "lavfi",
      "-i",
      `sine=frequency=${440 + i * 200}:duration=2`,
      "-c:a",
      "libmp3lame",
      "-metadata",
      `title=Demo ${i}`,
      path,
    ]);
    fixtures.push(await readFile(path));
  }
  const form = new FormData();
  form.append(
    "files",
    new Blob([fixtures[0]], { type: "audio/mpeg" }),
    "first.mp3",
  );
  const first = await call("/songs/upload", form);
  const playlist = await call("/playlists", {
    name: "Road test",
    songIds: [first.uploaded[0].song.id],
  });
  vite = await createViteServer({
    configFile: resolve("apps/admin/vite.config.ts"),
    root: resolve("apps/admin"),
    server: {
      host: "127.0.0.1",
      port: 5174,
      strictPort: true,
      proxy: { "/api": "http://127.0.0.1:3400" },
    },
  });
  await vite.listen();
  browser = await chromium.launch({
    executablePath: "/usr/bin/google-chrome",
    headless: true,
    args: ["--no-sandbox", "--autoplay-policy=no-user-gesture-required"],
  });
  const page = await browser.newPage({
    viewport: { width: 1440, height: 1000 },
    acceptDownloads: true,
  });
  const errors = [];
  page.on("pageerror", (e) => errors.push(e.message));
  await page.goto("http://127.0.0.1:5174");
  await page.getByLabel("Përdoruesi").fill("admin");
  await page.getByLabel("Fjalëkalimi").fill(password);
  await page.getByRole("button", { name: "Hyr në panel" }).click();
  await page
    .getByRole("heading", { name: "Biblioteka", exact: true })
    .waitFor();
  report.checks.push("admin login");
  await page.locator(".upload input[type=file]").setInputFiles([
    { name: "Existing.mp3", mimeType: "audio/mpeg", buffer: fixtures[0] },
    { name: "Same-content.mp3", mimeType: "audio/mpeg", buffer: fixtures[0] },
    { name: "New.mp3", mimeType: "audio/mpeg", buffer: fixtures[1] },
  ]);
  await page.getByText("✓ 1 këngë të reja u shtuan · 2 ekzistonin").waitFor();
  report.checks.push("upload starts immediately; duplicates skipped by server");
  await mkdir(".tooling/ui-0.4", { recursive: true });
  await page.screenshot({
    animations: "disabled",
    path: ".tooling/ui-0.4/upload-direct.png",
    fullPage: true,
  });
  await page
    .locator(".stats article strong")
    .first()
    .filter({ hasText: "2" })
    .waitFor();
  await page.locator("thead input[type=checkbox]").check();
  await page.getByRole("button", { name: "Ndrysho së bashku" }).click();
  await page.getByLabel("Ndrysho artistin").check();
  await page.getByPlaceholder("Artisti", { exact: true }).fill("QA Artist");
  await page.getByLabel("Ndrysho albumin").check();
  await page.getByPlaceholder("Albumi (mund të lihet bosh)").fill("Road Album");
  await page.locator(".modal select").first().selectOption(playlist.id);
  await page
    .getByRole("button", { name: "Ruaj ndryshimet", exact: true })
    .click();
  await page.locator(".modal").waitFor({ state: "hidden" });
  const manifest = await call("/sync/manifest");
  assert.equal(manifest.songs.length, 2);
  assert.ok(
    manifest.songs.every(
      (s) => s.artist === "QA Artist" && s.album === "Road Album",
    ),
  );
  assert.equal(manifest.playlists[0].songIds.length, 2);
  report.checks.push("bulk metadata and playlist updates");
  await page
    .getByRole("button", { name: "Ndrysho", exact: true })
    .first()
    .click();
  const png = Buffer.from(
    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+j4i8AAAAASUVORK5CYII=",
    "base64",
  );
  await page
    .locator(".modal input[type=file]")
    .setInputFiles({ name: "cover.png", mimeType: "image/png", buffer: png });
  await page
    .getByRole("button", { name: "Ruaj ndryshimet", exact: true })
    .click();
  await page.locator(".modal").waitFor({ state: "hidden" });
  report.checks.push("cover upload");
  await page.screenshot({
    animations: "disabled",
    path: ".tooling/ui-0.4/library.png",
    fullPage: true,
  });
  await call("/devices/report", {
    id: randomUUID(),
    name: "QA pajisje e simuluar",
    appVersion: "0.4.0",
    androidVersion: 35,
    downloadedSongs: 2,
    totalSongs: 2,
    downloadedBytes: fixtures.reduce((a, b) => a + b.length, 0),
    totalBytes: fixtures.reduce((a, b) => a + b.length, 0),
    lastSyncAt: new Date().toISOString(),
  });
  await page.getByRole("button", { name: "▣ Pajisjet" }).click();
  await page.getByRole("heading", { name: "QA pajisje e simuluar" }).waitFor();
  await page.screenshot({
    animations: "disabled",
    path: ".tooling/ui-0.4/devices.png",
    fullPage: true,
  });
  report.checks.push("simulated device report visible");
  await page.getByRole("button", { name: "↓ Backup / Restore" }).click();
  const downloadEvent = page.waitForEvent("download");
  await page.getByRole("button", { name: "↓ Shkarko backup" }).click();
  const download = await downloadEvent;
  assert.ok(download.suggestedFilename().endsWith(".zip"));
  const backup = join(temp, "roundtrip.zip");
  await download.saveAs(backup);
  assert.equal(await download.failure(), null);
  page.on("dialog", (dialog) => dialog.accept());
  await page.locator(".tool-actions input[type=file]").setInputFiles(backup);
  await page.getByText("U rikthyen 2 këngë dhe 1 lista.").waitFor();
  report.checks.push("native browser ZIP download and restore");
  await page.screenshot({
    animations: "disabled",
    path: ".tooling/ui-0.4/backup.png",
    fullPage: true,
  });
  await page.setViewportSize({ width: 390, height: 844 });
  await page.screenshot({
    animations: "disabled",
    path: ".tooling/ui-0.4/mobile.png",
    fullPage: true,
  });
  assert.deepEqual(errors, []);
  report.checks.push("desktop/mobile layout and no browser exceptions");
  await writeFile(
    ".tooling/ui-0.4/report.json",
    JSON.stringify(report, null, 2),
  );
  console.log(JSON.stringify(report));
} finally {
  await browser?.close();
  await vite?.close();
  await new Promise((yes) => (service ? service.close(yes) : yes()));
  db?.close();
  await rm(temp, { recursive: true, force: true });
}
