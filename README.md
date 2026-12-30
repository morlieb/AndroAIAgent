# AndroAIAgent v3.0.0 — On-Device AI Agent (powered by Apex Infer v16)

> ⚠️ **Wichtiger Hinweis / Disclaimer:** **AndroAIAgent** ist ein **eigenständiges, privates, experimentelles Open-Source-Projekt** und steht in **keiner Verbindung** zu Xiaomi, MediaTek, Qualcomm, Samsung, Google/Android, Hugging Face, NVIDIA, Nanbeige, Alibaba/Qwen, OpenBMB, Meta, Microsoft oder IBM. Die Nutzung erfolgt auf eigenes Risiko. Lies vor der Nutzung bitte die vollständigen [Haftungsausschlüsse & rechtlichen Hinweise (DISCLAIMER.md)](DISCLAIMER.md).
>
> 🤖 **Transparenzhinweis:** Dieses Projekt (Architektur, Quellcode, Tests und Dokumentation) wurde mit einem **KI-Coding-Agenten erstellt**. Bitte prüfe den Code eigenständig vor dem produktiven Einsatz.

**AndroAIAgent (`v3.0.0`)** ist ein gehärteter, zweisprachiger (**DE / EN**) On-Device-KI-Agent für moderne ARM64-Android-Flagships — **ohne Cloud-Zwang, ohne Abo und ohne Telemetrie**.

### Neu in `v3.0.0` (Merged APK mit Apex Infer v16)
- **Engine-Wechsel (`llama.cpp` → [`Apex Infer v16`](https://github.com/morlieb/apex-infer)):** Als gepinntes Git-Submodule (`third_party/apex-infer`) über die stabile, reine C-ABI (`d9300/c_api.h`) eingebunden — liefert **1 gemeinsame APK**, während beide Repos unabhängig weiterentwickelt werden können (und dieselbe C-ABI für eine spätere iOS-`XCFramework`-App bereitsteht).
- **Play-Store-konforme 16-KB-Architektur:** `useLegacyPackaging = false`, `LOAD`-Alignment `0x4000`, `libandroaiagent_apex.so` unkomprimiert (`Stored`), kein `MANAGE_EXTERNAL_STORAGE`, kein hartes `libvulkan.so`.
- **Runtime ARM64 ISA Dispatch:** Universelle `ARMv8.0`-Baseline (0 `smmla`/`sdot` in gemeinsamem Code) mit automatischem Laufzeit-Dispatch auf `dotprod+fp16` und `i8mm+dotprod+fp16+bf16` + optionalem Vulkan 1.3 DP4A (`SG=16/32/64`).
- **Modernes Obsidian-Aurora Material 3 Expressive UI:** Zerlegtes, modulares Compose-UI (`DesignComponents.kt`, `ChatScreen.kt`, `PlanScreen.kt`, `DocsScreen.kt`, `SystemScreen.kt`, `ModelsScreen.kt`), Live-SoC-/ISA-/GB/s-Telemetrie, `Crossfade`-Navigation, Pill-Composer, **NVIDIA Dory 2.0 4B** (`k=1..4` live umschaltbar), **MiniCPM5 15B-A2.5B** & **Qwen 4 35B-A3B** im Model Hub.
- **Package-ID:** `de.androaiagent.app` (`versionCode=10`, `versionName=3.0.0`)

---

## ⚡ Spezielle Hardware-Optimierung für das Xiaomi 14T Pro
AndroAIAgent ist gezielt auf die Hardware-Architektur und das Thermikprofil des **Xiaomi 14T Pro** abgestimmt:

| Komponente | Spezifikation (Xiaomi 14T Pro) | Konkrete Optimierung in AndroAIAgent |
| :--- | :--- | :--- |
| **SoC / CPU** | MediaTek **Dimensity 9300+** All-Big-Core (`1× Cortex-X4 @ 3.4 GHz` + `3× Cortex-X4 @ 2.85 GHz` + `4× Cortex-A720 @ 2.0 GHz`) | **`4 Decode-Threads`** (optimiert für die 4× Cortex-X4-Kerne) & **`6 Prefill-Threads`** (4× X4 + 2× A720 für schnellen Prompt-Prefill mit thermischem Headroom) |
| **Befehlssatz / Kernels** | **ARMv9.2-A** (i8mm, dotprod, fp16) | Eingebettetes `libggml-cpu-android_armv9.2_2.so` mit **Arm KleidiAI** + **OpenMP** (`libomp.so`) |
| **Arbeitsspeicher** | **12 GB LPDDR5X** | Kuratierte 1-Tipp-Modelle im Sweetspot **2,5–3,7 GB** (z. B. *Nanbeige 4.3 3B* `Q4_K_M`/`Q6_K`, *Qwen 3.5 4B* `Q4_0`) + **`Q8_0` KV-Cache** & **Flash Attention** |
| **KV-Cache & Prompt-Effizienz** | CPU-Prefill-Latenz bei langen System-Prompts | **KV-Cache-Prefix-Stabilisierung**: Rolle + eingeklapptes MCP-Verzeichnis + Memory stehen fix am Anfang, wechselnde Tool-Signaturen dahinter |
| **Thermik & Akku (HyperOS)** | Passive Smartphone-Kühlung unter Dauerlast | Eingebauter **Thermal & Battery Governor**: Warn-Cooldown `1,5 s` ab `40,0 °C`, Critical-Cooldown `5,0 s` ab `43,5 °C`, Energiespar-Drosselung unter `20 %` Akku |
| **Display** | 144 Hz CrystalRes AMOLED | Reines **`#000000` True-Black AMOLED Material 3 UI** für minimalen Stromverbrauch |
| **Hintergrund-Stabilität** | HyperOS Doze / Autostart-Management | **1-Tipp-HyperOS-Setup-Hilfe** direkt in der App (*Autostart*, *Akku-Ausnahme*, *App-Info für eingeschränkte Einstellungen*) + Foreground Service für unterbrechungsfreie Downloads |

---

## ✨ Funktionen (`v2.4.2`)
- **Hotfixes in `v2.4.2`:** Harter **`mcp_open`-Circuit-Breaker** (blockierte Kategorien verschwinden sofort aus dem `oneOf`-`enum`; nach 2 Loop-Brüchen wird `mcp_open` pausiert bis ein echtes Tool läuft), korrigierter DE/EN-Fast-Path für *„aktiviere/deaktiviere/einschalten/ausschalten“* und bereinigter System-Prompt ohne geleakte Klammer-Marker.
- **Hotfixes in `v2.4.1`:** Taschenlampen-Fast-Path inkl. optionalem **`duration_seconds` Auto-Aus**, klarere `device`- (`flashlight/torch`) & `android`-Kategoriebeschreibung, bereits geöffnete Kategorien im `mcp_open`-Schema per `enum` gesperrt, Anti-Halluzinations-Regel, gekürzter Verlaufseinschub und volle 7 Tools bei Einzel-Mount.
- **3-Stufen MCP-Routing & isolierter `seq_id=1` Subagent (`v2.4.0`):**
  - **Stufe 0 (Multi-Kategorie-Router):** Erkennt kombinierte Anfragen (z. B. *„Mails prüfen und Termin eintragen“* → `[notifications, calendar]`) mit **0 LLM-Tokens** und überspringt Begrüßungen/Smalltalk.
  - **Stufe 1 (`seq_id=1` KV-Cache-Subagent):** Mehrdeutige Aufgaben werden kontextfrei in einem eigenen `llama.cpp`-KV-Slot (`n_seq_max = 2`, `kv_unified = true`, `+512` Reserve-Tokens, **0 MB Extra-RAM**) geroutet — der Haupt-KV-Cache auf `seq_id=0` bleibt zu 100 % erhalten.
  - **Stufe 2 (Ephemeres Menü-Pruning):** Alte erfolgreiche `mcp_open`/`mcp_search`-Turns werden automatisch aus dem Arbeitskontext entfernt.
  - **Long-Horizon-Checkpointing:** Deduplizierte `facts` (bis zu 10 Einträge), gedeckelte `done`-Liste (12 Einträge), expliziter `step`-Zähler und vollständige Checkpoint-Wiederherstellung beim Fortsetzen pausierter Lade-Jobs (`resumeTask`).
- **Lade-Job-Warteschlange (`Jobs ⚡`):** Persistente SQLite-Queue + `WorkManager` mit **`setRequiresCharging(true)`** für nicht zeitkritische Langlauf-Jobs (**10–50 Agent-Turns**), Prioritäten, kooperative Pause beim Abziehen des Ladegeräts, sichere `waiting_approval`-Pause im Hintergrund & 1-Tipp-`⚡`-Button im Chat.
- **Strenges `oneOf`-JSON-Schema & `<think>`-Filter:** Erzwingt Pflichtparameter pro Tool (z. B. `mcp_open.category`), verhindert Endlos-Loops und blendet optionale `<think>…</think>`-Blöcke sauber aus.
- **All-in-One lokale Inferenz:** Eingebettetes `llama.cpp` (`arm64-v8a`), optional externe OpenAI-kompatible APIs oder Offline-Demo-Modus.
- **Hugging Face GGUF Model Hub:** Live-Suche, 1-Tipp-Presets (u. a. **Nanbeige 4.3 3B** `Q4_K_M` / `Q6_K`, Qwen 3.5, Qwen 2.5, Gemma 3, Llama 3.2, Granite, Phi-4-mini), resumable Downloads mit **globalem Fortschrittsbanner** (`%`, `MB`, `MB/s`, `ETA`) über alle Tabs.
- **Progressive-Disclosure-MCP (spart ~95 % Prompt-Tokens):**
  - **52 Tools in 13 Kategorien** eingeklappt als kompaktes Level-0-Verzeichnis (~180–260 Tokens statt > 6.500 Tokens volles JSON-Schema).
  - **Flacher Session-Mount** (`mcp_open` + `mcp_search`): kein fehleranfälliges Doppel-Escaping für 3B-Modelle.
  - **Hybrid-Fast-Path**, **Auto-Collapse (TTL = 2 Turns)**, **Pin (max. 3)** & **Aktiv-Switch (0 Tokens wenn aus)**.
  - **Externer Streamable-HTTP-MCP-Client** (JSON-RPC 2.0, SSRF-geschützt, automatischer Read/Write-Split ≤ 6 Tools/Gruppe).
- **Stufe-1 Android-Adapter (Opt-in, kein Accessibility/Shizuku):**
  - Benachrichtigungen lesen (`NotificationListenerService`, 40er Ring-Buffer, OTP/TAN-Maskierung, `UNTRUSTED_DATA`).
  - **SAF-Ordner-Bridge** (`ACTION_OPEN_DOCUMENT_TREE` für Obsidian/Downloads ohne breite Speicher-Permission, Traversal-Guard).
  - Kontakte + sichere **Entwurfs-Intents** (`ACTION_SENDTO` / `ACTION_DIAL` — niemals stilles `SEND_SMS`/`CALL_PHONE`).
  - Sanfte Gerätesteuerung (DND, Lautstärke, Taschenlampe, Mediensteuerung, gewhitelistete Android-/HyperOS-Settings).
- **Produktivität & Langlauf-Aufgaben:** Timer (exakte Alarme), Notizen, Todos + Dokumenten-/Kalender-Abgleich (*Reconciler*), Tagesplaner, Kalender (+ Android-Sync & `.ics`), Cron-Jobs (WorkManager), Habits, Gedächtnis, PDF/TXT/MD/CSV/JSON-Import, Undo & verschlüsselte Backups (PBKDF2 + AES-256-GCM).

## 🏗️ Architektur: 3-Stufen MCP-Routing & Progressive Disclosure

```mermaid
flowchart TD
    U["Nutzeranfrage"] --> R["Stufe 0: Multi-Kategorie-Router (0 LLM-Tokens)"]
    R -->|"1–2 Treffer"| M1["Top-Kategorien sofort gemountet"]
    R -->|"Mehrdeutig (kein Smalltalk)"| S1["Stufe 1: Isolierter MCP-Subagent (seq_id=1 KV)"]
    S1 -->|"0–2 IDs · seq_id=0 unberührt"| M1
    M1 --> E["Tool-Ausführung (Policy + Approval Sheet)"]
    E --> P["Stufe 2: Ephemeres mcp_open/mcp_search Pruning"]
    P --> TTL["Auto-Collapse (TTL = 2 Turns) + Checkpoint"]
```

Details & die Android-15/16-/HyperOS-Analyse findest du unter [docs/Android_Agent_Befugnisse_und_MCP_Konzept.md](docs/Android_Agent_Befugnisse_und_MCP_Konzept.md).

## 🔐 Sicherheit & Play-Protect-Hinweis
- Details zur 3-Stufen-Policy-Engine, Taint-Tracking, SHA-256-Audit-Hash-Chain, `AndroidKeyStore`-Vault und Netzwerk-Firewall stehen in [SECURITY.md](SECURITY.md).
- **Hinweis bei Sideloading:** Weil die App den optionalen `NotificationListenerService` deklariert, kann Google Play Protects *Enhanced Fraud Protection* die APK-Installation aus dem Browser blockieren. Lösungen: **ADB (`adb install -r ...`)** nutzen oder Play Protect nur für die Installation kurz pausieren und direkt danach wieder aktivieren.

## 🛠️ Selbst bauen

Voraussetzungen: **JDK 21**, **Android SDK (API 35)**, **NDK `27.3.13750724`**, **CMake `3.31.6`**, **Gradle 8.8+**.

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
- [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) — Drittanbieter-Lizenzen (`llama.cpp`, AndroidX, Compose, PdfBox-Android)

---

## English Summary
**AndroAIAgent** (`de.androaiagent.app`, `v2.4.0`) is an independent, offline-first Android AI agent **hardware-tuned for the Xiaomi 14T Pro** (MediaTek Dimensity 9300+ `1×X4 + 3×X4 + 4×A720`, 12 GB LPDDR5X, ARMv9.2 KleidiAI + OpenMP, 4 decode / 6 prefill threads, `Q8_0` KV-cache, thermal/battery governor, true-black AMOLED UI). It embeds `llama.cpp`, includes a Hugging Face GGUF hub (with Nanbeige 4.3 3B presets), a charging-only persistent Job Queue (10–50 turns), and **3-tier Progressive-Disclosure MCP** (multi-category deterministic router, isolated `seq_id=1` KV-cache MCP subagent with 0 extra RAM, ephemeral menu pruning, and rolling checkpoint compaction across 52 tools / 13 categories). Signed APK is included under [`releases/`](releases/). **This project was created with an AI coding agent.** Provided **"AS IS"** — read [DISCLAIMER.md](DISCLAIMER.md) before use.
