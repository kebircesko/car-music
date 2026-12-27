# Car Music 0.4.0 — APK dhe adminpanel

## Në APK

- **Car mode:** hap menynë në ekranin e luajtjes ose shko te Cilësimet → Hap Car mode. Ekrani kalon horizontalisht, me titull të madh dhe Previous / Play / Next. Butoni i daljes ose Back kthen pamjen normale.
- **Vazhdo ku mbete:** kënga, radha dhe pozicioni ruhen. Pas rihapjes, butoni “Vazhdo nga …” në Ballina vazhdon dëgjimin; aplikacioni nuk nis muzikën vetë.
- **Radha:** menuja e një kënge ofron “Luaje pas kësaj”. Te Radha mund të lëvizësh këngët lart/poshtë, t'i heqësh ose të zgjedhësh çfarë luhet. Këto ndryshime nuk prekin playlistën e ruajtur. Vendosja e një rendi manual çaktivizon shuffle me njoftim, që radha e zgjedhur të respektohet.
- **Equalizer:** Cilësimet → Audio, me Off / Flat / Bass / Vocal / Road. Efektet lidhen me sesionin real të luajtësit; pajisjet pa mbështetje shfaqin njoftimin përkatës. Mbështetja dhe cilësia duhet verifikuar në telefon/autoradio.
- **Nivel më i njëtrajtshëm:** aktivizo opsionin te Audio. Serveri mat këngët në sfond me FFmpeg dhe dërgon korrigjimin e volumit në manifest. Luajtësi kufizon ngritjen dhe ruan hapësirë për kulmet dhe equalizer-in. Pa matje ose pa përforcues të mbështetur, ngritja e volumit mund të mos zbatohet; ulja zbatohet përmes luajtësit. MP3 origjinale nuk ndryshohen. Sinkronizo përsëri pasi analizimi të përfundojë; audio që ekziston nuk shkarkohet përsëri për këtë metadata.
- **Kopertinat dhe metadata:** lexohet fotoja e MP3-së ose ajo e vendosur në admin. Pa foto përdoret kopertinë e krijuar nga ndërfaqja, me ngjyrë sipas këngës. Kur mungon artisti, emërtimi `Artist - Titull.mp3` përdoret si ndihmë. Artistët e shënuar në MP3 ruhen.

Pamja Dark / Light dhe gjuha Shqip / English vazhdojnë të ruhen. Butonat Previous / Next kalojnë nga skaji i radhës në skajin tjetër.

## Në adminpanel

- **Para upload-it:** zgjidh MP3-të; kontrollo listën dhe dëgjo me player-in e integruar. Kontrolli SHA-256 dallon skedarë me përmbajtje identike, si brenda zgjedhjes ashtu edhe kundrejt bibliotekës. “Ngarko” dërgon këngët e reja. Kontrolli në shfletues kërkon localhost ose HTTPS.
- **Ndryshim në grup:** shëno këngët në Biblioteka, hap ndryshimin në grup dhe aktivizo fushat që dëshiron: artist, album, shtim ose heqje nga listat. Fushat e paaktivizuara mbeten siç janë. Të dhënat verifikohen para ruajtjes së grupit.
- **Kopertinë:** “Ndrysho” te kënga lejon PNG/JPEG deri në 2 MB. Sinkronizimi merr kopertinën e re pa shkarkuar përsëri MP3-në.
- **Backup / Restore:** “Shkarko backup” ruan ZIP me MP3-të aktive, kopertinat, metadata dhe renditjen e listave. Ruaje ZIP-në në një disk tjetër. Në laptopin e ri konfiguro serverin, hyr në panel dhe ngarko ZIP-në te Restore. Restore bashkon bibliotekën, njeh këngët ekzistuese nga SHA-256 dhe rivendos metadata/listat e backup-it; këngët e tjera nuk fshihen. Kredencialet dhe cilësimet private nuk përfshihen. Arkivat kontrollohen për shtigje të pasigurta, madhësi dhe checksum para ruajtjes.
- **Pajisjet:** telefoni/autoradioja raportojnë këngët dhe bajtet e shkarkuara, versionin e aplikacionit/Android dhe sinkronizimin e fundit kur lidhen me serverin. Emri ndryshohet në APK → Cilësimet. Data e raportit është gjendja e fundit e marrë; nuk është provë që pajisja është online tani.

Arkitektura vazhdon të përdorë shkarkime në disk, checksum dhe sinkronizim shtesë. Backup-i shkarkohet drejtpërdrejt nga shfletuesi, pa ngarkuar bibliotekën e plotë në RAM. Kufijtë e restore janë 10 GB të nxjerra dhe 5.001 hyrje; ngarkimi normal lejon deri në 1.000 MP3 për kërkesë.

## Verifikimi i këtij versioni

- 11 teste serveri kaluan, përfshirë rrjedhën me 100 MP3 sintetike, ndryshimin në grup, dublikatat, kopertinat, raportimin e pajisjeve, ZIP/restore dhe matjen reale me FFmpeg.
- 24 teste JVM Android kaluan, përfshirë shkarkime të ndërprera/rikuperim, planifikimin shtesë, bibliotekën offline, kalimin rrethor dhe ndryshimet e radhës pa ndryshuar playlistën.
- `assembleDebug`, `lintDebug` dhe build-et TypeScript/Vite kaluan.
- Në Chromium të izoluar u provuan dëgjimi i MP3-së sintetike, dublikatat, upload-i, ndryshimi në grup, kopertina, raporti i një pajisjeje të simuluar dhe shkarkimi/rikthimi i backup-it. U kontrolluan pamjet desktop/mobile dhe mungesa e gabimeve JavaScript. Raporti: `.tooling/ui-0.4/report.json`.
- Room kalon nga schema 1 në 2 me shtimin e një fushe opsionale të nivelit të zërit, pa fshirje të bibliotekës.

**Ky version nuk është testuar në telefon, emulator ose autoradio reale.** Testet e radhës janë prova JVM; ato nuk vërtetojnë dëgjimin me ExoPlayer ose efektet audio në pajisje. Ende duhet kontrolluar në pajisjen tënde: Car mode horizontal, ruajtja pas mbylljes, radha/shuffle, efektet audio, pamja/gjuha, kopertinat dhe luajtja në sfond.

Kërkesa për 100 MP3 reale dhe rrjedhën e plotë offline në autoradio mbetet e hapur. Prova me 11 këngët aktuale është provë paraprake; ky përditësim nuk e shpall versionin e parë të përfunduar. Server online nuk është vendosur: për shkarkim/sinkronizim lokal përdoret laptopi, ndërsa këngët e shkarkuara luhen offline pa laptop.

APK: `Car-Music-0.4.0.apk`, paketa `al.car.music`, versionCode 5, minimum Android 8.0. Nënshkrimi debug u verifikua dhe skedari i shërbyer në portën 8080 ka SHA-256 të njëjtë: `5390fb42a34bee94562d244d93b3a147e41acf15ada269d7eb2629af816647ef`.
