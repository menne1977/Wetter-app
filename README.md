# Wetter & Himmel

Android-App (WebView) mit deutscher Wetter- und Himmels-Oberfläche plus Startbildschirm-Widget.

## Funktionen
- Wetter jetzt: Temperatur, gefühlt, Luft (Feuchtigkeit, Taupunkt, Druck, Wind, Böen, Sicht, UV, Höhe über NN)
- Regen und Niederschlag mit Stundenbalken, 24-Stunden- und 7-Tage-Vorschau
- Pollen: Pollenflug-Gefahrenindex des DWD (Vorhersage)
- Luft: gemessene Werte der nächsten Messstation des Umweltbundesamts (PM2,5, PM10, Ozon, NO2, SO2)
- Sonne (Auf- und Untergang, Tageslänge), Mond (Phase, Vollmond und Neumond in Tagen)
- Planeten und Sonnen-Sternzeichen, Horoskop-Kachel, Kalender-Kachel
- Kacheln ein- und ausschalten und per ⠿-Griff verschieben (wird gespeichert)
- Hintergrund-Animation ein- und ausschaltbar (Regen, Schnee, Sonne, Wolken, Nebel, Gewitter)
- Widget für den Startbildschirm in allen Größen von 1x1 bis 4x4 (eigene Einträge für 1x4, 2x4, 3x4, 4x4, 4x3, 4x2, 4x1, frei skalierbar), Ort per GPS wie in der App, Antippen öffnet die App

## Daten
Wetter und Pollen: [Open-Meteo](https://open-meteo.com), kostenlos ohne API-Schlüssel.
Sonne, Mond, Planeten und Horoskop werden lokal auf dem Gerät berechnet.

## APK bauen
1. Repo auf GitHub hochladen.
2. Unter Actions läuft „Build APK“. Am Ende liegt die APK als Artefakt `wetter-himmel-apk` bereit.
3. APK herunterladen und auf dem Handy installieren (Installation aus unbekannten Quellen erlauben).

Alternativ in Android Studio öffnen und „Build > Build APK(s)“ wählen.

## Hinweise
- Die Hauptoberfläche liegt als `app/src/main/assets/index.html` vor. Änderungen dort wirken direkt in der App.
- Planeten- und Mondpositionen sind vereinfacht (ca. ±1°). Für Astrologie sind sie ausreichend, für Sternwarten nicht.
- Das Widget zeigt denselben Ort wie die App. Bei „Mein Standort“ folgt es dem letzten bekannten Standort des Handys.
