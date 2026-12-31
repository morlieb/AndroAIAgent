# AndroAIAgent v3.4.0 — On-Device AI Agent (powered by Apex Infer v16)

> ⚠️ **Wichtiger Hinweis / Disclaimer:** **AndroAIAgent** ist ein **eigenständiges, privates, experimentelles Open-Source-Projekt** und steht in **keiner Verbindung** zu Xiaomi, MediaTek, Qualcomm, Samsung, Google/Android, Spotify, YouTube, Hugging Face, NVIDIA, Nanbeige, Alibaba/Qwen, OpenBMB, Meta, Microsoft oder IBM. Die Nutzung erfolgt auf eigenes Risiko. Lies vor der Nutzung bitte die vollständigen [Haftungsausschlüsse & rechtlichen Hinweise (DISCLAIMER.md)](DISCLAIMER.md).
>
> 🤖 **Transparenzhinweis:** Dieses Projekt (Architektur, Quellcode, Tests und Dokumentation) wurde mit einem **KI-Coding-Agenten erstellt**. Bitte prüfe den Code eigenständig vor dem produktiven Einsatz.

**AndroAIAgent (`v3.4.0`)** ist ein gehärteter, zweisprachiger (**DE / EN**) On-Device-KI-Agent für moderne ARM64-Android-Flagships — **ohne Cloud-Zwang, ohne Abo und ohne Telemetrie**.

### Neu in `v3.4.0` (66 MCP-Tools · 15 Kategorien · Voice · Google · Galerie)
- **Mediensteuerung & Suche (`media`):** Aktive `MediaSession`-Inspektion (*Was läuft gerade?*), Transport- & Seek-Steuerung (`play/pause/stop/next/previous/seek_to`), **YouTube / YouTube Music**-Suche, **Spotify**-Suche/Autoplay sowie lokale `MediaStore.Audio`-Wiedergabe inkl. 0-Token-Fast-Paths.
- **Google Kalender & Ökosystem (`calendar` & `android`):** `CalendarContract.Instances`-Serienauflösung, Provider-Priorisierung (Google → Exchange/CalDAV → Lokal), wählbarer Standard-Schreibkalender (`Plan`-Tab), `RRULE`/`DURATION` & `ALL_DAY` UTC-Fix, Erinnerungen, Teilnehmer, Suche/Update/Löschen (`android-<id>`) sowie **`open_google_service`** (Calendar, Maps, Navigation, Tasks, Keep, Gmail, Drive) inkl. Maps-Navigation-Fast-Path.
- **Foto- & Video-Katalog + 5-fach Löschschutz (`gallery`):** Lokaler SQLite-Katalog (`DB v5`) mit `ExifInterface`, `FaceDetector`, `MediaMetadataRetriever`, `Geocoder`-Ortsauflösung (2-km-Cache), Laplacian-Schärfe, 9×8-dHash-Duplikatserkennung, optionaler Vision-LLM-Analyse (`analyzeImageBase64`) und nicht-destruktiver Album-Sortierung. **Strenger 5-fach Medien-Löschschutz (`gallery_request_trash_media`):** 1) standardmäßig komplett gesperrt, 2) Taint-Sperre nach externen Daten, 3) immun gegen Auto-Freigabe (auch Stufe 4), 4) 3s Countdown + Bestätigungswort (`PAPIERKORB`/`TRASH`) + Biometrie, 5) max. 5 Dateien & nur 30-Tage-Android-Papierkorb-Dialog.
- **Optimierte Sprachpipeline (`STT & TTS`):** Reiner Kotlin-`SpeechTextSanitizer` (`<think>`- & Code-Block-Filter, Link-Bereinigung, Satz-Chunking, DE/EN-Stopp-Kommandos), Inline-Streaming-`SpeechRecognizer` (API 33+ On-Device mit automatischem Online-Fallback, RMS-Pegel, Barge-In), `AudioFocus`-geducktes Chunk-TTS und optionaler **Hands-Free-Gesprächsloop**.
- **Package-ID:** `de.androaiagent.app` (`versionCode=16`, `versionName=3.4.0`, `16-KB` Page-Aligned)

### Basis aus `v3.0.0`–`v3.3.0` (Merged APK mit Apex Infer v16)
- **Engine-Wechsel (`llama.cpp` → [`Apex Infer v16`](https://github.com/morlieb/apex-infer)):** Als gepinntes Git-Submodule (`third_party/apex-infer`) über die stabile, reine C-ABI (`d9300/c_api.h`) eingebunden — liefert **1 gemeinsame APK**, während beide Repos unabhängig weiterentwickelt werden können (und dieselbe C-ABI für eine spätere iOS-`XCFramework`-App bereitsteht).
- **Play-Store-konforme 16-KB-Architektur:** `useLegacyPackaging = false`, `LOAD`-Alignment `0x4000`, `libandroaiagent_apex.so` unkomprimiert (`Stored`), kein `MANAGE_EXTERNAL_STORAGE`, kein `SEND_SMS`, kein `CALL_PHONE`, kein `BIND_ACCESSIBILITY_SERVICE`.
- **Runtime ARM64 ISA Dispatch:** Universelle `ARMv8.0`-Baseline mit automatischem Laufzeit-Dispatch auf `dotprod+fp16` und `i8mm+dotprod+fp16+bf16` + optionalem Vulkan 1.3 DP4A (`SG=16/32/64`).
- **Modernes Obsidian-Aurora Material 3 Expressive UI:** Modulares Compose-UI (`DesignComponents.kt`, `ChatScreen.kt`, `PlanScreen.kt`, `DocsScreen.kt`, `SystemScreen.kt`, `ModelsScreen.kt`, `McpScreen.kt`, `JobQueueScreen.kt`), Multi-Chat-Sessions, `mcp_close`, 5-stufiges Freigabesystem (`ApprovalTier 0–4`), dynamische Turns (`1–200`), Live-SoC-/ISA-/GB/s-Telemetrie, `Crossfade`-Navigation & Pill-Composer.

---

## ⚡ Spezielle Hardware-Optimierung für das Xiaomi 14T Pro
AndroAIAgent ist gezielt auf die Hardware-Architektur und das Thermikprofil des **Xiaomi 14T Pro** abgestimmt:

| Komponente | Spezifikation (Xiaomi 14T Pro) | Konkrete Optimierung in AndroAIAgent |
| :--- | :--- | :--- |
| **SoC / CPU** | MediaTek **Dimensity 9300+** All-Big-Core (`1× Cortex-X4 @ 3.4 GHz` + `3× Cortex-X4 @ 2.85 GHz` + `4× Cortex-A720 @ 2.0 GHz`) | **`4 Decode-Threads`** (optimiert für die 4× Cortex-X4-Kerne) & **`6 Prefill-Threads`** (4× X4 + 2× A720 für schnellen Prompt-Prefill mit thermischem Headroom) |
| **Befehlssatz / Kernels** | **ARMv9.2-A** (i8mm, dotprod, fp16, bf16) | **Apex Infer v16** mit Runtime-ISA-Dispatch (`ARMv8.0+` / `dotprod` / `i8mm`) & optionalem Vulkan 1.3 DP4A |
| **Arbeitsspeicher** | **12 GB LPDDR5X** | Kuratierte 1-Tipp-Modelle im Sweetspot **2,5–3,7 GB** (z. B. *Nanbeige 4.3 3B*, *Qwen 3.5 4B*, *NVIDIA Dory 2.0 4B*) + KV-Cache-Prefix-Stabilisierung |
| **KV-Cache & Prompt-Effizienz** | CPU-Prefill-Latenz bei langen System-Prompts | **KV-Cache-Prefix-Stabilisierung**: Rolle + eingeklapptes MCP-Verzeichnis + Memory stehen fix am Anfang, wechselnde Tool-Signaturen dahinter |
| **Thermik & Akku (HyperOS)** | Passive Smartphone-Kühlung unter Dauerlast | Eingebauter **Thermal & Battery Governor**: Warn-Cooldown `1,5 s` ab `40,0 °C`, Critical-Cooldown `5,0 s` ab `43,5 °C`, Energiespar-Drosselung unter `20 %` Akku |
| **Display** | 144 Hz CrystalRes AMOLED | Reines **`#000000` True-Black AMOLED Material 3 UI** für minimalen Stromverbrauch |
| **Hintergrund-Stabilität** | HyperOS Doze / Autostart-Management | **1-Tipp-HyperOS-Setup-Hilfe** direkt in der App (*Autostart*, *Akku-Ausnahme*, *App-Info für eingeschränkte Einstellungen*) + Foreground Service für unterbrechungsfreie Downloads |

---

## ✨ Funktionen im Überblick (`v3.4.0`)
- **3-Stufen MCP-Routing & isolierter `seq_id=1` Subagent:**
  - **Stufe 0 (Multi-Kategorie-Router):** Erkennt kombinierte Anfragen (z. B. *„Mails prüfen und Termin eintragen“* → `[notifications, calendar]`, *„Fotos sortieren“* → `[gallery]`, *„Spotify abspielen“* → `[media]`) mit **0 LLM-Tokens** und überspringt Begrüßungen/Smalltalk.
  - **Stufe 1 (`seq_id=1` KV-Cache-Subagent):** Mehrdeutige Aufgaben werden kontextfrei in einem eigenen KV-Slot (`0 MB Extra-RAM`) geroutet — der Haupt-KV-Cache auf `seq_id=0` bleibt erhalten.
  - **Stufe 2 (Ephemeres Menü-Pruning + `mcp_close`):** Alte `mcp_open`/`mcp_search`-Turns werden automatisch entfernt; offene Kategorien lassen sich gezielt schließen.
  - **Long-Horizon-Checkpointing:** Deduplizierte `facts`, gedeckelte `done`-Liste, expliziter `step`-Zähler & Checkpoint-Wiederherstellung pausierter Lade-Jobs (`resumeTask`).
- **Lade-Job-Warteschlange (`Jobs ⚡`):** Persistente SQLite-Queue + `WorkManager` mit **`setRequiresCharging(true)`** für Langlauf-Jobs (**10–50 Agent-Turns**).
- **Progressive-Disclosure-MCP (spart ~95 % Prompt-Tokens):**
  - **66 Tools in 15 Kategorien** eingeklappt als kompaktes Level-0-Verzeichnis.
  - **Flacher Session-Mount** (`mcp_open`, `mcp_close`, `mcp_search`), **Hybrid-Fast-Path**, **Auto-Collapse (TTL = 2 Turns)**, **Pin (max. 3)** & **Externer Streamable-HTTP-MCP-Client**.
- **Medien, Google & Galerie-Katalog:** YouTube/YT Music, Spotify, aktive `MediaSession`-Steuerung, Google/Exchange/CalDAV-Kalenderabgleich, Google-Service-Launcher, EXIF-/Gesichts-/Schärfe-/dHash-Galerie-Katalog & 5-fach geschützte Papierkorb-Anfragen.
- **Optimierte Voice-Pipeline:** Inline-STT mit Offline-Vorzug, RMS-Pegel, Barge-In, `SpeechTextSanitizer`, Chunk-TTS mit `AudioFocus` und optionalem Hands-Free-Loop.
- **Stufe-1 Android-Adapter (Opt-in, kein Accessibility/Shizuku):** Benachrichtigungen lesen (`UNTRUSTED_DATA`, OTP/TAN-Maskierung), **SAF-Ordner-Bridge**, Kontakte + Entwurfs-Intents (`ACTION_SENDTO`/`ACTION_DIAL`), sanfte Gerätesteuerung (DND, Lautstärke, Taschenlampe).
- **Produktivität & Backups:** Timer (exakte Alarme), Notizen, Todos + *Reconciler*, Tagesplaner, `.ics`-Export, Cron-Jobs, Habits, Gedächtnis, PDF/TXT/MD/CSV/JSON-Import, Undo & verschlüsselte Backups (PBKDF2 + AES-256-GCM).

## 🏗️ Architektur: 3-Stufen MCP-Routing & Progressive Disclosure

```mermaid
flowchart TD
    U["Nutzeranfrage / Voice"] --> R["Stufe 0: Multi-Kategorie-Router (0 LLM-Tokens)"]
    R -->|"1–2 Treffer"| M1["Top-Kategorien sofort gemountet"]
    R -->|"Mehrdeutig (kein Smalltalk)"| S1["Stufe 1: Isolierter MCP-Subagent (seq_id=1 KV)"]
    S1 -->|"0–2 IDs · seq_id=0 unberührt"| M1
    M1 --> E["Tool-Ausführung (Policy 0–4 + 5-fach Löschschutz)"]
    E --> P["Stufe 2: Ephemeres mcp_open/mcp_search Pruning"]
    P --> TTL["Auto-Collapse (TTL = 2 Turns) + Checkpoint"]
```

Details & die Android-15/16-/HyperOS-Analyse findest du unter [docs/Android_Agent_Befugnisse_und_MCP_Konzept.md](docs/Android_Agent_Befugnisse_und_MCP_Konzept.md).

## 🔐 Sicherheit & Play-Protect-Hinweis
- Details zur Policy-Engine, 5-fach Medien-Löschschutz, Taint-Tracking, SHA-256-Audit-Hash-Chain, `AndroidKeyStore`-Vault und Netzwerk-Firewall stehen in [SECURITY.md](SECURITY.md).
- **Hinweis bei Sideloading:** Weil die App den optionalen `NotificationListenerService` deklariert, kann Google Play Protects *Enhanced Fraud Protection* die APK-Installation aus dem Browser blockieren. Lösungen: **ADB (`adb install -r ...`)** nutzen oder Play Protect nur für die Installation kurz pausieren und direkt danach wieder aktivieren.

## 🛠️ Selbst bauen

Voraussetzungen: **JDK 21**, **Android SDK (API 35)**, **NDK `28.2.13676358`**, **CMake `3.31.6`**, **Gradle 8.8+**.

```bash
git clone --recursive https://github.com/morlieb/AndroAIAgent.git
cd AndroAIAgent

# Release-Signing optional über Umgebungsvariablen (niemals Keystore committen!):
export KEYSTORE_PATH=/pfad/zu/deinem.jks
export KEYSTORE_PASSWORD="..."
export KEY_ALIAS="..."
export KEY_PASSWORD="..."

gradle testReleaseUnitTest assembleRelease
```

## ⚖️ Lizenz & rechtliche Dokumente
- [LICENSE](LICENSE) — MIT-Lizenz (Quellcode)
- [DISCLAIMER.md](DISCLAIMER.md) — **Vollständige Haftungsausschlüsse, KI-/SLM-Hinweise, Marken- & Datenschutz-Disclaimer (DE/EN)**
- [SECURITY.md](SECURITY.md) — Sicherheitsarchitektur & Meldeweg
- [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) — Drittanbieter-Lizenzen (`Apex Infer`, AndroidX, Compose, PdfBox-Android)

---

## English Summary
**AndroAIAgent** (`de.androaiagent.app`, `v3.4.0`, `versionCode=16`) is an independent, offline-first Android AI agent **hardware-tuned for the Xiaomi 14T Pro** (MediaTek Dimensity 9300+, 12 GB LPDDR5X, embedded **Apex Infer v16** with runtime ARM64 ISA dispatch & optional Vulkan 1.3 DP4A, thermal/battery governor, true-black AMOLED Material 3 UI, 16-KB page aligned). Across **66 built-in tools / 15 MCP categories**, `v3.4.0` adds comprehensive **media playback & YouTube/Spotify search**, **Google Calendar & Workspace app integration** (with `CalendarContract.Instances` recurrence expansion & deduplication), an on-device **photo/video EXIF + visual catalog** protected by a **5-layer anti-delete barrier** (never auto-approved, 30-day Android Trash only), and an **optimized inline STT/TTS voice pipeline** with barge-in and optional hands-free looping. **This project was created with an AI coding agent.** Provided **"AS IS"** — read [DISCLAIMER.md](DISCLAIMER.md) before use.
