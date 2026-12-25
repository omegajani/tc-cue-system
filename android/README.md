# QLyst für Android

Zeigt Cues, Timecode und fällige Aufgaben vom QLyst-Server, auch bei gesperrtem Handy.
Logik und Bildschirme kommen aus [`../shared`](../shared); hier liegt nur, was Android selbst
erledigen muss: Vordergrunddienst, Mitteilungen, Vibration und die Suche im Netz.

## Bauen

Voraussetzungen: JDK 17 oder neuer, Android SDK mit Plattform 37.1 (Pfad in `local.properties`).

```bash
cd android
./gradlew :app:assembleDebug
```

Die APK liegt danach unter `app/build/outputs/apk/debug/app-debug.apk`. Sie lässt sich per
`adb install -r` aufspielen oder auf dem Handy öffnen („Installation aus dieser Quelle
zulassen“). Updates klappen nur mit APKs vom selben Rechner, weil jeder seinen eigenen
Test-Schlüssel hat; sonst vorher deinstallieren.

Läuft ab Android 8.

## Benutzen

1. **Einstellungen → Server:** gefundenen Server antippen oder Adresse eintragen, „Verbinden“.
2. **Live:** falls nötig Passwort eingeben und Position wählen.
3. **Mithören starten**, dann sperren.

Mithören endet per „Beenden“ in App oder Banner, durch Wegwischen von Banner oder App und von
selbst nach denselben Zeiten wie auf dem iPhone.

- **Mitteilungen** müssen erlaubt sein, sonst gibt es kein Banner. Die App fragt beim ersten Mal.
- **Akkusparen:** Manche Hersteller beenden Apps im Hintergrund trotz laufender Mitteilung.
  Beim Mithören bietet die App deshalb an, sie davon auszunehmen. Vor der ersten Show mit dem
  eigenen Handy ausprobieren.
- Handy und Server müssen im selben Netz sein.
