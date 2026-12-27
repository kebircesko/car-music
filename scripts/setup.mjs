import { existsSync } from "node:fs";
import { writeFile } from "node:fs/promises";
import { randomBytes, scryptSync } from "node:crypto";
import { resolve } from "node:path";
const path = resolve("apps/server/.env");
if (existsSync(path))
  throw Error(".env ekziston tashmë; ndryshoje vetë, nuk do ta mbishkruaj.");
if (!process.stdin.isTTY)
  throw Error(
    "Ekzekutoje në terminal interaktiv. Fjalëkalimi nuk dërgohet në chat.",
  );
process.stdout.write(
  "Zgjidh fjalëkalimin admin (minimumi 12 karaktere, nuk shfaqet): ",
);
process.stdin.setRawMode(true);
process.stdin.resume();
let password = "";
let done = false;
process.stdin.on("data", async (buffer) => {
  if (done) return;
  for (const char of buffer.toString()) {
    if (char === "\u0003") {
      process.stdin.setRawMode(false);
      process.exit(1);
    }
    if (char === "\r" || char === "\n") {
      done = true;
      process.stdin.setRawMode(false);
      if (password.length < 12) {
        console.error("\nDuhet të paktën 12 karaktere. Provo përsëri.");
        process.exit(1);
      }
      const salt = randomBytes(16).toString("hex");
      const hash = scryptSync(password, salt, 64).toString("hex");
      password = "";
      const content = `PORT=3000\nHOST=0.0.0.0\nADMIN_USER=admin\nADMIN_PASSWORD_HASH=${salt}:${hash}\nJWT_SECRET=${randomBytes(32).toString("hex")}\nREFRESH_SECRET=${randomBytes(32).toString("hex")}\nADMIN_ORIGIN=http://localhost:5173\nSTORAGE_DIR=../../storage\nMAX_FILE_MB=100\nSTORAGE_DRIVER=local\nTRUST_PROXY=0\n`;
      await writeFile(path, content, { mode: 0o600, flag: "wx" });
      console.log("\nKonfigurimi u ruajt privatisht. Përdoruesi: admin.");
      console.log(
        "Backend-i do të jetë i arritshëm nga Wi-Fi lokal (porta 3000), me autentikim.",
      );
      console.log("Nise me npm run dev:server, panelin me npm run dev:admin.");
      process.exit(0);
    }
    if (char === "\u007f") password = password.slice(0, -1);
    else if (char >= " ") password += char;
  }
});
