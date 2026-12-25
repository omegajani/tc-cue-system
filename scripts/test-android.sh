#!/usr/bin/env bash
# Prüft die Logik der Android-App gegen einen echten QLyst-Server mit Testdaten
# (Wegwerf-Passwörter). Läuft ohne Handy und Emulator. Der Server läuft nur für die Dauer
# der Tests auf Port 3000.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"

if curl -s -m 2 -o /dev/null http://127.0.0.1:3000/api/health; then
  echo "Auf Port 3000 läuft schon ein Server. Bitte erst beenden." >&2
  exit 1
fi

DATA="$(mktemp -d)"
cp "$ROOT"/android/app/src/test/fixture/*.json "$DATA"
cd "$ROOT/server"
TC_CUE_DATA_DIR="$DATA" node --import tsx src/index.ts > "$DATA/server.log" 2>&1 &
SERVER=$!
trap 'kill $SERVER 2>/dev/null; rm -rf "$DATA"' EXIT
for _ in $(seq 50); do curl -s -m 1 -o /dev/null http://127.0.0.1:3000/api/health && break; sleep 0.2; done

cd "$ROOT/android"
export QLYST_TEST_SERVER=127.0.0.1:3000
./gradlew :app:testDebugUnitTest --rerun --console=plain
