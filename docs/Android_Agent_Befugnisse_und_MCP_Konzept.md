# Android-Agent: Sinnvolle Befugnisse, Handlungsoptionen & MCP-Konzept für kleine Kontextfenster

> Grundlage: Analyse des aktuellen **AndroAIAgent** (`38` eingebaute Tools in `10` Kategorien), Android 15/16 APIs (inkl. *AppFunctions*, *Health Connect*, *Restricted Settings*), Xiaomi HyperOS-Besonderheiten (14T Pro) sowie aktuelle *Progressive Tool Disclosure*-Patterns (2025/2026).

---

## 1. Realistische Befugnisse & Handlungsoptionen auf Android (15/16 & HyperOS)

Ein leichtgewichtiger 3B-Agent auf dem Smartphone sollte **API-/Intent-basiert vor UI-Steuerung** arbeiten. UI-Scraping (*Accessibility*) ist fehleranfällig, langsam und riskant gegenüber Prompt-Injections.

### 1.1 Empfohlene Fähigkeits-Matrix nach Risikostufe

| Stufe | Bereich / API | Konkrete Handlungsoptionen | Android-Berechtigung / Mechanismus | Empfehlung für 3B-Agent |
| :--- | :--- | :--- | :--- | :--- |
| **Stufe 0 – Bereits aktiv (v2.0)** | Produktivität & System-Basics | Timer, Notizen, Todos + Abgleich, Kalender + ICS, Cron-Jobs, Dokumenten-Extraktion, Habits, Gedächtnis, Rechner, Briefing, Akkustatus, TTS, Zwischenablage, nativer Wecker/Timer | `READ/WRITE_CALENDAR`, `SET_ALARM`, `SCHEDULE_EXACT_ALARM`, `POST_NOTIFICATIONS`, `RECORD_AUDIO`, `FOREGROUND_SERVICE` | **Standard – sicher & stabil** |
| **Stufe 1 – Schnell & sehr sinnvoll (Empfehlung v2.1)** | **Benachrichtigungen (Lesen + Antworten)** | Eingehende Nachrichten zusammenfassen, OTPs/Termine aus Benachrichtigungen extrahieren, Termine erkennen, *Quick Reply* nur nach Bestätigung | `NotificationListenerService` *(HyperOS: „Eingeschränkte Einstellungen zulassen“ + Sicherheits-Countdown)* | **Hoher Nutzen**, strikt als `UNTRUSTED_DATA` markieren! |
| **Stufe 1 – Schnell & sehr sinnvoll** | **Dateien & Ordner (SAF)** | Ausgewählten Ordner (z. B. *Downloads*, *Obsidian-Vault*, *Rechnungen*) lesen, durchsuchen, Markdown-Notizen speichern | Storage Access Framework (`ACTION_OPEN_DOCUMENT_TREE` + persistierte URI) – **keine** breite Speicher-Permission nötig | **Sehr empfehlenswert** (Privacy-by-Design) |
| **Stufe 1 – Schnell & sehr sinnvoll** | **Kontakte & Kommunikations-Entwürfe** | Nummer/E-Mail nachschlagen; SMS, E-Mail, WhatsApp oder Anruf **nur als vorbefüllten Entwurf öffnen** (kein stilles Senden!) | `READ_CONTACTS` + `ACTION_SENDTO` / `ACTION_DIAL` (Intents ohne `SEND_SMS`/`CALL_PHONE`) | **Perfekter Kompromiss** – umgeht Android-15-SMS-Sperre & verhindert Fehlsendungen |
| **Stufe 1 – Schnell & sehr sinnvoll** | **Gerätesteuerung (sanft)** | „Nicht stören“ (DND), Lautstärke/Stumm, Bildschirmhelligkeit, Taschenlampe, Mediensteuerung (Play/Pause/Next), Quick-Settings-Kacheln | `ACCESS_NOTIFICATION_POLICY`, `MODIFY_AUDIO_SETTINGS`, `WRITE_SETTINGS` (optional), `CAMERA` (nur Torch via `CameraManager`) | **Gut kontrollierbar**, klare Undo-Möglichkeit |
| **Stufe 1 – Schnell & sehr sinnvoll** | **Standort & Routen / Smart Home** | Einmaliger Standort („wie lange bis nach Hause?“), Geo-Intent zu Maps, lokale LAN-Webhooks (Home Assistant / n8n / Proxmox) | `ACCESS_COARSE_LOCATION` / `FINE_LOCATION` (bei Nutzung), lokales Netzwerk (Android 16: *Local Network Permission* beachten) | **Sehr stark** mit HTTP-Allowlist für lokale IPs/Domains |
| **Stufe 2 – Optional / Power-User** | **Health Connect** | Schlafdauer, Schritte, Trainings lesen → in Tagesplanung / Habit-Tracker einfließen lassen (kein Schreiben sensibler Daten) | Granulare `Health Connect`-Leseberechtigungen (ab Android 14+ im System integriert; ab Android 16 feingranularer) | **Optionales Opt-in-Modul**, nur Read-Only |
| **Stufe 2 – Optional / Power-User** | **Tasker / MacroDroid-Bridge** | Komplexe Geräte-Automationen (WLAN/Bluetooth-Routinen, NFC, Auto-Profile) über freigegebene Intents anstoßen | Explizite Broadcast-/Intent-Brücke mit Allowlist definierter Makro-Namen | **Sauberer als Root/Shizuku**, volle Nutzerkontrolle |
| **Stufe 2 – Optional / Power-User** | **Android AppFunctions (Android 16+)** | Andere Apps wie einen **lokalen MCP-Server** aufrufen (ohne App zu öffnen), sobald Apps `@AppFunction` bereitstellen | Android *App Intelligence* / *AppFunctions*-API (im Aufbau auf Android 16+) | **Zukunftsstandard** – Architektur darauf vorbereiten |
| **Stufe 3 – Bewusst vermeiden (oder nur streng isoliert)** | **Stilles `SEND_SMS` / `CALL_PHONE`** | Nachrichten/Anrufe ohne Rückfrage senden | Seit Android 15 für Sideload-APKs hart eingeschränkt (*hard-restricted*) | **Nicht empfehlen** – stattdessen Intent-Entwurf |
| **Stufe 3 – Bewusst vermeiden** | **AccessibilityService („Screen Clicker“)** | Fremde Apps durch Tippen/Lesen fernsteuern | `BIND_ACCESSIBILITY_SERVICE` | **Hohes Risiko** (Banking/Prompt-Injection) + HyperOS deaktiviert den Dienst oft aggressiv |
| **Stufe 3 – Bewusst vermeiden** | **Shizuku (ADB-Rechte)** | System-Befehle, App-Standby/Doze steuern, WLAN/BT direkt schalten | Shizuku-Dienst (ADB-Ebene; unter HyperOS instabil nach Doze/Reboot) | **Nur Experte / separates Plugin**, niemals Default |

### 1.2 Wichtigste HyperOS-Besonderheiten (Xiaomi 14T Pro)
1. **Eingeschränkte Einstellungen (Android 15+):** Für `NotificationListenerService` oder optionale `Accessibility`-Funktionen müssen Sideload-APKs einmalig freigeschaltet werden (*App-Info → ⋮ → Eingeschränkte Einstellungen zulassen*).
2. **Hintergrund-Überleben:** Für Cron-Jobs und lange Agenten-Läufe braucht die App unter HyperOS *Autostart = An*, *Energiesparen = Keine Beschränkungen* und *Sperren in Zuletzt geöffnet*.
3. **Sicherheit nach EU AI Act (Art. 50) & Hardening:** Jede Aktion, die Daten nach außen gibt oder Systemzustände dauerhaft verändert, bleibt hinter einer deterministischen Bestätigung (**Approval Sheet**) – externe Inhalte (Benachrichtigungen, geteilte Texte, Dokumente, Webhooks) gelten strikt als `UNTRUSTED_DATA`.

---

## 2. MCP-Konzept für kleine Kontextfenster („AndroAIAgent-MCP“)

### 2.1 Das konkrete Problem (gemessen in diesem Projekt!)

In `BuiltInTools.kt` gibt es aktuell **38 Tools** in **10 Kategorien**:
`timer (3)`, `notes (4)`, `todos (6)`, `calendar (5)`, `cron (3)`, `documents (2)`, `habits (3)`, `memory (2)`, `utils (3)`, `android (7)`.

| Strategie | Geschätzte Prompt-Größe (DE) | Anteil eines 4.096-Token-Kontexts | Problem auf 3B-SLM |
| :--- | :--- | :--- | :--- |
| Alle 38 Tools als volles MCP JSON-Schema | **~17.100 Zeichen (~4.275 Tokens)** | **> 100 %** | Kontext sprengt sofort das Modell |
| Alle 38 Tools als kompakte Signatur | **~5.517 Zeichen (~1.380 Tokens)** | **~34 %** | Langsamer CPU-Prefill + Halluzinationen bei falschen Tool-Namen |
| **Empfohlen: Progressive Categories + Session-Mount** | **~180–260 Tokens (Start)** / **~350–650 Tokens (aktiv)** | **~5–16 %** | **Schnell, präzise, skalierbar auf 100+ MCP-Tools** |

---

### 2.2 Entscheidung: Ausklappbare Kategorien **mit Session-Mount** (statt `call_tool(json_string)`)

Viele Desktop-Lösungen (z. B. *Code Mode* von Cloudflare oder generische MCP-Proxys) nutzen ein Meta-Tool `call_tool(name, arguments_json)` oder lassen das LLM Code schreiben.
**Für 3B-Modelle (Nanbeige 4.3 3B, Qwen 3.5 / 2.5 3B) ist beides riskant**, weil:
- doppelt escapte JSON-Strings (`"args":"{\"title\":\"...\"}"`) bei kleinen Modellen oft zu Syntaxfehlern führen,
- *Code Mode* erst ab vielen parallelen Fan-Outs (~16+ Tools) punktet und eine eigene Sandbox braucht.

**Bessere Architektur für Mobile-SLMs: 3-Ebenen Progressive Discovery mit flachem *Session-Mount***

```mermaid
flowchart TD
    U["Nutzeranfrage"] --> R["Stufe 0: Deterministischer Router (0 LLM-Tokens)"]
    R -->|"Eindeutiger Treffer (z. B. 'Timer 10m')"| M1["Kategorie auto-gemountet (max. 1 Kategorie / 3-6 Tools)"]
    R -->|"Unklar / Multi-Step / Externes MCP"| L0["Stufe 1: Eingeklapptes MCP-Verzeichnis (~110 Tokens) + Meta-Tool mcp_open"]
    L0 -->|"Agent wählt mcp_open(categories=['notes','calendar'])"| L1["Stufe 2: Session-Mount (flaches JSON-Schema für nächsten Turn)"]
    M1 --> EXE["Agent ruft Tool direkt & flach via json_schema auf"]
    L1 --> EXE
    EXE --> TTL["Auto-Collapse (LRU / TTL = 2 Turns)"]
    TTL --> L0
```

#### Ebene 0 – Eingeklapptes Verzeichnis (immer im System-Prompt, ~110–180 Tokens)
Der Agent sieht zunächst **nur** kompakte Kategorien (1 Zeile pro Kategorie/Server, **keine** Parameter-Schemas):

```text
TOOLS (eingeklappt — nutze mcp_open für Details):
• timer(3): Timer setzen, listen, abbrechen
• notes(4): Notizen erstellen, anhängen, suchen, listen
• todos(6): Aufgaben, Status, Abgleich, Tagesplan
• calendar(5): Termine, freie Slots, ICS-Export
• cron(3): Wiederkehrende Aufgaben/Jobs
• documents(2): Lokale Dokumente durchsuchen, Aufgaben extrahieren
• habits(3): Gewohnheiten anlegen, abhaken, listen
• memory(2): Fakten merken & abrufen
• utils(3): Rechner, Einheiten, Tages-Briefing
• android(7): Gerätestatus, Notification, TTS, Zwischenablage, Wecker
• mcp:home(8)*: Home Assistant (Licht, Klima, Szenen) [extern]
```
*(Mit `*` markierte Kategorien = externe MCP-Server, z. B. über lokales LAN/HTTPS.)*

#### Ebene 1 – Meta-Tools (winzig, fest verankert)
Statt vieler Such-Tools reichen für 3B-Modelle **genau 2** einfache Aktionen in `SchemaProtocol`:
1. **`mcp_open(category: string)`** — Klappt genau eine Kategorie (bzw. einen externen MCP-Server-Tag) auf.
2. **`mcp_search(query: string)`** — Optional, erst wenn **> 15 Kategorien / externe MCP-Server** verbunden sind (lokaler BM25/Keyword-Abgleich in Kotlin, gibt Top-5-Treffer als Namen zurück — kein Embedding-Modell nötig!).

#### Ebene 2 – Flacher **Session-Mount** (der Trick für 3B-Zuverlässigkeit)
Wenn der Agent `mcp_open(category="calendar")` aufruft:
- Der Host lädt die kompakten Signaturen dieser **einen** Kategorie (z. B. 5 Tools, ~160 Tokens).
- **Entscheidend:** Für den **nächsten Turn** werden genau diese 5 Tools **direkt als flache `enum`-Aktionen** in `SchemaProtocol.buildActionResponseFormat(...)` eingehängt (`json_schema` strict mode)!
- Das 3B-Modell muss also **niemals** Parameter in einen String escapen.
- **Speicher-/Kontext-Deckel:**
  - `MAX_OPEN_CATEGORIES = 2` (oder hartes Budget: **`MAX_MOUNTED_TOOLS = 8`** / **`MAX_SCHEMA_TOKENS = 450`**).
  - **Auto-Collapse (TTL = 2 Turns):** Nach 2 ungenutzten Turns klappt eine Kategorie automatisch wieder ein (LRU), damit das Kontextfenster über lange Aufgaben schlank bleibt.

#### Ebene 3 – Deterministischer Fast-Path (Hybrid mit bestehendem `ToolRouter.kt`)
Für **~80 % der Anfragen** spart man den extra Roundtrip komplett:
- Sagt der Nutzer *„Stell einen Timer auf 10 Minuten“*, erkennt der bestehende Keyword-Router (`ToolRouter.kt`) `timer` deterministisch in < 1 ms und mountet `timer(3)` **sofort im Turn 1**.
- Die restlichen Kategorien bleiben trotzdem als 1-Zeilen-Index sichtbar, falls der Agent im nächsten Schritt spontan merkt, dass er zusätzlich `calendar` oder `notes` braucht.

### 2.3 Bonus: Sicherheits-Härtung direkt im MCP-Router
1. **Taint-Sperre gegen Prompt-Injection:** Sobald der aktuelle Agent-Lauf Daten aus einer `UNTRUSTED_DATA`-Quelle gelesen hat (z. B. Benachrichtigung, geteilter Text, Dokument, externer MCP-Server), **verweigert der Host** automatisch das Aufklappen riskanter Kategorien (`android:write`, `comms`, `mcp:*:write`) ohne manuelle Nutzer-Freigabe.
2. **Read/Write-Splitting bei großen MCP-Servern:** Große externe MCP-Server werden automatisch in z. B. `mcp:ha_read` und `mcp:ha_control` getrennt — so kann das System Lese-Rechte getrennt von Schalt-Rechten freigeben und hält jede Kategorie ≤ 6–8 Tools.
3. **Konfigurierbare „Pinned“-Kategorie:** Im UI (Tab *Tools/MCP*) kann der Nutzer bis zu 3 häufig genutzte Kategorien dauerhaft ausklappen („Anpinnen“) oder externe MCP-Server mit einem Schalter komplett stummschalten (0 Tokens!).
4. **Sichtbares Budget-UI (2026 Standard):** Eine kleine Token-Anzeige pro MCP-Kategorie (*„Eingeklappt: ~12 Tok · Ausgeklappt: ~180 Tok“*) macht für den Nutzer transparent, warum das System schnell bleibt.

---

## 3. Konkreter Umsetzungsplan für AndroAIAgent (v2.1)

1. **`McpCatalog.kt` & `ProgressiveToolRouter.kt`** (Erweiterung von `ToolRouter.kt` & `SchemaProtocol.kt`):
   - `ToolCategoryDescriptor` (ID, Titel DE/EN, 1-Zeilen-Kurzbeschreibung, Risiko-Level, geschätzte Tokens).
   - `SessionMountState` (offene Kategorien, TTL-Zähler, hartes Limit `maxMountedTools = 8`).
   - Meta-Action `mcp_open` (+ `mcp_search` ab > 15 Kategorien).
2. **Stufe-1-Android-Adapter (Opt-in):**
   - `NotificationListenerService` (mit HyperOS-Onboarding-Hinweis für *Eingeschränkte Einstellungen*).
   - SAF-Ordner-Bridge (`ACTION_OPEN_DOCUMENT_TREE`) für echte Dokumente/Obsidian-Notes.
   - Kontakt-Lookup + Intent-Entwürfe (`ACTION_SENDTO` / `ACTION_DIAL`) + sanfte Gerätesteuerung (DND/Audio/Torch).
3. **MCP-Client-Layer (v2.2):**
   - Streamable-HTTP MCP-Client (mit HTTPS-/LAN-Allowlist, analog zur HF-Allowlist) + automatisches Kategorisieren (`<= 8` Tools/Gruppe).
   - UI-Liste mit **ausklappbaren Kategorien**, „Anpinnen“-Switch, Token-Anzeige und Read-Only/Approval-Badge.
4. **Unit-Tests:** Nachweis, dass Prompt-Größe im Start-Turn < 300 Tokens bleibt, `mcp_open` korrekt mountet/kollabiert und `UNTRUSTED_DATA` keine kritischen Kategorien öffnen kann.
