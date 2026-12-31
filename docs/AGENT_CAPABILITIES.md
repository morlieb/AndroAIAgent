# AndroAIAgent — Agent-Fähigkeiten (Fähigkeitskatalog)

Stand: `main`/`v3.5.0` + Sandbox-Erweiterungen (`connectivity`, `coedit`). Generiert aus den Tool-Registrierungen (`app/src/main/java/de/androaiagent/app/tools/*.kt`).

**96 Tools in 18 Kategorien** + 3 Meta-Tools (`mcp_open`, `mcp_close`, `mcp_search`). Jedes Tool läuft durch die PolicyEngine (Approval-Stufen 0–4) und das 3-stufige MCP-Routing; Schreib-/Geräte-Tools benötigen je nach Stufe eine Bestätigung. Sicherheitsrelevante Kerne (`PolicyEngine`, `CryptoVault`, `AuditHashChain`, `NetworkFirewall`, `third_party/apex-infer`) wurden nicht verändert.

## Kategorien im Überblick

- **android** (8 Tools)
- **calendar** (8 Tools)
- **coedit** (11 Tools)
- **comms** (4 Tools)
- **connectivity** (9 Tools)
- **cron** (3 Tools)
- **device** (4 Tools)
- **documents** (5 Tools)
- **gallery** (6 Tools)
- **habits** (3 Tools)
- **media** (10 Tools)
- **memory** (2 Tools)
- **notes** (4 Tools)
- **nextcloud** (5 Tools)
- **notifications** (2 Tools)
- **timer** (3 Tools)
- **todos** (6 Tools)
- **utils** (3 Tools)

## Tool-Liste (Name · Kategorie · Berechtigung · Aktionsebene · Beschreibung)


### android

| Tool | Berechtigung | Ebene | Beschreibung |
|---|---|---|---|
| `android_clipboard_read` | READ_ONLY | - | Liest die Android-Zwischenablage (als UNTRUSTED_DATA markiert). |
| `android_clipboard_write` | CONFIRM_REQUIRED | DEVICE_SYSTEM | Kopiert Text in die Android-Zwischenablage. |
| `android_device_status` | READ_ONLY | - | Liest Akku, Temperatur, RAM & HyperOS-Status. |
| `android_native_alarm` | CONFIRM_REQUIRED | DEVICE_SYSTEM | Setzt direkt einen nativen Android-Wecker (hour, minute, label, skip_ui=true ohne Rückfrage-UI). |
| `android_native_timer` | CONFIRM_REQUIRED | DEVICE_SYSTEM | Startet direkt einen nativen Android-Uhr-Timer (skip_ui=true ohne Rückfrage-UI; für stillen In-App-Timer nutze set_timer). |
| `android_notify` | CONFIRM_REQUIRED | DEVICE_SYSTEM | Zeigt lokale Android-Benachrichtigung. |
| `android_speak` | CONFIRM_REQUIRED | DEVICE_SYSTEM | Liest Text per Offline-Android-TTS vor. |
| `open_google_service` | CONFIRM_REQUIRED | DEVICE_SYSTEM | Öffnet Google-Dienste (calendar, maps, maps_navigate, tasks, keep, gmail, drive) inkl. Ziel/Query. |

### calendar

| Tool | Berechtigung | Ebene | Beschreibung |
|---|---|---|---|
| `create_calendar_event` | CONFIRM_REQUIRED | LOCAL_DATA | Erstellt Kalendereintrag (auch Google Kalender, RRULE, Ganztägig, Erinnerung, Gäste). |
| `delete_calendar_event` | CONFIRM_REQUIRED | SENSITIVE_EXTERNAL | Löscht einen lokalen oder synchronisierten Google/Android-Termin ('android-<id>'). |
| `export_calendar_ics` | READ_ONLY | - | Exportiert den Kalender als RFC-5545 .ics Datei. |
| `find_free_slots` | READ_ONLY | - | Findet freie Zeitfenster am Tag date_str ('YYYY-MM-DD'). |
| `list_calendar_events` | READ_ONLY | - | Zeigt lokale + Google/Android-Kalendereinträge (inkl. wiederkehrender Termine). |
| `list_calendars` | READ_ONLY | - | Listet alle verfügbaren Android-/Google-/Exchange-/CalDAV-Kalenderkonten mit ID & Schreibrecht. |
| `search_calendar_events` | READ_ONLY | - | Sucht Termine nach Titel/Ort/Beschreibung in Google/Android & lokalen Kalendern. |
| `update_calendar_event` | CONFIRM_REQUIRED | LOCAL_DATA | Aktualisiert/verschiebt einen Termin (android-<id> für Google/Android-Kalender). |

### coedit

| Tool | Berechtigung | Ebene | Beschreibung |
|---|---|---|---|
| `coedit_append` | CONFIRM_REQUIRED | LOCAL_DATA | Hängt Text ans Ende eines Dokuments an. |
| `coedit_create` | CONFIRM_REQUIRED | LOCAL_DATA | Erstellt ein neues Dokument (Markdown) zum gemeinsamen Bearbeiten. |
| `coedit_delete_lines` | CONFIRM_REQUIRED | LOCAL_DATA | Löscht einen Zeilenbereich (1-basiert, inklusiv) aus einem Dokument. |
| `coedit_diff` | READ_ONLY | READ_ONLY | Zeigt einen Zeilen-Diff zwischen der aktuellen Version und einer gespeicherten Version. |
| `coedit_history` | READ_ONLY | READ_ONLY | Listet gespeicherte Versionen eines Dokuments. |
| `coedit_insert` | CONFIRM_REQUIRED | LOCAL_DATA | Fügt Text an einer Zeichenposition oder unter einer Überschrift ein. |
| `coedit_open` | READ_ONLY | READ_ONLY | Liest ein Dokument komplett (für gemeinsame Bearbeitung). |
| `coedit_outline` | READ_ONLY | READ_ONLY | Zeigt die Überschriften-Struktur eines Dokuments. |
| `coedit_replace` | CONFIRM_REQUIRED | LOCAL_DATA | Ersetzt das erste Vorkommen eines Textes in einem Dokument. |
| `coedit_restore` | CONFIRM_REQUIRED | LOCAL_DATA | Stellt eine gespeicherte Version eines Dokuments wieder her (aktuelle Version wird vorher gesichert). |
| `coedit_stats` | READ_ONLY | READ_ONLY | Zeigt Statistiken (Wörter, Zeichen, Zeilen, Absätze) eines Dokuments. |

### comms

| Tool | Berechtigung | Ebene | Beschreibung |
|---|---|---|---|
| `lookup_contact` | READ_ONLY | - | Sucht Telefonnummer/E-Mail eines Kontakts. |
| `prepare_call` | CONFIRM_REQUIRED | - | Öffnet die Wähltastatur mit Nummer (kein automatischer Anruf). |
| `prepare_email` | CONFIRM_REQUIRED | - | Öffnet einen E-Mail-Entwurf (kein stilles Senden!). |
| `prepare_sms` | CONFIRM_REQUIRED | - | Öffnet einen SMS-Entwurf (kein stilles Senden!). |

### connectivity

| Tool | Berechtigung | Ebene | Beschreibung |
|---|---|---|---|
| `connectivity_bluetooth_toggle` | CONFIRM_REQUIRED | DEVICE_SYSTEM | Bluetooth aus-/einschalten. Einschalten erfordert die System-Bestätigung. |
| `connectivity_connect_wifi` | CONFIRM_REQUIRED | DEVICE_SYSTEM | Fragt eine Wi-Fi-Verbindung per SSID an (System-Bestätigung nötig). Passphrase wird nie gespeichert. |
| `connectivity_disconnect_wifi` | CONFIRM_REQUIRED | DEVICE_SYSTEM | Trennt die aktuelle Wi-Fi-Verbindung. |
| `connectivity_forget_bluetooth` | CONFIRM_REQUIRED | DEVICE_SYSTEM | Entkoppelt (vergisst) ein Bluetooth-Gerät per Adresse (Android 13+). |
| `connectivity_list_bluetooth` | READ_ONLY | READ_ONLY | Listet gekoppelte Bluetooth-Geräte (Name, Adresse, verbunden). |
| `connectivity_list_nearby` | READ_ONLY | READ_ONLY | Sucht per Bluetooth-LE-Scan nach Geräten in der Nähe (Name, Adresse, Entfernungshinweis). Verbindet nicht. |
| `connectivity_list_wifi` | READ_ONLY | READ_ONLY | Scannt sichtbare Wi-Fi-Netze (SSID, Signalstärke, Band, gesichert/gemerkt). |
| `connectivity_pair_bluetooth` | CONFIRM_REQUIRED | DEVICE_SYSTEM | Startet die Kopplung (Pairing) mit einem Bluetooth-Gerät per Adresse. Bestätigung am Gerät nötig. |
| `connectivity_status` | READ_ONLY | READ_ONLY | Zeigt Bluetooth- und Wi-Fi-Status (nur lesen). |

### cron

| Tool | Berechtigung | Ebene | Beschreibung |
|---|---|---|---|
| `create_cron_job` | CONFIRM_REQUIRED | LOCAL_DATA | Legt wiederkehrenden Cronjob an (name, schedule, action_type, payload?). |
| `delete_cron_job` | CONFIRM_REQUIRED | - | Löscht einen Cronjob per ID oder Name. |
| `list_cron_jobs` | READ_ONLY | - | Listet alle Cronjobs. |

### device

| Tool | Berechtigung | Ebene | Beschreibung |
|---|---|---|---|
| `open_settings` | CONFIRM_REQUIRED | DEVICE_SYSTEM | Öffnet eine erlaubte Android-/HyperOS-Einstellungsseite. |
| `set_dnd` | CONFIRM_REQUIRED | - | Aktiviert oder deaktiviert 'Nicht stören' (DND). |
| `set_flashlight` | CONFIRM_REQUIRED | DEVICE_SYSTEM | Schaltet die Taschenlampe ein oder aus (optional duration_seconds für Auto-Aus). |
| `set_volume` | CONFIRM_REQUIRED | DEVICE_SYSTEM | Setzt Lautstärke (media, ring, alarm, notification) in %. |

### documents

| Tool | Berechtigung | Ebene | Beschreibung |
|---|---|---|---|
| `extract_document_tasks` | READ_ONLY | - | Extrahiert Fristen und Daten aus allen Dokumenten. |
| `list_saf_files` | READ_ONLY | - | Listet Dateien im verbundenen SAF-Ordner (z.B. Obsidian/Downloads). |
| `read_saf_file` | READ_ONLY | - | Liest eine Text-/Markdown-Datei aus dem SAF-Ordner (UNTRUSTED_DATA). |
| `search_documents` | READ_ONLY | - | Volltextsuche in importierten PDFs/Dokumenten (query). |
| `write_saf_note` | CONFIRM_REQUIRED | LOCAL_DATA | Speichert eine .md/.txt-Notiz im verbundenen SAF-Ordner. |

### gallery

| Tool | Berechtigung | Ebene | Beschreibung |
|---|---|---|---|
| `gallery_analyze_vision` | READ_ONLY | - | Analysiert Bild-/Video-Inhalte (Offline-Heuristik + optional Cloud Vision-LLM bei API-Modus). |
| `gallery_find_duplicates_and_blurry` | READ_ONLY | - | Findet ähnliche/doppelte Fotos (dHash) sowie unscharfe Bilder. |
| `gallery_organize_album` | CONFIRM_REQUIRED | LOCAL_DATA | Ordnet Medien einem virtuellen Album zu oder kopiert sie non-destruktiv in Pictures/Movies/AndroAIAgent/<Album>. |
| `gallery_request_trash_media` | CONFIRM_REQUIRED | SENSITIVE_EXTERNAL | Streng geschützt: Beantragt Verschieben von max. 5 Medien in den 30-Tage-Android-Papierkorb (immer 5-fach gesichert). |
| `gallery_scan_index` | READ_ONLY | - | Scannt & katalogisiert Fotos/Videos (EXIF, GPS-Ort, Gesichter, Schärfe, Duplikat-Hash). |
| `gallery_search` | READ_ONLY | - | Durchsucht den Medien-Katalog nach Text, Kategorie, Ort, Kamera, Album, Datum oder Gesichtern. |

### habits

| Tool | Berechtigung | Ebene | Beschreibung |
|---|---|---|---|
| `add_habit` | CONFIRM_REQUIRED | LOCAL_DATA | Legt eine Gewohnheit mit Streak-Tracker an. |
| `check_in_habit` | CONFIRM_REQUIRED | LOCAL_DATA | Hakt eine Gewohnheit für heute ab (erhöht Streak). |
| `list_habits` | READ_ONLY | - | Zeigt Gewohnheiten und aktuelle Streaks. |

### media

| Tool | Berechtigung | Ebene | Beschreibung |
|---|---|---|---|
| `media_control` | CONFIRM_REQUIRED | DEVICE_SYSTEM | Steuert Wiedergabe (play/pause/stop/next/previous/seek_forward_15s/seek_backward_15s/seek_to). |
| `media_now_playing` | READ_ONLY | - | Zeigt aktuell laufende Medien-Sessions (Titel, Artist, App, Status, Position). |
| `media_play_anything` | CONFIRM_REQUIRED | DEVICE_SYSTEM | Spielt/sucht beliebige Medien oder Links (auto, spotify, youtube, youtube_music, podcast, local). |
| `media_search_spotify` | CONFIRM_REQUIRED | DEVICE_SYSTEM | Sucht und spielt Songs, Künstler, Alben, Playlists oder Podcasts direkt in der Spotify-App. |
| `media_search_youtube` | CONFIRM_REQUIRED | DEVICE_SYSTEM | Sucht oder startet Videos/Songs auf YouTube oder YouTube Music. |
| `spotify_devices` | READ_ONLY | - | Listet alle verfügbaren Spotify Connect Wiedergabegeräte und den aktuellen Spotify-Status. |
| `spotify_jam` | CONFIRM_REQUIRED | DEVICE_SYSTEM | Spotify Jam Steuerung: Status prüfen, Jam-Link öffnen, Spotify-Jam-UI starten oder Songs in die Jam-Warteschlange legen. |
| `spotify_library` | READ_ONLY | - | Liest deine Spotify-Playlists, Songs einer Playlist, Lieblingssongs, zuletzt gehörte/Top-Songs oder sucht mit URIs. |
| `spotify_player` | CONFIRM_REQUIRED | DEVICE_SYSTEM | Steuert Spotify Connect: play (URI/Suche), pause, next, previous, seek, queue, transfer_device, shuffle, repeat, volume. |
| `spotify_playlist_manage` | CONFIRM_REQUIRED | LOCAL_DATA | Erstellt Spotify-Playlists, fügt Songs hinzu oder speichert/entfernt Lieblingssongs. |

### memory

| Tool | Berechtigung | Ebene | Beschreibung |
|---|---|---|---|
| `memory_save` | CONFIRM_REQUIRED | LOCAL_DATA | Speichert einen persönlichen Fakt dauerhaft (key, value). |
| `memory_search` | READ_ONLY | - | Durchsucht gespeicherte Fakten (query). |

### notes

| Tool | Berechtigung | Ebene | Beschreibung |
|---|---|---|---|
| `append_note` | CONFIRM_REQUIRED | LOCAL_DATA | Hängt Text an bestehende Notiz an (note_ref, content). |
| `create_note` | CONFIRM_REQUIRED | LOCAL_DATA | Erstellt eine lokale Markdown-Notiz (title, content, tags?). |
| `list_notes` | READ_ONLY | - | Listet aktuelle Notizen. |
| `search_notes` | READ_ONLY | - | Volltextsuche in Notizen (query). |

### nextcloud

| Tool | Berechtigung | Ebene | Beschreibung |
|---|---|---|---|
| `nextcloud_status` | READ_ONLY | READ_ONLY | Prüft die Nextcloud-Verbindung (WebDAV, App-Passwort). |
| `nextcloud_list` | READ_ONLY | READ_ONLY | Listet Dateien/Ordner in einem Nextcloud-Ordner. |
| `nextcloud_plan_upload` | READ_ONLY | READ_ONLY | Vorschau: Zielpfad, Dateiname & MD5 je Bild (ohne Upload). |
| `nextcloud_upload_images` | CONFIRM_REQUIRED | SENSITIVE_EXTERNAL | Lädt analysierte Bilder sortiert hoch, mit Analyse-Sidecar und Download-MD5-Verifikation je Bild. |
| `nextcloud_verify` | READ_ONLY | READ_ONLY | Verifiziert einen Remote-Pfad: Download + Größen-/MD5-Vergleich. |

### notifications

| Tool | Berechtigung | Ebene | Beschreibung |
|---|---|---|---|
| `clear_notifications_cache` | CONFIRM_REQUIRED | LOCAL_DATA | Leert den lokalen Benachrichtigungs-Zwischenspeicher. |
| `read_notifications` | READ_ONLY | - | Liest die letzten Benachrichtigungen (optional Filter; immer UNTRUSTED_DATA). |

### timer

| Tool | Berechtigung | Ebene | Beschreibung |
|---|---|---|---|
| `cancel_timer` | CONFIRM_REQUIRED | LOCAL_DATA | Bricht einen aktiven Timer per ID, Label oder 'latest' ab. |
| `list_timers` | READ_ONLY | - | Zeigt aktive, abgelaufene oder abgebrochene Timer. |
| `set_timer` | CONFIRM_REQUIRED | LOCAL_DATA | Startet AlarmManager-Timer (duration_seconds, label). |

### todos

| Tool | Berechtigung | Ebene | Beschreibung |
|---|---|---|---|
| `add_todo` | CONFIRM_REQUIRED | LOCAL_DATA | Fügt Todo hinzu (title, due_date?, priority?, category?). |
| `auto_plan_day` | READ_ONLY | - | Ordnet offene Todos intelligent freien Zeitfenstern eines Tages zu. |
| `complete_todo` | CONFIRM_REQUIRED | LOCAL_DATA | Markiert ein Todo als erledigt (todo_ref). |
| `list_todos` | READ_ONLY | - | Listet offene oder erledigte Todos. |
| `reconcile_todos` | READ_ONLY | - | Gleicht Todos × Kalender × Dokumente auf Fristen & Konflikte ab. |
| `update_todo` | CONFIRM_REQUIRED | LOCAL_DATA | Aktualisiert Frist/Priorität/Status eines Todos. |

### utils

| Tool | Berechtigung | Ebene | Beschreibung |
|---|---|---|---|
| `calculate` | READ_ONLY | - | Sichere Offline-Rechenfunktion (expression). |
| `convert_units` | READ_ONLY | - | Offline-Einheitenumrechnung (value, from_unit, to_unit). |
| `daily_briefing` | READ_ONLY | - | Erstellt das vollständige Tages-Briefing (Termine, Todos, Timer, Akku, Abgleich). |

## Verbindungssteuerung — ausschließlich über den Agenten

Bluetooth, Wi-Fi und Geräte in der Nähe haben **keine manuelle Steuer-UI**. Die
einzige Steueroberfläche ist die Kategorie `connectivity` (9 Tools, `HIGH_RISK`,
`CONFIRM_REQUIRED` / `DEVICE_SYSTEM`, zusätzlich durch `deviceControlAllowed`
abgesichert):

- **Status & Inventar (lesen):** `connectivity_status`, `connectivity_list_bluetooth`,
  `connectivity_list_wifi` (Scan inkl. Signalstärke, Band, gesichert/gemerkt),
  `connectivity_list_nearby` (BLE-Scan, 2–10 s, nur entdecken — nie verbinden).
- **Ändern (Agent + Bestätigung):** `connectivity_pair_bluetooth`,
  `connectivity_forget_bluetooth` (Android 13+), `connectivity_bluetooth_toggle`,
  `connectivity_connect_wifi` (Passphrase wird nie gespeichert),
  `connectivity_disconnect_wifi`.

Android-spezifische Ehrlichkeitsgrenzen (werden als solche gemeldet, nicht
vorgetäuscht): Bluetooth **einschalten** und Wi-Fi-Verbindungen erfordern eine
System-Bestätigung; Wi-Fi-Scan braucht Standort- bzw. `NEARBY_WIFI_DEVICES`-Berechtigung.
Die Berechtigungen werden beim ersten Start abgefragt.

## Mediensteuerung

Kategorie `media` (10 Tools): Wiedergabesteuerung über `MediaSession`
(`media_control`, `media_now_playing`), YouTube/YouTube Music & Spotify-Suche
(`media_search_youtube`, `media_search_spotify`), Abspielen von allem
(`media_play_anything`: auto/spotify/youtube/youtube_music/podcast/local) sowie
die volle Spotify-Web-API (Connect-Geräte, Player, Warteschlange, Playlists,
Bibliothek, Jam) über `spotify_*`. Dazu Geräteseitig `set_volume` (media/ring/
alarm/notification) und `media` über `DeviceControlAdapter`.

## Dokumente gemeinsam erarbeiten (Co-Edit)

Kategorie `coedit` (11 Tools) + UI „Docs → Gemeinsam bearbeiten“ (Material 3
Expressive, AMOLED): Dokumente sind Markdown-Notizen im Workspace; jede
Agent-Änderung (`coedit_append`, `coedit_insert` an Position/Überschrift,
`coedit_replace`, `coedit_delete_lines`, `coedit_create`) sichert vorher die
bisherige Fassung als Version (`DocumentHistory`, FileSandbox-geschützt).
Lesen ohne Bestätigung: `coedit_open`, `coedit_outline`, `coedit_stats`,
`coedit_history`, `coedit_diff`. Wiederherstellung: `coedit_restore`.
Die UI bietet Dokument-Picker, Formatierungswerkzeug (H1–H3, Fett, Kursiv,
Listen, Zitat, Code), Live-Statistiken/Gliederung, Verlauf und ein
„Agent fragen“-Feld, das den Chat mit Dokument-Kontext öffnet.

## UI-Stack

Jetpack Compose + Material 3 Expressive, AMOLED-Designsystem (`AmoledColors`),
`NavigationBar`, `ModalBottomSheet`, `FilterChip`, `Crossfade`-Tabwechsel,
Statusbadges/Pills. Keine WebViews, keine Fremd-UI-Bibliotheken.

## Nextcloud-Upload (WebDAV)

Konfiguration: System → Cloud/API → „Nextcloud WebDAV“. Server-URL, Nutzer und
**App-Passwort** (Nextcloud → Einstellungen → Sicherheit; nie das Hauptpasswort)
werden gespeichert — das Passwort verschlüsselt über CryptoVault. Uploads
laufen durch die NetworkFirewall (HTTPS bzw. privates LAN), benötigen
deaktiviertes `offlineOnly` und passieren PolicyEngine (Bestätigung). Ablage:
`<Basis>/<Jahr>/<Monat>/<Kategorie>`; Dateiname `<Datum>_<Original>_<md5:8>.<ext>`;
daneben eine `.json`-Sidecar mit allen Analyse-Daten (GPS, Gesichter, Schärfe,
dHash, Kategorie, Tags, Vision-Summary, Kamera). Nach jedem Upload wird die
Datei erneut heruntergeladen und Größe + MD5 gegen die lokale Originaldatei
verglichen — das Ergebnis wird pro Bild gemeldet. Lokale Originale bleiben
unverändert.

## Was bewusst NICHT geht (Android-Grenzen / Sicherheitsarchitektur)

- Kein stilles `SEND_SMS` / `CALL_PHONE` — nur Entwürfe (`prepare_*`).
- Kein Accessibility-Clicking, kein Shizuku, kein `MANAGE_EXTERNAL_STORAGE`.
- Kein programmgesteuertes Wi-Fi-An/Aus (ab Android 10 nur System-Bestätigung).
- Medien-Löschung nur über den 5-fach geschützten Papierkorb-Pfad.
- `UNTRUSTED_DATA` (Benachrichtigungen, SAF-Dateien, Shares) darf keine
  `HIGH_RISK`-Kategorien automatisch öffnen (Taint-Guard in `SessionMountState`).

## Beispiele für den Agenten

- „Verbinde meine Kopfhörer“ → `connectivity_list_bluetooth` → `connectivity_pair_bluetooth`
- „Verbinde das WLAN Zuhause-5GHz“ → `connectivity_list_wifi` → `connectivity_connect_wifi`
- „Was ist in der Nähe?“ → `connectivity_list_nearby`
- „Erstelle ein Dokument ‚Reiseplan' und füge eine Überschrift ‚Flüge' ein“
  → `coedit_create` → `coedit_insert` (`after_heading`)
- „Spiel den neuesten Song von … auf meinen Lautsprecher“ → `spotify_devices`
  → `spotify_player` (`transfer_device` + `play`)
