# Car Music 0.6.3

APK: `Car-Music-0.6.3.apk`, versionCode 10. Instaloje mbi versionin ekzistues pa e çinstaluar, për të ruajtur muzikën dhe cilësimet.

Logoja e dhënë nga përdoruesi (`Ford_Motor_Company_Logo.svg`) zëvendëson ilustrimin e veturës, shenjën e vizatuar Ford dhe emrin e modelit në panel. Vendosja në krye, shpejtësia GPS, data, ora dhe komandat e muzikës ruhen.

Burimi SVG ruhet te `apps/android/design/ford-logo.svg`. Për Android përdoret një PNG transparent 1200 × 450, renderuar me librsvg për të ruajtur ngjyrat, gradientët dhe përmasat e origjinalit. Logoja përfshihet në APK dhe punon offline.

Verifikimi: përpilim APK dhe testet JVM. Pamja e logos së renderuar u kontrollua; testimi i UI-së në autoradio mbetet për verifikim në pajisje reale.
