# Park-Kino

Android-Auto-App für den Stand: YouTube, Mediatheken und andere Webseiten auf dem Autodisplay,
plus Spiegeln des Handy-Bildschirms. Während der Fahrt wird das Bild ausgeblendet, der Ton läuft weiter.

## Download

Neueste Version: **[Releases](https://github.com/svenrueger2-ship-it/androidauto/releases/latest)** → `ParkKino-<Nummer>.apk`

Park-Kino sucht selbst nach Updates (Knopf „Jetzt aktualisieren“ in der App).

## Installation (kurz)

1. APK installieren.
2. Shizuku starten, in Park-Kino „1. Für Android Auto freischalten“ tippen → „Aktualisieren“.
   Das grüne ✔ zeigt, dass Android Auto die App anzeigt.
3. „2. Berechtigungen erteilen“.
4. Android Auto → 10× auf „Version“ → ⋮ → Entwicklereinstellungen → „Unbekannte Quellen“.

## Bauen

```
# app/parkkino.jks und keystore.properties (storeFile, storePassword, keyAlias, keyPassword)
# lokal ablegen – beides liegt bewusst nicht im Repo.
./gradlew assembleRelease
```

Neue Version veröffentlichen: `versionCode` in `app/build.gradle` erhöhen, bauen und als Release
mit der Datei `ParkKino-<versionCode>.apk` hochladen. Die App erkennt das Update an dieser Nummer.
