# Playtube Onyx für Android

Eigenständige Musik-App (Kotlin, Jetpack Compose, Media3) im Onyx-Look. Sie spielt YouTube Music
mit einem eigenen Player ab, braucht also keine YouTube- oder YouTube-Music-App. Sie zeigt wie Onyx Desktop
nur Musik und kann Songs herunterladen. Wie Playtube Mobile kann sie mit anderen gemeinsam im Sync hören.

## Download

**[Playtube Onyx für Android (APK) herunterladen](https://github.com/fojadrachi/onyx-mobile/raw/main/download/playtube-onyx-android.apk)**

Version 2.0.0, Android 8 oder neuer. So installierst du sie:
1. Die APK auf dem Handy öffnen.
2. „Aus dieser Quelle installieren“ erlauben.
3. Installieren.

Die Version lässt sich über die vorige (1.0.0) installieren.

SHA-256: `daa360537dee355c037ae365ef1088eb791c2cc8d90d0387f843a8309b1b9d6c`

## Funktionen

- **Eigener Player** (ExoPlayer im Hintergrunddienst):
  - Benachrichtigung mit Steuerung, Sperrbildschirm, Kopfhörer- und Bluetooth-Tasten
  - Pause, wenn der Kopfhörer abgezogen wird
  - Warteschlange zum Umsortieren, Zufall, Wiederholen
  - Radio: Bei einem einzelnen Song kommen passende Songs nach, ebenso wenn die Warteschlange endet
    (Autoplay, abschaltbar).
  - Läuft eine Stream-Adresse ab, holt der Player eine neue und spielt an derselben Stelle weiter.
- **Nur Musik** wie in Onyx Desktop:
  - Podcasts, Folgen und Profile werden ausgefiltert.
  - In der Suche bleiben nur Songs, offizielle Musikvideos und Alben, keine Uploads oder Ausschnitte.
- **Startseite, Suche, Künstler, Alben, Playlists.** Wer angemeldet ist, sieht auch die Bibliothek:
  Playlists, Lieblingssongs, Alben und Künstler.
- **Downloads:**
  - Einzelne Songs, ganze Alben oder Playlists lassen sich herunterladen, mit Fortschritt.
  - Das Laden läuft im Hintergrund weiter und setzt nach Netzabbrüchen wieder ein.
  - Heruntergeladene Songs spielen offline. Der Player nimmt automatisch die Datei statt des Streams.
- **Sync** (wie Playtube Mobile und Onyx Desktop) über `sync.fojadrachi.de`:
  - Einen Sync starten, per Code oder Link beitreten und den Einladungslink teilen.
  - Ein Einladungslink lässt sich auch ins Suchfeld einfügen, oder man öffnet ihn direkt.
  - Gemeinsame Warteschlange; Host-Rechte („Alle dürfen steuern“).
  - Jedes Gerät spielt selbst ab und gleicht sich an den Server an (Toleranz 1 s, gleiche Regeln wie `src/sync.rs`).
- **Login wie Onyx Desktop:**
  - Ein Google-Anmeldefenster öffnet sich. Danach übernimmt die App still die Cookies von YouTube Music.
  - Die Cookies liegen verschlüsselt (Android Keystore) nur auf dem Gerät.
  - Es braucht kein Google-Cloud-Projekt, keine Client-ID und keinen API-Schlüssel.
- Easter Egg „Goldenes Onyx“: Das Onyx-Logo fünfmal schnell antippen.

Einen Discord-Status gibt es auf Android nicht. Dafür müsste die App sich mit deinem Discord-Konto als
Client ausgeben, und das verstößt gegen Discords Regeln.

## Technik

Die App spricht wie Onyx Desktop mit der internen API von YouTube Music:
- Startseite, Suche, Seiten und Radio laufen über InnerTube `WEB_REMIX`.
- Die Audio-Streams holt sie über die Player-Clients `ANDROID_VR`, `IOS` und `ANDROID`, in dieser Reihenfolge,
  bis einer spielbar ist.

Ändert YouTube etwas, betrifft das Onyx Desktop und die App gleichermaßen.

## Bauen

Voraussetzung: JDK 17 oder neuer und das Android-SDK (Android Studio bringt beides mit).

```bash
./gradlew assembleRelease
```

Die APK liegt danach unter `app/build/outputs/apk/release/app-release.apk` (mit dem Debug-Schlüssel signiert).
Tests und Lint:

```bash
./gradlew testDebugUnitTest lintDebug
```

Die Tests prüfen:
- die Auswertung an echten, gekürzten Antworten von YouTube Music (`app/src/test/resources/innertube`);
- die Anfragen gegen einen lokalen Server (Client-Fallback, Login-Header, Stream-Cache);
- die Sync-Regeln;
- einen Start der Oberfläche in Robolectric.

## Aufbau

```
app/src/main/java/de/fojadrachi/onyx/
  OnyxApplication.kt     Einstellungen und gemeinsame Dienste
  MainActivity.kt        Einstieg, Einladungslinks, Login-Start
  auth/                  Google-Login im WebView, verschlüsselte Cookies
  innertube/             YouTube-Music-API, Auswertung (nur Musik), Stream-Auswahl
  player/                PlaybackService (Media3), PlayerConnection, Stream-Cache
  download/              Download-Worker (WorkManager), Ablage der Dateien
  sync/                  Sync-Protokoll, Abgleich-Regeln, Verbindung zum Server
  ui/                    Compose-Oberfläche: Start, Suche, Bibliothek, Downloads, Player, Sync
```
