# Ndërfaqja 0.3.0 — 10 tetor 2026

- Navigimi në telefon përdor një shirit 60 dp, pa shtuar përsëri hapësirën e navigimit të sistemit. Çdo skedë ka zonë prekëse sa lartësia e shiritit.
- Kopertina në luajtës përshtatet edhe me lartësinë e ekranit. Butoni kryesor është 58 dp; kontrollet e tjera ruajnë zonat e prekjes prej të paktën 48 dp. Shiriti i pozicionit ka vijë të hollë dhe tregues rrethor.
- Cilësimet përfshijnë pamjen e errët dhe të çelët, si dhe Shqip/English. Zgjedhjet ruhen në SharedPreferences dhe ndryshojnë ndërfaqen pa rindërtuar luajtësin.
- Të dy katalogët përfshihen në APK dhe në bundle pa ndarje sipas gjuhës: 128 hyrje për secilën gjuhë, përfshirë gjashtë burime me forma për njëjës/shumës. Përkthehen ekranet, menytë, përshkrimet e kontrolleve, mesazhet e hyrjes dhe njoftimi i shkarkimeve. Titujt, artistët dhe emrat e listave të përdoruesit mbeten metadata.

## Verifikimi i kryer

`assembleDebug lintDebug testDebugUnitTest --offline` përfundoi me sukses. Të nëntë testet JVM kaluan. Auditimi i katalogëve konfirmoi hyrje dhe argumente formatimi të njëjta në të dy gjuhët. Nënshkrimi debug u verifikua me apksigner; paketa është `al.car.music`, versionCode 3, versionName 0.3.0. Shkarkimi HTTP i APK-së përputhet me skedarin lokal.

SHA-256: `2e783a49da9af8938fe1615a3649552f1b0bf6ef56b3b758c46735f885bd1cd5`.

## Verifikimi në pajisje mbetet i pakryer

Nuk është kryer testim i këtij versioni në telefon, emulator apo autoradio. Pas instalimit mbi versionin ekzistues, kontrollo në portret dhe horizontal: dukshmërinë e kontrolleve me tituj të gjatë, lëvizjen e pozicionit, kontrastin në të dy temat, të gjitha ekranet në të dy gjuhët dhe ruajtjen e zgjedhjeve pas rihapjes. Kontrollo që ndryshimi i temës/gjuhës gjatë dëgjimit nuk ndërpret muzikën dhe që këngët ekzistuese mbeten të disponueshme offline.

Ky përditësim i ndërfaqes nuk përmbush ose zëvendëson kërkesën e testimit të plotë me 100 MP3 reale në pajisje.
