# Car Music

Aplikacion personal Android për MP3 offline në autoradio, me backend privat dhe panel administrimi. Monorepo Kotlin/Compose/Media3/Room/WorkManager + Express/TypeScript/SQLite + React/Vite/Tailwind/Axios.

**Pranimi i versionit të parë kërkon provën e plotë me të paktën 100 këngë reale të përdoruesit në autoradio. Testet automatike me skedarë të gjeneruar nuk janë testim në pajisje reale.** Shih [raportin e verifikimit](docs/verification.md) për çfarë është kryer konkretisht.

Versioni aktual **0.7.0**: [intro e animuar Kebir Çesko](docs/features-0.7.0.md).

Veçoritë e versionit 0.5.0: [timoni, playlistat automatike dhe hapësira](docs/features-0.5.0.md).

Versioni 0.4.0: [udhëzimi APK + adminpanel](docs/features-0.4.0.md).

## Struktura

```
apps/android/        Android native, minimum Android 8.0 (API 26)
apps/admin/          Paneli në shqip
apps/server/         API private dhe SQLite
packages/shared/     Tipat e manifestit
storage/music/       MP3 dhe kopertina; nuk futen në APK
scripts/             Ndërtim, shpërndarje Wi-Fi dhe verifikim biblioteke
docs/                Arkitekturë, testim, konfigurim dhe siguri
.tooling/            SDK/Gradle/cache lokale; nuk versionohen
```

## 1. Varësitë në Zorin OS / Ubuntu

Java 17 ose 21, Node.js 22+, npm, Android SDK 35 / build-tools 35.0.0, Gradle 8.11.1, `unzip`, `curl`. FFmpeg nevojitet për matjen e nivelit të zërit në këngë, testet e MP3 dhe verifikimin e këngëve reale. Mjedisi i kontrolluar kishte Java 21, Node 22 dhe FFmpeg; SDK/Gradle u vendosën në `.tooling/` pa ndryshuar instalimin e sistemit.

```bash
cd /home/kebir/Desktop/muzik_player_apk/car-music
npm ci
npm run build
```

Në një makinë tjetër, instalo SDK nga Android Studio ose [mjetet zyrtare Android](https://developer.android.com/studio#command-tools), pastaj:
Në një makinë tjetër, instalo SDK nga Android Studio ose [mjetet zyrtare Android](https://developer.android.com/studio#command-tools), pastaj:

```bash
sdkmanager 'platform-tools' 'platforms;android-35' 'build-tools;35.0.0'
sdkmanager --licenses
# Vendos shtegun real, mos kopjo verbërisht një shteg të makinës tjetër.
printf 'sdk.dir=%s\n' "$ANDROID_HOME" > apps/android/local.properties
```

Licencat SDK duhet të lexohen dhe pranohen nga personi që përgatit mjedisin. Projekti përmban Gradle Wrapper; nuk kërkon Gradle global pasi wrapper-i është krijuar.

## 2. Konfiguro backend-in

Mënyra më e shpejtë për hotspot/Wi-Fi lokal:

```bash
npm run setup
```

Zgjidh fjalëkalimin në terminal; nuk shfaqet dhe nuk duhet ta dërgosh në chat. Komanda krijon `.env` me leje 0600, përdorues `admin`, hash scrypt, sekrete të rastësishme dhe `HOST=0.0.0.0` për qasje nga autoradioja. Nëse `.env` ekziston, nuk e mbishkruan. Për konfigurim manual ose production:

```bash
cp apps/server/.env.example apps/server/.env
npm run password -w @car-music/server
openssl rand -hex 32
openssl rand -hex 32
```

Kopjo hash-in e gjeneruar në `ADMIN_PASSWORD_HASH`; dy sekretet e ndryshme në `JWT_SECRET` dhe `REFRESH_SECRET`. Mos vendos fjalëkalimin e thjeshtë në `.env`. Përdor fjalëkalim të paktën 12 karaktere. Pastaj kufizo leximin:

```bash
chmod 600 apps/server/.env
```

SQLite dhe dosjet krijohen automatikisht kur serveri niset. `STORAGE_DIR=../../storage` interpretohet nga `apps/server/`, sepse komandat npm të workspace nisen atje.

Për qasje nga autoradioja në Wi-Fi, ndrysho në `.env`:

```
HOST=0.0.0.0
PORT=3000
ADMIN_ORIGIN=http://localhost:5173
```

Kjo hap API-në në ndërfaqet e laptopit; këngët vazhdojnë të kërkojnë autentikim. Përdore HTTP vetëm për test lokal me APK debug. Për server të ekspozuar në internet përdor HTTPS dhe reverse proxy sipas [udhëzimit të deployment-it](docs/deployment.md).

## 3. Nise backend-in dhe panelin

Terminali 1:

```bash
npm run dev:server
```

Terminali 2:

```bash
npm run dev:admin
```

Hape `http://localhost:5173` në laptop. Për ta hapur panelin nga autoradioja, lidh laptopin dhe autoradion në të njëjtin rrjet dhe përdor `http://ADRESA-E-LAPTOPIT:5173` (p.sh. `http://10.153.227.12:5173`). Hyr me përdoruesin dhe fjalëkalimin e konfiguruar. Zgjidh ose tërhiq 100+ MP3 njëherësh. Mbaji faqen dhe laptopin të hapur deri sa serveri të përfundojë verifikimin. `100%` në ngarkim do të thotë që transferimi mbaroi; teksti tregon veçmas kur serveri po verifikon skedarët. Kufiri është 1.000 skedarë për kërkesë dhe 100 MB për skedar si parazgjedhje. Ngarkimi është streaming në disk, jo në RAM; prandaj biblioteka prej rreth 5 GB nuk futet e gjitha në memorie.

Paneli tregon numrin aktiv, madhësinë aktive, versionin e manifestit, kërkimin, ndryshimin e titullit/artistit/albumit, fshirjen dhe listat e këngëve. Në listat e këngëve, zgjedhja përcakton renditjen. Skedarët identikë njihen nga SHA-256 dhe nuk krijojnë dublikata.

Për nisje nga build-i:

```bash
npm run build
npm run start -w @car-music/server
```

## 4. Ndërto APK debug

Në këtë projekt, SDK/Gradle lokale:

```bash
bash scripts/build-android.sh
```

Ose SDK e jashtme dhe wrapper:

```bash
cd apps/android
export GRADLE_USER_HOME="$PWD/../../.tooling/gradle-home"
./gradlew testDebugUnitTest assembleDebug
```

Dalja: `apps/android/app/build/outputs/apk/debug/app-debug.apk`. APK nuk përmban këngë. Verifiko që komanda përfundon me `BUILD SUCCESSFUL`; prania e një skedari të vjetër nuk dëshmon build të ri.

Paneli i veturës shfaqet në krye të Tani luhet dhe Car mode, jashtë pjesës që lëviz me scroll: logo Ford nga SVG-ja e përdoruesit, shpejtësi GPS në km/h, datë dhe orë sipas pajisjes. Prek **Lejo vendndodhjen e saktë** dhe lejo lokacionin e saktë gjatë përdorimit; GPS-i i pajisjes duhet të jetë aktiv. Nuk kërkohet internet për këtë panel. Pa matje GPS të vlefshme gjatë 5 sekondave të fundit shfaqet `—`, jo shpejtësi e vjetër. Matjet ndalen kur paneli nuk shfaqet ose aplikacioni kalon në prapavijë. Shpejtësia vjen nga GPS-i, jo nga lidhja OBD/CAN e veturës.

## 5. Instalo pa USB, përmes Wi-Fi/hotspot

1. Lidhe laptopin dhe autoradion me të njëjtin hotspot të telefonit ose të njëjtin Wi-Fi. Nëse hotspot-i izolon pajisjet, përdor hotspot-in e laptopit ose një router që lejon komunikimin lokal.
2. Në laptop:

```bash
npm run share:apk
```

3. Komanda tregon adresat reale të laptopit, p.sh. `http://ADRESA-E-LAPTOPIT:8080`. Hape adresën e rrjetit përkatës në shfletuesin e autoradios. Mos përdor `localhost` në autoradio.
4. Prek **Shkarko APK-në**, hape skedarin dhe lejo instalimin nga ai shfletues kur Android ta kërkojë. Instalimi kryhet nga përdoruesi në pajisje.
5. Hape Car Music → Cilësimet. Vendos `http://ADRESA-E-LAPTOPIT:3000`, përdoruesin dhe fjalëkalimin e backend-it. **Porta 8080 është vetëm për APK; porta 3000 është për këngët.**
6. Hyr dhe sinkronizo. Hotspot-i Wi-Fi mund të shënohet si rrjet me pagesë; në atë rast aktivizo “Lejo shkarkimet në rrjet me pagesë” te Cilësimet.
7. Prit derisa të tregojë të paktën `100 / 100`, pastaj fik Wi-Fi/internetin dhe provo luajtjen offline.
8. Ndalo shpërndarjen e APK-së me `Ctrl+C` pasi të përfundojë instalimi.

Për të parë versionin Android të autoradios: Cilësimet → Rreth pajisjes / About device → Android version. Nëse është nën Android 8.0, kjo APK nuk instalohet dhe duhet ndryshuar përputhshmëria pas verifikimit të pajisjes.

Nëse firewall-i bllokon, lejo vetëm rrjetin lokal për portat 8080 dhe 3000 sipas [troubleshooting](docs/troubleshooting.md). Mos hap porta në internet për këtë transferim.

Nëse USB bëhet i disponueshëm më vonë:

```bash
.tooling/android-sdk/platform-tools/adb devices -l
.tooling/android-sdk/platform-tools/adb install -r apps/android/app/build/outputs/apk/debug/app-debug.apk
```

## 6. APK release i nënshkruar

Krijo keystore personal dhe ruaje veçmas. `keytool` i kërkon fjalëkalimet në terminal:

```bash
keytool -genkeypair -v -keystore /shtegu/privat/car-music.jks -alias car-music -keyalg RSA -keysize 3072 -validity 10000
export CAR_MUSIC_KEYSTORE=/shtegu/privat/car-music.jks
export CAR_MUSIC_KEY_ALIAS=car-music
read -rsp 'Store password: ' CAR_MUSIC_STORE_PASSWORD; echo
export CAR_MUSIC_STORE_PASSWORD
read -rsp 'Key password: ' CAR_MUSIC_KEY_PASSWORD; echo
export CAR_MUSIC_KEY_PASSWORD
cd apps/android
./gradlew assembleRelease
```

Dalja e nënshkruar: `app/build/outputs/apk/release/app-release.apk`. Pa variablat e nënshkrimit build-i release jep APK **unsigned**, që nuk instalohet siç është. Release lejon vetëm HTTPS. Mos humb keystore-in: përditësimet e aplikacionit duhet të përdorin të njëjtin nënshkrim. Debug dhe release kanë nënshkrime të ndryshme; mos çinstalo debug duke harruar që humben këngët lokale.

## 7. Testet dhe kushti për 100 këngë

```bash
npm test
bash scripts/build-android.sh
```

Testet e backend-it gjenerojnë 100 MP3 sintetikë me FFmpeg dhe provojnë autentikimin, rotacionin e token-it, validimin, manifestin, SHA-256, ranges, shtimin incremental, dublikatat dhe listat. Testet JVM përdorin implementimin real `DownloadEngine` me server HTTP testues, shkëputje gjatë transferimit, rikuperim nga `.part`, kontroll SHA, ranges të gabuara dhe 100 skedarë të ruajtur pa shkarkim të dytë. Bajtet e testit JVM nuk janë këngë reale.

Për këngët e tua reale në laptop (komanda i ngarkon në serverin e zgjedhur):

```bash
export CAR_MUSIC_URL=http://ADRESA-E-LAPTOPIT:3000
export CAR_MUSIC_USER=admin
read -rsp 'Admin password: ' CAR_MUSIC_PASSWORD; echo
export CAR_MUSIC_PASSWORD
npm run test:library -- /dosja/me/mp3
unset CAR_MUSIC_PASSWORD
```

Ky test kërkon të paktën 100 MP3 të ndryshëm, i dekodon plotësisht me FFmpeg, i ngarkon në një kërkesë streaming, shkarkon me ndërprerje/rikuperim, kontrollon SHA-256 dhe dekodimin e kopjeve. Raporti ruhet te `storage/verification-downloads/report.json`. **Ky është test i serverit dhe skedarëve në laptop, jo test Android.** Shkarkimet e verifikimit janë kopje shtesë dhe zënë hapësirë.

Protokolli i autoradios dhe lista e pranimit: [docs/device-testing.md](docs/device-testing.md). Versioni i parë mbetet i papranuar derisa të kryhen provat me 100 këngë reale në pajisje.

## Sjellja e sinkronizimit

- Manifest me ID, metadata, madhësi, SHA-256, version dhe endpoint privat.
- Manifest i pandryshuar përdor ETag/304. Metadata e ndryshuar me checksum të njëjtë nuk shkarkon audio përsëri.
- Maksimum dy këngë shkarkohen paralelisht; kontrollohet hapësira për gjithë batch-in plus 64 MB rezervë.
- Pjesët `.part` ruhen persistente. Range + If-Range vazhdojnë shkarkimin; nëse serveri kthen 200, pjesa zëvendësohet nga fillimi.
- Verifikim madhësie/SHA-256 dhe metadata audio, pastaj zhvendosje atomike në `files/music/`. Vetëm më pas kënga bëhet e luajtshme në Room.
- Ndërprerjet dhe pauza nuk fshijnë pjesët. WorkManager përsërit me backoff; për pajisje të fikur puna rifillon vetëm kur Android ndizet dhe e lejon.
- Wi-Fi pa matje si parazgjedhje. Ndryshimi në Cilësime riaplikon kufizimet.
- Periodikisht çdo 15 minuta sipas scheduler-it Android, plus “Sync Now” dhe rikthimi i lidhjes; nuk premtohet nisje në sekondë fikse.
- Fshirja në panel shënon këngën si të hequr në Android dhe ruan kopjen lokale deri në konfirmim.
- Luajtja përdor vetëm URI lokale në MediaSessionService, me audio focus dhe pause kur dalja audio shkëputet. Nuk ka autoplay pas instalimit/reboot.

Shih [arkitekturën](docs/architecture.md), [sigurinë dhe deployment-in](docs/deployment.md), dhe [problemet e mundshme](docs/troubleshooting.md).


Per me bo run projektin:
Në të njëjtin terminal nise serverin:
npm run dev:server

Lidhi laptopin dhe kasetofonin në të njëjtin hotspot.
Hape një Terminal tjetër në laptop dhe shkruaje:hostname -I

Merre IP-në që del. Për shembull, nëse është 192.168.43.25, te Car Music → Cilësimet → Adresa e serverit vendose:http://192.168.43.25:3000

Hyr me admin dhe fjalëkalimin tënd, pastaj shtype Lidhu dhe sinkronizo.


3. Hape një terminal tjetër dhe nise panelin:
cd /home/kebir/Desktop/muzik_player_apk/car-music
npm run dev:admin
