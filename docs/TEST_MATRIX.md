# AndroAIAgent — Testmatrix: Alle Funktionen & Testaufwand

Stand: `sandbox/test-experiment` (110 Tools, 20 Kategorien) + UI-/Motor-Funktionen. Jede Zeile = eine Funktion, die der Agent *angeblich* kann. Die Einteilung sagt, wie viel menschliche Aufsicht ein Test braucht.

**Legende:**
- **A — Ungesupervisiert:** reine Lesezugriffe, lokale/Offline-Funktionen, reversible Schreibzugriffe auf lokale Daten (Notizen, Todos, Co-Edit mit Versionsverlauf). Der Agent darf diese ohne Rückfrage ausführen und selbst prüfen.
- **B — Mensch muss bestätigen:** sichtbare Wirkung, Eingriffe ins System, externe Systeme (Kalender, Nextcloud, Spotify, Mesh, Medien), Benachrichtigungen, Bildschirmaktionen, Screenshots. Der Mensch muss die Funktion nach Ausführung bestätigen (sieht er das Richtige? Ist es sicher?).
- **C — Voraussetzungen:** Hardware, Berechtigungen oder externe Dienste, die vor dem Test stehen müssen (siehe Tabelle unten).

**Gesamt: 110 Tools** — Gruppe A: 45, Gruppe B: 65.


## Gruppe A — Ungesupervisiert testbar

| Tool | Kategorie | Berechtigung | Ebene | Funktion |
|---|---|---|---|---|
| `android_clipboard_read` | android | READ_ONLY | - | Liest die Android-Zwischenablage (als UNTRUSTED_DATA markiert). |
| `android_device_status` | android | READ_ONLY | - | Liest Akku, Temperatur, RAM & HyperOS-Status. |
| `export_calendar_ics` | calendar | READ_ONLY | - | Exportiert den Kalender als RFC-5545 .ics Datei. |
| `find_free_slots` | calendar | READ_ONLY | - | Findet freie Zeitfenster am Tag date_str ('YYYY-MM-DD'). |
| `list_calendar_events` | calendar | READ_ONLY | - | Zeigt lokale + Google/Android-Kalendereinträge (inkl. wiederkehrender Termine). |
| `list_calendars` | calendar | READ_ONLY | - | Listet alle verfügbaren Android-/Google-/Exchange-/CalDAV-Kalenderkonten mit ID & Schreibrecht. |
| `search_calendar_events` | calendar | READ_ONLY | - | Sucht Termine nach Titel/Ort/Beschreibung in Google/Android & lokalen Kalendern. |
| `coedit_diff` | coedit | READ_ONLY | READ_ONLY | Zeigt einen Zeilen-Diff zwischen der aktuellen Version und einer gespeicherten Version. |
| `coedit_history` | coedit | READ_ONLY | READ_ONLY | Listet gespeicherte Versionen eines Dokuments. |
| `coedit_open` | coedit | READ_ONLY | READ_ONLY | Liest ein Dokument komplett (für gemeinsame Bearbeitung). |
| `coedit_outline` | coedit | READ_ONLY | READ_ONLY | Zeigt die Überschriften-Struktur eines Dokuments. |
| `coedit_stats` | coedit | READ_ONLY | READ_ONLY | Zeigt Statistiken (Wörter, Zeichen, Zeilen, Absätze) eines Dokuments. |
| `lookup_contact` | comms | READ_ONLY | - | Sucht Telefonnummer/E-Mail eines Kontakts. |
| `connectivity_list_bluetooth` | connectivity | READ_ONLY | READ_ONLY | Listet gekoppelte Bluetooth-Geräte (Name, Adresse, verbunden). |
| `connectivity_list_nearby` | connectivity | READ_ONLY | READ_ONLY | Sucht per Bluetooth-LE-Scan nach Geräten in der Nähe (Name, Adresse, Entfernungshinweis). Verbindet nicht. |
| `connectivity_list_wifi` | connectivity | READ_ONLY | READ_ONLY | Scannt sichtbare Wi-Fi-Netze (SSID, Signalstärke, Band, gesichert/gemerkt). |
| `connectivity_status` | connectivity | READ_ONLY | READ_ONLY | Zeigt Bluetooth- und Wi-Fi-Status (nur lesen). |
| `list_cron_jobs` | cron | READ_ONLY | - | Listet alle Cronjobs. |
| `extract_document_tasks` | documents | READ_ONLY | - | Extrahiert Fristen und Daten aus allen Dokumenten. |
| `list_saf_files` | documents | READ_ONLY | - | Listet Dateien im verbundenen SAF-Ordner (z.B. Obsidian/Downloads). |
| `read_saf_file` | documents | READ_ONLY | - | Liest eine Text-/Markdown-Datei aus dem SAF-Ordner (UNTRUSTED_DATA). |
| `search_documents` | documents | READ_ONLY | - | Volltextsuche in importierten PDFs/Dokumenten (query). |
| `gallery_find_duplicates_and_blurry` | gallery | READ_ONLY | - | Findet ähnliche/doppelte Fotos (dHash) sowie unscharfe Bilder. |
| `gallery_scan_index` | gallery | READ_ONLY | - | Scannt & katalogisiert Fotos/Videos (EXIF, GPS-Ort, Gesichter, Schärfe, Duplikat-Hash). |
| `gallery_search` | gallery | READ_ONLY | - | Durchsucht den Medien-Katalog nach Text, Kategorie, Ort, Kamera, Album, Datum oder Gesichtern. |
| `list_habits` | habits | READ_ONLY | - | Zeigt Gewohnheiten und aktuelle Streaks. |
| `media_now_playing` | media | READ_ONLY | - | Zeigt aktuell laufende Medien-Sessions (Titel, Artist, App, Status, Position). |
| `spotify_devices` | media | READ_ONLY | - | Listet alle verfügbaren Spotify Connect Wiedergabegeräte und den aktuellen Spotify-Status. |
| `spotify_library` | media | READ_ONLY | - | Liest deine Spotify-Playlists, Songs einer Playlist, Lieblingssongs, zuletzt gehörte/Top-Songs oder sucht mit URIs. |
| `memory_search` | memory | READ_ONLY | - | Durchsucht gespeicherte Fakten (query). |
| `meshtastic_find` | meshtastic | READ_ONLY | READ_ONLY | Findet Meshtastic-Geräte in der Nähe (BLE-Scan, nur Namen Meshtastic_*). |
| `nextcloud_list` | nextcloud | READ_ONLY | READ_ONLY | Listet Dateien/Ordner in einem Nextcloud-Ordner (Standard: Basis-Ordner). |
| `nextcloud_plan_upload` | nextcloud | READ_ONLY | READ_ONLY | Vorschau: zeigt, wohin Bilder nach Analyse sortiert & benannt hochgeladen würden (ohne Upload). |
| `nextcloud_status` | nextcloud | READ_ONLY | READ_ONLY | Prüft die Nextcloud-Verbindung (WebDAV, App-Passwort). |
| `nextcloud_verify` | nextcloud | READ_ONLY | READ_ONLY | Verifiziert einen hochgeladenen Remote-Pfad: lädt ihn erneut herunter und vergleicht Größe & MD5 mit dem erwarteten Hash. |
| `list_notes` | notes | READ_ONLY | - | Listet aktuelle Notizen. |
| `search_notes` | notes | READ_ONLY | - | Volltextsuche in Notizen (query). |
| `screen_capture_status` | screen | READ_ONLY | READ_ONLY | Zeigt Zustand der Bildschirmaufnahme (Sitzung aktiv/abgelaufen/nie erteilt) und Accessibility-Aktivierung. |
| `list_timers` | timer | READ_ONLY | - | Zeigt aktive, abgelaufene oder abgebrochene Timer. |
| `auto_plan_day` | todos | READ_ONLY | - | Ordnet offene Todos intelligent freien Zeitfenstern eines Tages zu. |
| `list_todos` | todos | READ_ONLY | - | Listet offene oder erledigte Todos. |
| `reconcile_todos` | todos | READ_ONLY | - | Gleicht Todos × Kalender × Dokumente auf Fristen & Konflikte ab. |
| `calculate` | utils | READ_ONLY | - | Sichere Offline-Rechenfunktion (expression). |
| `convert_units` | utils | READ_ONLY | - | Offline-Einheitenumrechnung (value, from_unit, to_unit). |
| `daily_briefing` | utils | READ_ONLY | - | Erstellt das vollständige Tages-Briefing (Termine, Todos, Timer, Akku, Abgleich). |

## Gruppe B — Mensch muss bestätigen

| Tool | Kategorie | Berechtigung | Ebene | Funktion |
|---|---|---|---|---|
| `android_clipboard_write` | android | CONFIRM_REQUIRED | DEVICE_SYSTEM | Kopiert Text in die Android-Zwischenablage. |
| `android_native_alarm` | android | CONFIRM_REQUIRED | DEVICE_SYSTEM | Setzt direkt einen nativen Android-Wecker (hour, minute, label, skip_ui=true ohne Rückfrage-UI). |
| `android_native_timer` | android | CONFIRM_REQUIRED | DEVICE_SYSTEM | Startet direkt einen nativen Android-Uhr-Timer (skip_ui=true ohne Rückfrage-UI; für stillen In-App-Timer nutze set_timer). |
| `android_notify` | android | CONFIRM_REQUIRED | DEVICE_SYSTEM | Zeigt lokale Android-Benachrichtigung. |
| `android_speak` | android | CONFIRM_REQUIRED | DEVICE_SYSTEM | Liest Text per Offline-Android-TTS vor. |
| `open_google_service` | android | CONFIRM_REQUIRED | DEVICE_SYSTEM | Öffnet Google-Dienste (calendar, maps, maps_navigate, tasks, keep, gmail, drive) inkl. Ziel/Query. |
| `create_calendar_event` | calendar | CONFIRM_REQUIRED | LOCAL_DATA | Erstellt Kalendereintrag (auch Google Kalender, RRULE, Ganztägig, Erinnerung, Gäste). |
| `delete_calendar_event` | calendar | CONFIRM_REQUIRED | SENSITIVE_EXTERNAL | Löscht einen lokalen oder synchronisierten Google/Android-Termin ('android-<id>'). |
| `update_calendar_event` | calendar | CONFIRM_REQUIRED | LOCAL_DATA | Aktualisiert/verschiebt einen Termin (android-<id> für Google/Android-Kalender). |
| `coedit_append` | coedit | CONFIRM_REQUIRED | LOCAL_DATA | Hängt Text ans Ende eines Dokuments an. |
| `coedit_create` | coedit | CONFIRM_REQUIRED | LOCAL_DATA | Erstellt ein neues Dokument (Markdown) zum gemeinsamen Bearbeiten. |
| `coedit_delete_lines` | coedit | CONFIRM_REQUIRED | LOCAL_DATA | Löscht einen Zeilenbereich (1-basiert, inklusiv) aus einem Dokument. |
| `coedit_insert` | coedit | CONFIRM_REQUIRED | LOCAL_DATA | Fügt Text an einer Zeichenposition oder unter einer Überschrift ein. |
| `coedit_replace` | coedit | CONFIRM_REQUIRED | LOCAL_DATA | Ersetzt das erste Vorkommen eines Textes in einem Dokument. |
| `coedit_restore` | coedit | CONFIRM_REQUIRED | LOCAL_DATA | Stellt eine gespeicherte Version eines Dokuments wieder her (aktuelle Version wird vorher gesichert). |
| `prepare_call` | comms | CONFIRM_REQUIRED | - | Öffnet die Wähltastatur mit Nummer (kein automatischer Anruf). |
| `prepare_email` | comms | CONFIRM_REQUIRED | - | Öffnet einen E-Mail-Entwurf (kein stilles Senden!). |
| `prepare_sms` | comms | CONFIRM_REQUIRED | - | Öffnet einen SMS-Entwurf (kein stilles Senden!). |
| `connectivity_bluetooth_toggle` | connectivity | CONFIRM_REQUIRED | DEVICE_SYSTEM | Bluetooth aus-/einschalten. Einschalten erfordert die System-Bestätigung. |
| `connectivity_connect_wifi` | connectivity | CONFIRM_REQUIRED | DEVICE_SYSTEM | Fragt eine Wi-Fi-Verbindung per SSID an (System-Bestätigung nötig). Passphrase wird nie gespeichert. |
| `connectivity_disconnect_wifi` | connectivity | CONFIRM_REQUIRED | DEVICE_SYSTEM | Trennt die aktuelle Wi-Fi-Verbindung. |
| `connectivity_forget_bluetooth` | connectivity | CONFIRM_REQUIRED | DEVICE_SYSTEM | Entkoppelt (vergisst) ein Bluetooth-Gerät per Adresse (Android 13+). |
| `connectivity_pair_bluetooth` | connectivity | CONFIRM_REQUIRED | DEVICE_SYSTEM | Startet die Kopplung (Pairing) mit einem Bluetooth-Gerät per Adresse. Bestätigung am Gerät nötig. |
| `create_cron_job` | cron | CONFIRM_REQUIRED | LOCAL_DATA | Legt wiederkehrenden Cronjob an (name, schedule, action_type, payload?). |
| `delete_cron_job` | cron | CONFIRM_REQUIRED | - | Löscht einen Cronjob per ID oder Name. |
| `open_settings` | device | CONFIRM_REQUIRED | DEVICE_SYSTEM | Öffnet eine erlaubte Android-/HyperOS-Einstellungsseite. |
| `set_dnd` | device | CONFIRM_REQUIRED | - | Aktiviert oder deaktiviert 'Nicht stören' (DND). |
| `set_flashlight` | device | CONFIRM_REQUIRED | DEVICE_SYSTEM | Schaltet die Taschenlampe ein oder aus (optional duration_seconds für Auto-Aus). |
| `set_volume` | device | CONFIRM_REQUIRED | DEVICE_SYSTEM | Setzt Lautstärke (media, ring, alarm, notification) in %. |
| `write_saf_note` | documents | CONFIRM_REQUIRED | LOCAL_DATA | Speichert eine .md/.txt-Notiz im verbundenen SAF-Ordner. |
| `gallery_analyze_vision` | gallery | READ_ONLY | - | Analysiert Bild-/Video-Inhalte (Offline-Heuristik + optional Cloud Vision-LLM bei API-Modus). |
| `gallery_organize_album` | gallery | CONFIRM_REQUIRED | LOCAL_DATA | Ordnet Medien einem virtuellen Album zu oder kopiert sie non-destruktiv in Pictures/Movies/AndroAIAgent/<Album>. |
| `gallery_request_trash_media` | gallery | CONFIRM_REQUIRED | SENSITIVE_EXTERNAL | Streng geschützt: Beantragt Verschieben von max. 5 Medien in den 30-Tage-Android-Papierkorb (immer 5-fach gesichert). |
| `add_habit` | habits | CONFIRM_REQUIRED | LOCAL_DATA | Legt eine Gewohnheit mit Streak-Tracker an. |
| `check_in_habit` | habits | CONFIRM_REQUIRED | LOCAL_DATA | Hakt eine Gewohnheit für heute ab (erhöht Streak). |
| `media_control` | media | CONFIRM_REQUIRED | DEVICE_SYSTEM | Steuert Wiedergabe (play/pause/stop/next/previous/seek_forward_15s/seek_backward_15s/seek_to). |
| `media_play_anything` | media | CONFIRM_REQUIRED | DEVICE_SYSTEM | Spielt/sucht beliebige Medien oder Links (auto, spotify, youtube, youtube_music, podcast, local). |
| `media_search_spotify` | media | CONFIRM_REQUIRED | DEVICE_SYSTEM | Sucht und spielt Songs, Künstler, Alben, Playlists oder Podcasts direkt in der Spotify-App. |
| `media_search_youtube` | media | CONFIRM_REQUIRED | DEVICE_SYSTEM | Sucht oder startet Videos/Songs auf YouTube oder YouTube Music. |
| `spotify_jam` | media | CONFIRM_REQUIRED | DEVICE_SYSTEM | Spotify Jam Steuerung: Status prüfen, Jam-Link öffnen, Spotify-Jam-UI starten oder Songs in die Jam-Warteschlange legen. |
| `spotify_player` | media | CONFIRM_REQUIRED | DEVICE_SYSTEM | Steuert Spotify Connect: play (URI/Suche), pause, next, previous, seek, queue, transfer_device, shuffle, repeat, volume. |
| `spotify_playlist_manage` | media | CONFIRM_REQUIRED | LOCAL_DATA | Erstellt Spotify-Playlists, fügt Songs hinzu oder speichert/entfernt Lieblingssongs. |
| `memory_save` | memory | CONFIRM_REQUIRED | LOCAL_DATA | Speichert einen persönlichen Fakt dauerhaft (key, value). |
| `meshtastic_list_nodes` | meshtastic | CONFIRM_REQUIRED | DEVICE_SYSTEM | Listet alle Knoten der Meshtastic-Knotendatenbank (Namen, Hops, SNR, Position, Akku) über BLE. |
| `meshtastic_read` | meshtastic | CONFIRM_REQUIRED | DEVICE_SYSTEM | Verbindet per Bluetooth LE mit einer Meshtastic-Antenne und liest Gerätedaten, Knotendatenbank und Pakete aus (PhoneAPI-Handshake). |
| `meshtastic_send_text` | meshtastic | CONFIRM_REQUIRED | DEVICE_SYSTEM | Sendet eine Textnachricht als Broadcast über das Meshtastic-Mesh (per BLE PhoneAPI). |
| `nextcloud_upload_images` | nextcloud | CONFIRM_REQUIRED | SENSITIVE_EXTERNAL | Lädt analysierte Bilder sortiert nach Nextcloud hoch (mit Analyse-Sidecar) und verifiziert jeden Upload per Download-MD5. |
| `append_note` | notes | CONFIRM_REQUIRED | LOCAL_DATA | Hängt Text an bestehende Notiz an (note_ref, content). |
| `create_note` | notes | CONFIRM_REQUIRED | LOCAL_DATA | Erstellt eine lokale Markdown-Notiz (title, content, tags?). |
| `clear_notifications_cache` | notifications | CONFIRM_REQUIRED | LOCAL_DATA | Leert den lokalen Benachrichtigungs-Zwischenspeicher. |
| `read_notifications` | notifications | READ_ONLY | - | Liest die letzten Benachrichtigungen (optional Filter; immer UNTRUSTED_DATA). |
| `screen_back` | screen | CONFIRM_REQUIRED | DEVICE_SYSTEM | Drückt die Android-Zurück-Taste. |
| `screen_home` | screen | CONFIRM_REQUIRED | DEVICE_SYSTEM | Geht zum Android-Homescreen. |
| `screen_open_app` | screen | CONFIRM_REQUIRED | DEVICE_SYSTEM | Öffnet eine App per Paketname oder Anzeigename. |
| `screen_screenshot` | screen | READ_ONLY | READ_ONLY | Macht einen Screenshot. Mit externem Vision-Modell wird er beschrieben; lokal nur Metadaten. |
| `screen_see` | screen | READ_ONLY | READ_ONLY | Liest die aktuelle Bildschirm-Oberfläche (UI-Baum: App, Buttons, Texte, Positionen). |
| `screen_send_screenshot` | screen | READ_ONLY | READ_ONLY | Macht einen Screenshot und leitet ihn als Bild direkt in den Chat an den Nutzer weiter (mit Vision-Beschreibung, falls verfügbar). |
| `screen_swipe` | screen | CONFIRM_REQUIRED | DEVICE_SYSTEM | Führt eine Wischgeste von (x1,y1) nach (x2,y2) aus (z. B. scrollen). |
| `screen_tap` | screen | CONFIRM_REQUIRED | DEVICE_SYSTEM | Tippt auf ein Element (per Text/ID) oder auf Koordinaten (x, y). |
| `screen_type` | screen | CONFIRM_REQUIRED | DEVICE_SYSTEM | Gibt Text in das fokussierte Eingabefeld ein. |
| `cancel_timer` | timer | CONFIRM_REQUIRED | LOCAL_DATA | Bricht einen aktiven Timer per ID, Label oder 'latest' ab. |
| `set_timer` | timer | CONFIRM_REQUIRED | LOCAL_DATA | Startet AlarmManager-Timer (duration_seconds, label). |
| `add_todo` | todos | CONFIRM_REQUIRED | LOCAL_DATA | Fügt Todo hinzu (title, due_date?, priority?, category?). |
| `complete_todo` | todos | CONFIRM_REQUIRED | LOCAL_DATA | Markiert ein Todo als erledigt (todo_ref). |
| `update_todo` | todos | CONFIRM_REQUIRED | LOCAL_DATA | Aktualisiert Frist/Priorität/Status eines Todos. |

## Gruppe C — Voraussetzungen vor dem Test

| Voraussetzung | Betrifft | Wie freigeben |
|---|---|---|
| Accessibility-Service aktiv | `screen_*` (Aktionen, `screen_see`) | System → oberste Karte → „1. Accessibility-Zugriff aktivieren" → Dienst einschalten |
| MediaProjection-Sitzung aktiv | `screen_screenshot`, `screen_send_screenshot` | System → oberste Karte → „2. Bildschirmaufnahme erlauben" → „Gesamten Bildschirm teilen" → „Bildschirm teilen" |
| Gerätesteuerung erlaubt (`deviceControlAllowed`) | `device_*`, `screen_*` (Aktionen), `connectivity_*` (Änderungen), `meshtastic_*` | System → HyperOS → Gerätesteuerung einschalten |
| Bluetooth-Berechtigungen | `connectivity_*`, `meshtastic_*` | Beim ersten Start abgefragt; bei Bedarf erneut erteilen |
| Standortberechtigung | `connectivity_list_wifi` | Beim ersten Start abgefragt |
| Externes API-Modell (Vision-fähig) | `screen_screenshot`, `screen_send_screenshot`, `gallery_analyze_vision`, Bild-Anhänge | Cloud-API-Modell mit Vision (z. B. GPT-4o, Claude, Qwen-VL) — text-only Modelle beschreiben keine Bilder |
| Nextcloud-Server + App-Passwort | `nextcloud_*` | System → Cloud/API → Nextcloud konfigurieren (App-Passwort, nie Hauptpasswort) |
| Spotify-Konto + OAuth | `spotify_*` | System → Cloud/API → Spotify verbinden |
| Meshtastic-Knoten in Reichweite | `meshtastic_*` | BLE-Knoten einschalten, in Reichweite halten |
| SAF-Ordner verbunden | `documents_*` (SAF), `write_saf_note` | Docs → Ordner verbinden (z. B. Obsidian/Downloads) |
| Benachrichtigungs-Zugriff | `read_notifications` | Android-Einstellungen → Benachrichtigungen → Zugriff erlauben |
| Kontakte-Berechtigung | `lookup_contact` | Beim ersten Start abgefragt |

## UI- & Motor-Funktionen (kein Tool, aber testbar)

| Funktion | Bereich | Aufwand |
|---|---|---|
| Motor: Embedded Apex-Infer (ARM64, lokal) | Modelle | A — Modell laden, kurze Frage stellen |
| Motor: Externe OpenAI-API (Cloud) | Modelle | A — Schlüssel setzen, Frage stellen |
| Motor: Demo-Mock (Offline) | Modelle | A |
| Stimme: Spracheingabe (STT) + Hands-Free-Loop | Chat | B — Mensch spricht & hört zu |
| Stimme: Vorlesen (TTS) | Chat | B — Mensch hört zu |
| Bilder an Agent senden (Anhang + Teilen-Intent) | Chat | B — Mensch sieht Vorschaubild & Antwort |
| Chat-Sitzungen: anlegen, umbenennen, pinnen, löschen | Chat | A |
| Plan-Tab: Tagesplan aus Todos/Kalender | Plan | A (Lesen) |
| Docs-Tab: Notizen/Dokumente/Galerie-Katalog/Co-Edit-Editor | Docs | B — Mensch bearbeitet gemeinsam |
| Modelle: HuggingFace-Suche, Download, aktive Modellwahl | Modelle | B — Download groß; Mensch bestätigt |
| System: Cronjobs, Langlauf-Tasks, Backups (export/import verschlüsselt) | System | B — Backup-Datei wird angezeigt; Import bestätigt |
| MCP: Kategorien pinnen/deaktivieren, Progressive Disclosure | System/MCP | A |
| Freigaben (Approval-Tiers 0–4, Biometrie) | System | B — Mensch gibt wirklich frei |
| Multi-Tool-Calling (bis 4 unabhängige Aufrufe/Schritt) | Motor | A — z. B. „Timer + Todo + Notiz" in einem Satz |
| Bilder im Chat anzeigen (Anhänge & Agent-Screenshots) | Chat | B — Mensch sieht das Bild |
| Datenschutz: FLAG_SECURE, App-Lock (Biometrie) | System | B — Mensch sieht Sperrbildschirm |

## Testauftrag für den Agenten (kopieren & einfügen)

```
Führe einen vollständigen Selbsttest durch, basierend auf docs/TEST_MATRIX.md.
Regeln:
1. Gruppe A zuerst, vollständig und ohne Rückfrage. Erstelle Testdaten mit dem
   Präfix "TEST-" und räume sie danach wieder auf. Melde pro Tool: OK / FEHLER
   mit exakter Fehlermeldung.
2. Gruppe B NICHT selbstständig ausführen. Sage mir stattdessen, welche
   Funktionen ich nacheinander bestätigen muss, und warte nach jeder auf meine
   Antwort ("OK" oder "Abbruch").
3. Niemals: echte Kontakte anrufen/malen, echte SMS/Mails senden, Medien löschen
   (nur Papierkorb-Test mit einem Duplikat, wenn vorhanden), Passwörter oder
   Zahlungsdaten eingeben, Spiele automatisieren (nur screen_see/screen_screenshot
   zur Prüfung).
4. Bei jedem Fehler: Tool-Name, Schritt, exakte Fehlermeldung und ob es an
   fehlenden Berechtigungen, fehlendem Modell oder am Tool selbst liegt.
5. Am Ende: Gesamtübersicht OK/Fehler je Gruppe und die Liste der
   Voraussetzungen, die noch fehlen.
```

