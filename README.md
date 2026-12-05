# Playtube Onyx für Android

Android-App (Kotlin, Jetpack Compose) im Onyx-Look. Sie meldet dich mit Google an und lädt über die
**YouTube Data API v3** deine Playlists. Dazu gehören auch die Playlists, die du in YouTube Music angelegt hast,
weil YouTube Music dieselben Playlists des Google-Kontos nutzt.

## Download

**[Playtube Onyx für Android (APK) herunterladen](https://github.com/fojadrachi/onyx-mobile/raw/main/download/playtube-onyx-android.apk)**

Test-Build (Debug). Auf dem Handy öffnen, „Aus dieser Quelle installieren“ erlauben, installieren.
SHA-1 dieses Builds für den Android-OAuth-Client: `BB:90:E6:75:57:A7:7D:42:C1:54:3D:42:14:B1:14:E8:3E:F0:85:BB`

## Funktionen

- Google-Login über die Authorization API von Google Play Services (Scope `youtube.readonly`).
  Die App merkt sich die Anmeldung, beim nächsten Start kommt das Token still.
- Alle eigenen Playlists (alle Seiten), dazu „Videos, die ich mag“, Kanalname und Bild
- Songs einer Playlist mit Cover und Künstler (aus „Künstler - Topic“ wird „Künstler“);
  gelöschte und private Videos erscheinen ausgegraut
- Tippen öffnet den Song oder die ganze Playlist in der YouTube-Music-App (sonst im Browser)
- Ziehen zum Aktualisieren, Abmelden (die Freigabe wird bei Google widerrufen)

**Grenze der offiziellen API:** Gespeicherte Alben und „Lieblingssongs“ (`LM`) aus YouTube Music
liefert die Data API nicht. Die Playlist „Videos, die ich mag“ (`LL`) enthält aber auch die Songs mit
Daumen hoch aus YouTube Music.

## Google Cloud einrichten (einmalig)

1. In der [Google Cloud Console](https://console.cloud.google.com/) ein Projekt anlegen oder wählen.
2. **APIs & Dienste → Bibliothek → „YouTube Data API v3“ → Aktivieren.**
3. **OAuth-Zustimmungsbildschirm** (Google Auth Platform) einrichten: Typ „Extern“, App-Name, E-Mail.
   Bei **Datenzugriff** den Scope `https://www.googleapis.com/auth/youtube.readonly` hinzufügen.
   Solange die App im Status „Testen“ ist: unter **Zielgruppe → Testnutzer** dein Google-Konto eintragen.
4. **Clients → Client erstellen → Android**
   - Paketname: `de.fojadrachi.onyx`
   - SHA-1 des Signaturschlüssels. Für Debug-Builds:
     ```bash
     keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android -keypass android
     ```
     oder im Projekt: `./gradlew signingReport`.
     Für einen eigenen Release-Schlüssel (oder Google Play App Signing) dessen SHA-1 als weiteren
     Android-Client eintragen.

Eine Client-ID gehört **nicht** in den Code: Google erkennt die App an Paketname und SHA-1.
Fehlt der Eintrag oder stimmt der SHA-1 nicht, meldet die App „Fehler 10“.

## Bauen

Voraussetzung: JDK 17 oder neuer und das Android-SDK (Android Studio bringt beides mit).

```bash
./gradlew assembleDebug
```

Die APK liegt danach unter `app/build/outputs/apk/debug/app-debug.apk`. Tests:

```bash
./gradlew testDebugUnitTest
```

## Aufbau

```
app/src/main/java/de/fojadrachi/onyx/
  MainActivity.kt        Compose-Einstieg, Google-Zustimmungsdialog, Öffnen in YouTube Music
  auth/GoogleAuth.kt     Token holen, still erneuern, löschen, abmelden
  data/YouTubeApi.kt     channels, playlists, playlistItems (mit Seiten, bei 401 neues Token)
  data/Parser.kt         JSON → Modelle, Fehlergründe (accessNotConfigured, quotaExceeded …)
  ui/OnyxViewModel.kt    Zustand und Abläufe
  ui/Screens.kt          Login, Playlists, Playlist-Inhalt
  ui/Theme.kt            Farben wie die Windows-App (ui/theme.slint)
```

Kontingent: Jede Seite (50 Einträge) kostet 1 Einheit vom Tageskontingent (Standard 10 000).
