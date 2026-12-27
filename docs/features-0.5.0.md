# Car Music 0.5.0 — timoni, playlistat automatike dhe hapësira

APK: `Car-Music-0.5.0.apk`, versionCode 6, Android 8.0+. Instaloje si përditësim mbi APK-në debug të mëparshme, pa çinstaluar aplikacionin. Për shpërndarje në Wi-Fi përdor `npm run share:apk`; serveri lexon build-in e fundit.

## Butonat e timonit

MediaSession trajton komandat standarde Play/Pause, Play, Pause dhe Stop. Next/Previous tani përdorin të njëjtën kalim rrethor si butonat në ekran, përfshirë rendin shuffle. Key-up dhe përsëritjet nga mbajtja e butonit nuk bëjnë kalime shtesë. Volumi mbetet komandë e sistemit. Nuk ndryshohet kufizimi që vetëm aplikacioni dhe kontrolluesit e besuar mund të marrin sesionin.

Nis një këngë në APK dhe provo Play/Pause, Next dhe Previous me makinën e ndalur, pastaj me ekranin e fikur. Autoradioja duhet t’i përcjellë butonat si komanda media Android. Nëse nuk reagojnë, kontrollo konfigurimin e butonave/CAN bus të autoradios. Ky version nuk është provuar në autoradio reale dhe nuk garanton përputhshmëri me komandat private të çdo prodhuesi. Referencë API: https://developer.android.com/reference/androidx/media3/session/MediaSession.Callback

## Playlistat automatike

Hap **Listat**. Në krye shfaqen:

- **Të shtuara së fundmi:** deri në 50 këngë, sipas kohës së shtimit në bibliotekën e kësaj pajisjeje. Për këngët e vjetra pa këtë fushë përdoret data e metadata nga serveri.
- **Më të dëgjuarat:** deri në 50 këngë, sipas numrit të dëgjimeve, pastaj dëgjimit të fundit.
- **Ende të padëgjuara:** këngët pa dëgjim të numëruar në këtë pajisje.

Dëgjimi numërohet pas 30 sekondash luajtjeje reale, ose gjysmës së një kënge më të shkurtër. Pauza nuk numërohet; kalimi në një pozicion tjetër nuk shton kohë. Numërohet maksimum një herë për çdo luajtje të këngës në radhë; përsëritja fillon një matje të re. Historiku ruhet në pajisje dhe nuk dërgohet në adminpanel. Këngët e hequra nga serveri nuk shfaqen në këto lista. Si në bibliotekën normale, luhen vetëm kopjet lokale të disponueshme. Listat automatike nuk kanë butona fshirjeje/ndryshimi.

## Menaxhimi i hapësirës

Hap **Cilësimet → Menaxho hapësirën → Zgjedhja offline**.

Shfaqen hapësira e muzikës/kopertinave, shkarkimet e pjesshme dhe hapësira e lirë. Kërko këngë dhe çaktivizo ato që nuk dëshiron offline. Pas konfirmimit hiqen kopja lokale, kopertina dhe pjesët e shkarkimit; kënga hiqet nga radha. Kënga, preferenca dhe historiku në bibliotekë ruhen. Sinkronizimi nuk e shkarkon përsëri pa e aktivizuar. Skedarët e përbashkët ruhen nëse një këngë tjetër i përdor.

Zgjedhja e një playliste aktivizon këngët aktuale të saj dhe çaktivizon këngët e tjera aktive. **Kjo është zgjedhje e këngëve aktuale, jo rregull dinamik për ndryshimet e ardhshme të playlistës.** Këngët e reja nga serveri shkarkohen si zakonisht. **Aktivizo të gjitha** rikthen të gjitha këngët aktive në zgjedhjen offline. Nëse sinkronizimi ishte në pauzë, aktivizimi ruan pauzën; përdor Sinkronizo tani kur dëshiron t’i marrësh.

Shkarkimet tregojnë progres vetëm për këngët e zgjedhura offline. Menaxhimi ndal shkarkimet aktive dhe përdor të njëjtin mutex si sinkronizimi, që një shkarkim të mos shkruajë një kopje gjatë heqjes. Këngët e hequra nga serveri vazhdojnë të përdorin konfirmimin ekzistues në bibliotekë.

## Verifikimi

- **30 teste JVM kaluan, 0 dështime:** navigimi rrethor/shuffle, shtypja dhe përsëritja e komandave media, renditja/kufijtë e playlistave automatike, koha reale e dëgjimit/pauza/përsëritja, përjashtimet offline dhe lirimi i skedarëve realë të përkohshëm pa prekur kopjet e përbashkëta.
- `testDebugUnitTest`, `assembleDebug`, `lintDebug` përfunduan me `BUILD SUCCESSFUL`. Lint ka paralajmërime, pa gabime bllokuese.
- APK u verifikua me `apksigner`: i njëjti certifikim debug si 0.4.0. SHA-256: `2ef08e8ad403a16e2f1b6c2bf395412b301fdf62cb4831df8fb0c4fbee0d3609`.
- SQL i migrimit Room 2 → 3 u ekzekutua në SQLite të përkohshëm dhe u krahasua me schema 3; u verifikua ruajtja e një kënge ekzistuese, preferencës dhe gjendjes së shkarkimit. Ky kontroll nuk është provë migrimi në pajisje Android.
- Përkthimet e reja Shqip/English janë përfshirë.

Ende kërkohet provë në telefon/autoradio për ndërfaqen, MediaSession në sfond, butonat fizikë, historikun pas mbylljes, lirimin e hapësirës gjatë sinkronizimit dhe përditësimin nga APK-ja e mëparshme. Kushti ekzistues me 100 këngë reale offline mbetet i hapur.
