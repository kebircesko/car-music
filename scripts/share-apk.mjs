import { createServer } from "node:http";
import { createReadStream, statSync } from "node:fs";
import { stat } from "node:fs/promises";
import { resolve } from "node:path";
import { networkInterfaces } from "node:os";
const apk = resolve("apps/android/app/build/outputs/apk/car/app-car.apk");
try {
  await stat(apk);
} catch {
  throw Error(
    "APK nuk ekziston ende. Ndërtoje me bash scripts/build-android.sh",
  );
}
const html =
  '<!doctype html><html lang="sq"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Car Music · APK</title><style>body{background:#080d1b;color:white;font:22px system-ui;max-width:700px;margin:40px auto;padding:25px}a{display:inline-block;background:#00004e;color:white;padding:22px;border-radius:12px}li{margin:20px 0}</style><h1>♫ Car Music</h1><p>Instalo aplikacionin në autoradion tënde. Android 8.0 ose më i ri.</p><a href="/Car-Music-debug.apk">Shkarko APK-në</a><ol><li>Pas shkarkimit, hape skedarin APK.</li><li>Lejo instalimin nga ky shfletues kur Android ta kërkojë.</li><li>Hape Car Music → Cilësimet dhe vendos adresën e backend-it (porta 3000), përdoruesin dhe fjalëkalimin që ke konfiguruar.</li><li>Sinkronizo këngët. Pasi të shkarkohen, luaji pa internet.</li></ol><p>Kjo faqe shpërndan vetëm APK-në. Nuk shpërndan këngët ose kredencialet.</p></html>';
const port = Number(process.env.APK_PORT ?? 8080);
const server = createServer((req, res) => {
  if (req.method !== "GET" && req.method !== "HEAD") {
    res.writeHead(405).end();
    return;
  }
  if (req.url === "/") {
    res.writeHead(200, {
      "Content-Type": "text/html; charset=utf-8",
      "Cache-Control": "no-store",
      "Content-Security-Policy":
        "default-src 'none'; style-src 'unsafe-inline'",
    });
    res.end(req.method === "HEAD" ? undefined : html);
    return;
  }
  if (req.url !== "/Car-Music-debug.apk") {
    res.writeHead(404).end();
    return;
  }
  let size;
  try {
    size = statSync(apk).size;
  } catch {
    res.writeHead(503).end("APK nuk është gati. Provo përsëri.");
    return;
  }
  res.writeHead(200, {
    "Content-Type": "application/vnd.android.package-archive",
    "Content-Length": size,
    "Content-Disposition": 'attachment; filename="Car-Music-debug.apk"',
    "Cache-Control": "no-store",
    "X-Content-Type-Options": "nosniff",
  });
  if (req.method === "HEAD") {
    res.end();
    return;
  }
  const stream = createReadStream(apk);
  stream.on("error", () => res.destroy());
  res.on("close", () => stream.destroy());
  stream.pipe(res);
});
server.listen(port, "0.0.0.0", () => {
  console.log(
    "Shpërndarja e APK-së u nis. Lidhu në të njëjtin Wi-Fi/hotspot dhe hape një nga adresat:",
  );
  for (const values of Object.values(networkInterfaces()))
    for (const item of values ?? [])
      if (item.family === "IPv4" && !item.internal)
        console.log(`http://${item.address}:${port}`);
  console.log(
    "Vetëm për rrjetin tënd lokal. Ndaloje me Ctrl+C pas instalimit.",
  );
});
