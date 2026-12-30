# Park-Kino

Android-Auto-App für den eigenen Wagen: Browser mit YouTube, Mediatheken, Radio und
Handy-Spiegelung auf dem Autodisplay – **nur im Stand**. Während der Fahrt wird das Bild
ausgeblendet, der Ton läuft weiter.

## Für die App-Updates

- `version.json` – aktuelle Version (die App fragt diese Datei ab)
- `ParkKino.apk` – die aktuelle App

## Funktionen

- Kacheln für YouTube, Netflix, Prime Video, Disney+, YouTube Music, Twitch, Spotify, ARD, ARD Audiothek, ZDF, Arte, 3sat, Pluto TV, SoundCloud, Deezer, Joyn, RTL+, Google, Radio und eigene Favoriten
- Bis zu 4 Tabs, Verlauf, Weiterschauen an der letzten Stelle
- Video-Knöpfe in der Leiste (⏪ ▶/❚❚ ⏩), Medien-Benachrichtigung, Ton im Hintergrund
- Bildschirmtastatur, Vollbild, Zoom, Desktop-Modus, Dunkelmodus, Lautstärke-Ausgleich
- Handy-Bildschirm aufs Auto spiegeln
- Tempo 0,75× bis 2×, Schlaf-Timer, Werbeblöcke in YouTube-Videos überspringen (SponsorBlock)
- Nachtmodus automatisch nach Tag/Nacht des Autos
- Podcasts, Warteschlange, Parkuhr, Klang-Einstellungen, große Untertitel
- Fahrsperre: automatisch über GPS des Handys, ohne GPS-Daten über den Tacho des Autos; große Geschwindigkeitsanzeige

## Selbst bauen

Android SDK 35, dann `./gradlew assembleRelease`. Zum Signieren eine eigene
`keystore.properties` anlegen (steht absichtlich nicht im Repo).
