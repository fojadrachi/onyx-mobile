# Playtube Onyx für Android

Eigenständige Musik-App (Kotlin, Jetpack Compose, Media3) im Onyx-Look. Sie spielt YouTube Music
mit einem eigenen Player ab, braucht also keine YouTube- oder YouTube-Music-App. Sie zeigt wie Onyx Desktop
nur Musik und kann Songs herunterladen. Wie Playtube Mobile kann sie mit anderen gemeinsam im Sync hören.

## Download

**[Playtube Onyx für Android (APK) herunterladen](https://github.com/fojadrachi/onyx-mobile/raw/main/download/playtube-onyx-android.apk)**

Version 2.3.1, Android 8 oder neuer. So installierst du sie:
1. Die APK auf dem Handy öffnen.
2. „Aus dieser Quelle installieren“ erlauben.
3. Installieren.

Die Version lässt sich über die vorigen installieren. SHA-256: `f5f5ec7b6fb14ef62f0a8f730b7a75851cdcb1b794939d0962bb4492531e6e7f`

**[App Bundle für Google Play (AAB)](https://github.com/fojadrachi/onyx-mobile/raw/main/download/playtube-onyx-android.aab)**:
das gleiche Programm, mit dem Upload-Schlüssel signiert, zum Hochladen in der Play Console.
SHA-256: `23a9607b578728370e0ffa4b32d7567033a4b668fa50b3fe069236ca67ae5cbc`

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
- **Lieblingssongs:** Herz im Player fügt den Song zu den Lieblingssongs von YouTube Music hinzu oder entfernt ihn
  (ab 2.2.0, braucht die YouTube-Music-Anmeldung).
- **Downloads:**
  - Einzelne Songs, ganze Alben oder Playlists lassen sich herunterladen, mit Fortschritt.
  - Das Laden läuft im Hintergrund weiter und setzt nach Netzabbrüchen wieder ein.
  - Ganze Playlists merkt sich die App (ab 2.2.0): neue Songs darin lädt sie beim Start und alle 6 Stunden
    automatisch nach.
  - Songs mit Altersgrenze, nur für Premium oder mit Anmeldepflicht versucht die App nicht immer wieder
    (ab 2.3.1), sie zeigt den Grund in den Downloads. Ohne Netz wartet ein Download einfach, bis es wieder da ist.
  - Heruntergeladene Songs spielen offline. Der Player nimmt automatisch die Datei statt des Streams.
- **PC steuern** (ab 2.3.0, wie Spotify Connect): Über „Geräte“ (oben oder im Player) Onyx am PC im selben
  WLAN wählen. Der Player steuert dann den PC und zeigt Titel, Cover, Fortschritt und Lautstärke des PCs.
  - Am PC in Onyx (ab 1.1.10) unter Einstellungen › Handy-Steuerung einschalten.
  - Nur mit demselben Playtube-Konto: Die App holt sich beim Sync-Server ein Einmal-Ticket
    (`/api/account/lan-ticket`), der PC lässt es dort prüfen. Das Konto-Token verlässt das Handy nicht.
  - Der PC wird per UDP-Broadcast gefunden (Port 47822), sonst die IP-Adresse eintippen. Steuerung über TCP-Port 47821.
- **Sync** (wie Playtube Mobile und Onyx Desktop) über `sync.fojadrachi.de`:
  - **Nur mit Playtube-Konto.** Dasselbe Konto wie in Playtube PC und Onyx Desktop. Auch der Server prüft das:
    Beim Starten und beim Mithören schickt die App das Konto-Token mit. Ohne gültiges Konto lässt der Server sie nicht rein.
  - Das Konto lässt sich in der App löschen („Konto löschen“, mit Passwort) oder im Browser unter
    `https://sync.fojadrachi.de/konto`.
  - Die Anmeldefelder unterstützen automatisches Ausfüllen (Google Passwortmanager und andere).
    Über `assetlinks.json` auf sync.fojadrachi.de teilt Android die Anmeldedaten zwischen App und Website.
  - Einladungslinks (`https://sync.fojadrachi.de/CODE`, auch `jam.fojadrachi.de`) öffnen direkt die App
    (verifizierte App Links). Andere Seiten wie `/konto` bleiben im Browser.
    In der App kannst du dich anmelden, ein Konto erstellen oder das Passwort zurücksetzen.
    Im Sync erscheint dein Kontoname.
  - Ohne Konto öffnet „Sync“ (und jeder Einladungslink) zuerst die Anmeldung.
    Danach geht es weiter, ein Einladungslink tritt also direkt bei.
  - Die gespeicherte Anmeldung (Token verschlüsselt im Android-Keystore) wird beim Start geprüft.
    Ist sie abgelaufen oder wurde das Passwort geändert, meldet die App dich ab und verlässt einen laufenden Sync.
  - Einen Sync starten, per Code oder Link beitreten und den Einladungslink teilen.
  - Ein Einladungslink lässt sich auch ins Suchfeld einfügen, oder man öffnet ihn direkt.
  - Gemeinsame Warteschlange; Host-Rechte („Alle dürfen steuern“).
  - Jedes Gerät spielt selbst ab und gleicht sich an den Server an (Toleranz 1 s, gleiche Regeln wie `src/sync.rs`).
- **Login wie Onyx Desktop:**
  - Ein Google-Anmeldefenster öffnet sich. Danach übernimmt die App still die Cookies von YouTube Music.
  - Die Cookies liegen verschlüsselt (Android Keystore) nur auf dem Gerät.
  - Es braucht kein Google-Cloud-Projekt, keine Client-ID und keinen API-Schlüssel.
- Easter Egg „Goldenes Onyx“: Das Onyx-Logo fünfmal schnell antippen.

- **Discord-Status** (ab 2.2.0) über das offizielle Discord Social SDK, Anwendung „Playtube Onyx“:
  - Ohne Anmeldung geht der Status an die Discord-App auf dem Handy (installiert und angemeldet).
  - Klappt das nicht, lässt sich in den Einstellungen das Discord-Konto verknüpfen
    (OAuth, nur die Berechtigung für den Status).
  - Abschaltbar in den Einstellungen.
- **Fehlerdaten** (ab 2.2.0): Beim ersten Start fragt die App, ob sie Fehlermeldungen an den Sync-Server
  schicken darf (`POST /api/diag`, App `onyx-android`). Vorher wird nichts gesendet.
  - Gesendet werden Fehlermeldungen, App- und Android-Version, Gerätemodell und eine zufällige
    Installations-Nummer, angemeldet auch das Playtube-Konto.
  - Nicht gesendet werden Cookies, Passwörter, E-Mail-Adressen, Songtitel und Video-IDs.
  - Berichte werden nach 30 Tagen gelöscht.
  - Abschaltbar in den Einstellungen, dort auch „Jetzt senden“.

## Discord-SDK

Das Discord Social SDK darf nicht ins Repo. Zum Bauen `discord_partner_sdk.aar` aus dem SDK-Download
(`lib/release/`) nach `libs/discord_partner_sdk.aar` legen. Getestet mit SDK 1.11.
Der Status läuft über die Discord-Anwendung 1575196643744030811 („Playtube Onyx“, wie Onyx Desktop).

## Technik

Die App spricht wie Onyx Desktop mit der internen API von YouTube Music:
- Startseite, Suche, Seiten und Radio laufen über InnerTube `WEB_REMIX`.
- Die Audio-Streams holt sie zuerst über den Player-Client `VISIONOS`, so wie es yt-dlp 2026.11 ohne JavaScript tut.
  Dieser Client braucht kein PO-Token. `ANDROID_VR`, `IOS` und `ANDROID` verlangen das inzwischen,
  googlevideo antwortet dort mit 403. Sie bleiben nur als Rückfall.
- Jede Adresse wird vor dem Abspielen kurz angetestet, mit einem kleinen Stück aus der Mitte der Datei.
  Lehnt googlevideo sie ab, nimmt die App den nächsten Client.
  Kommt beim Abspielen oder Herunterladen ein 403, wird dieser Client für den Song gesperrt
  und die Wiedergabe an derselben Stelle über den nächsten fortgesetzt.
- Das Playtube-Konto läuft über die Konto-API des Sync-Servers, wie in `src/social.rs`:
  `/api/account/login`, `register`, `reset-request` und `logout`, die Prüfung über `/api/social/ws`.

Ändert YouTube etwas, betrifft das Onyx Desktop und die App gleichermaßen.

## Bauen

Voraussetzung: JDK 17 oder neuer und das Android-SDK (Android Studio bringt beides mit).

```bash
./gradlew assembleRelease
```

Die APK liegt danach unter `app/build/outputs/apk/release/app-release.apk`.

Für Google Play gibt es das App Bundle:

```bash
./gradlew bundleRelease
```

Es liegt danach unter `app/build/outputs/bundle/release/app-release.aab`. Signiert wird mit dem Upload-Schlüssel
aus `signing/keystore.properties` (Datei `storeFile`, `storePassword`, `keyAlias`, `keyPassword`). Der Ordner
`signing/` ist absichtlich nicht im Repo. Fehlt er, signiert der Build mit dem Debug-Schlüssel. Das reicht zum
Ausprobieren, Google Play nimmt so ein Paket aber nicht an.
Tests und Lint:

```bash
./gradlew testDebugUnitTest lintDebug
```

Die Tests prüfen:
- die Auswertung an echten, gekürzten Antworten von YouTube Music (`app/src/test/resources/innertube`);
- die Anfragen gegen einen lokalen Server: Client-Reihenfolge, Wechsel bei 403, Login-Header, Stream-Cache;
- das Playtube-Konto gegen einen lokalen Server: Anmelden, Fehlermeldungen, Abmelden, Prüfung über den WebSocket;
- die Sync-Regeln und die Sync-Verbindung (Konto-Token im hello, `account_required`);
- einen Start der Oberfläche in Robolectric: Sync ohne Konto führt zur Anmeldung, Autofill-Markierungen, welche Links die App öffnen.

## Aufbau

```
app/src/main/java/de/fojadrachi/onyx/
  OnyxApplication.kt     Einstellungen und gemeinsame Dienste
  MainActivity.kt        Einstieg, Einladungslinks, Login-Start
  account/               Playtube-Konto: Anmelden, Registrieren, Prüfen (für den Sync)
  auth/                  Google-Login im WebView, Verschlüsselung (Vault)
  innertube/             YouTube-Music-API, Auswertung (nur Musik), Stream-Auswahl
  player/                PlaybackService (Media3), PlayerConnection, Stream-Cache
  download/              Download-Worker (WorkManager), Ablage der Dateien
  sync/                  Sync-Protokoll, Abgleich-Regeln, Verbindung zum Server
  ui/                    Compose-Oberfläche: Start, Suche, Bibliothek, Downloads, Player, Sync
```
