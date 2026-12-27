#!/usr/bin/env bash
# Desktop icon: starts the server (if needed) and opens the panel in the browser.
cd "$(dirname "$0")/.." || exit 1
url=http://localhost:3000
ready() { curl -fs --max-time 2 "$url/health" 2>/dev/null | grep -q car-music; }
if ready; then xdg-open "$url"; exit 0; fi
(for _ in $(seq 60); do sleep 1; if ready; then xdg-open "$url"; break; fi; done) &
echo "Car Music po niset. Mbaje këtë dritare hapur; mbylle kur të përfundosh."
npm start
read -rp "Serveri u ndal. Shtyp Enter për ta mbyllur."
