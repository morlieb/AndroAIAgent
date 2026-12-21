# Disclaimer & Haftungsausschlüsse / Legal Notices

*(English version below / Deutsche Fassung zuerst)*

---

## Deutsch

### 0. Hinweis zur Entstehung (KI-Agent)
Dieses Projekt — einschließlich Architektur, Quellcode, nativer JNI-Anbindung, Tests und Dokumentation — wurde mithilfe eines **KI-Coding-Agenten erstellt**. Trotz automatisierter Tests und Sicherheitsprüfungen kann KI-generierter Code subtile Fehler oder Sicherheitslücken enthalten und sollte vor dem Einsatz eigenständig geprüft werden.

### 1. Keine Gewährleistung & Haftungsausschluss
Diese Software (**AndroAIAgent**) ist ein **experimentelles, privates Open-Source-/Community-Projekt** und wird **„wie besehen“ („as is“)** ohne jegliche ausdrückliche oder stillschweigende Gewährleistung bereitgestellt — insbesondere ohne Gewähr für Fehlerfreiheit, Verfügbarkeit, Vollständigkeit, Genauigkeit, Sicherheit oder Eignung für einen bestimmten Zweck.

Soweit gesetzlich zulässig, übernehmen die Autoren und Mitwirkenden **keine Haftung** für direkte, indirekte, zufällige oder Folgeschäden, einschließlich (aber nicht beschränkt auf):
- Datenverlust, beschädigte Dateien, fehlerhafte Notizen/Kalendereinträge oder verlorene Erinnerungen,
- **verpasste Timer, Wecker oder Cron-Jobs** (z. B. durch Energiesparmechanismen wie Xiaomi HyperOS Doze/Autostart-Sperren),
- unbeabsichtigte Aktionen nach Nutzerbestätigung,
- **erhöhten Akkuverbrauch, Wärmeentwicklung oder vorzeitige Hardware-Abnutzung** durch lokale KI-Inferenz auf CPU/NPU,
- Schäden durch Drittanbieter-Modelle, externe APIs oder angebundene MCP-Server.

Die Nutzung erfolgt vollständig **auf eigenes Risiko**. Für geschäftskritische, sicherheitskritische, medizinische, rechtliche oder finanzielle Zwecke darf die Software **nicht** ohne unabhängige menschliche Prüfung eingesetzt werden.

*Hinweis nach deutschem Recht:* Gesetzlich nicht ausschließbare Haftung — insbesondere für **Vorsatz, grobe Fahrlässigkeit sowie Verletzung von Leben, Körper oder Gesundheit** — bleibt von vorstehenden Beschränkungen unberührt.

### 2. KI- & SLM-Haftungsausschluss (Halluzinationen & Fehleinschätzungen)
Lokal ausgeführte kleine Sprachmodelle (SLMs, z. B. 3B–4B Parameter wie Nanbeige 4.3 3B, Qwen, Gemma, Llama, Phi) können:
- **Fakten erfinden (Halluzinationen)**,
- Zeitangaben, Zahlen oder Aufgaben falsch interpretieren,
- unpassende Tool-Aufrufe oder Parameter vorschlagen.

Das integrierte *Approval Sheet* dient als zusätzliche Kontrollschicht — **die Verantwortung für jede bestätigte Aktion (inkl. SMS-/E-Mail-/Anruf-Entwürfe, Kalenderänderungen, Dateischreibzugriffe und externe MCP-Aufrufe) liegt ausschließlich beim Nutzer.**

### 3. Sicherheit, Prompt-Injection & `UNTRUSTED_DATA`
Die App enthält mehrere Schutzmechanismen (Deterministische Policy-Engine, Taint-Tracking, MCP-Taint-Guard, SHA-256-Audit-Chain, `AndroidKeyStore`-Verschlüsselung, SSRF-geschützte Netzwerk-Firewall, OTP/TAN-Maskierung). **Dennoch kann keine Software absolute Sicherheit garantieren.**

Insbesondere **Benachrichtigungen, geteilte Texte, lokale/SAF-Dokumente und Antworten externer MCP-Server** können gezielte *Prompt-Injection*-Angriffe enthalten. Sie werden intern als `UNTRUSTED_DATA` behandelt. Aktiviere optionale Berechtigungen (wie `NotificationListenerService`, `READ_CONTACTS`, SAF-Ordner-Schreibzugriff oder externe MCP-Server) nur, wenn du den Risiken vertraust und die verbundenen Quellen kennst.

### 4. Unabhängigkeit & Marken-Disclaimer (Trademark Notice)
**AndroAIAgent ist ein eigenständiges, inoffizielles Projekt** und steht in **keiner Verbindung** zu *ggml-org / llama.cpp*, *Xiaomi / HyperOS*, *MediaTek*, *Hugging Face*, *Nanbeige*, *Alibaba / Qwen*, *Google / Android*, *Meta / Llama*, *Microsoft / Phi*, *IBM / Granite* oder anderen genannten Unternehmen/Projekten. Es wird von diesen weder unterstützt noch gesponsert oder zertifiziert. Alle genannten Marken, Produktnamen und Logos gehören ihren jeweiligen Eigentümern.

### 5. Datenschutz, Drittanbieter & Modell-Lizenzen
- **Offline-First:** Chats, Notizen, Todos, Termine, Habits, Gedächtnis und Audit-Logs werden ausschließlich lokal auf dem Gerät gespeichert (kein Cloud-Sync, keine Telemetrie, kein Tracking).
- **Optionale Netzwerkzugriffe:** Nur wenn du aktiv Modelle von **Hugging Face** lädst, einen **externen OpenAI-kompatiblen Server** oder einen **externen MCP-Server** konfigurierst, findet Netzwerkverkehr zu diesen von dir gewählten Zielen statt. Es gelten dann ausschließlich die Datenschutz- und Nutzungsbedingungen des jeweiligen Anbieters.
- **Modellgewichte (GGUF):** In diesem Repository sind **keine** KI-Modellgewichte enthalten. Jeder Nutzer ist selbst dafür verantwortlich, vor dem Download/Einsatz die jeweilige Lizenz und Nutzungseinschränkungen der heruntergeladenen Modelle (z. B. Llama Community License, Gemma Terms, Apache 2.0, MIT) zu prüfen und einzuhalten.

### 6. Berechtigungen & bewusster Verzicht auf Hochrisiko-APIs
Die App verzichtet bewusst auf `SEND_SMS`, `CALL_PHONE`, `BIND_ACCESSIBILITY_SERVICE`, Root und Shizuku. Kommunikation erfolgt ausschließlich über vorbefüllte System-**Entwürfe** (`ACTION_SENDTO` / `ACTION_DIAL`), die du manuell absendest. Die App nimmt keinen Anspruch auf Rechtssicherheit als kommerzielles Produkt; bei Weitergabe oder gewerblicher Nutzung prüfe bitte eigenständig anwendbare Gesetze (z. B. DSGVO, EU AI Act inkl. Transparenzpflichten nach Art. 50, Urheberrecht und Exportkontrollen).

---

## English

### 0. AI-Generated Project Notice
This project — including architecture, source code, native JNI glue, unit tests, and documentation — was **created with an AI coding agent**. Despite automated tests and security reviews, AI-generated code may contain subtle bugs or vulnerabilities and should be independently reviewed before use.

### 1. No Warranty & Limitation of Liability
**AndroAIAgent** is an **experimental independent project** provided **"AS IS"**, without warranty of any kind, express or implied, including merchantability, fitness for a particular purpose, accuracy, reliability, or non-infringement.

To the maximum extent permitted by applicable law, the authors and contributors shall **not be liable** for any direct, indirect, incidental, special, exemplary, or consequential damages, including data loss, corrupted files, wrong calendar entries, **missed timers/alarms/cron jobs** (e.g., due to OEM battery killers such as Xiaomi HyperOS), battery drain, device heating/wear from on-device CPU inference, or issues caused by third-party models, APIs, or external MCP servers.

Use entirely **at your own risk**. Do not rely on this app for safety-critical, medical, legal, financial, or emergency tasks.

### 2. AI / SLM Accuracy & Human Responsibility
Small on-device language models (3B–4B) can **hallucinate facts**, misunderstand dates/numbers, or propose incorrect tool arguments. Always review proposed actions in the confirmation sheet. **You remain solely responsible for every approved action**, including drafted SMS/emails/calls, calendar edits, file writes, and external MCP calls.

### 3. Security & Prompt-Injection Notice
Despite deterministic defense-in-depth layers (policy engine, taint tracking, Progressive MCP taint guard, SHA-256 audit chain, `AndroidKeyStore` encryption, firewall without redirect bypass, OTP masking), **no software is 100% immune to compromise or prompt injection**. Notifications, shared text, SAF documents, and external MCP responses are strictly treated as `UNTRUSTED_DATA`. Grant optional permissions (`NotificationListenerService`, `READ_CONTACTS`, SAF write access, external MCP endpoints) only at your own discretion.

### 4. Non-Affiliation & Trademark Disclaimer
**AndroAIAgent is NOT affiliated with, endorsed by, or sponsored by** ggml-org / llama.cpp, Xiaomi / HyperOS, MediaTek, Hugging Face, Nanbeige, Alibaba / Qwen, Google / Android, Meta / Llama, Microsoft / Phi, IBM / Granite, or any other mentioned brand or project. All trademarks belong to their respective owners.

### 5. Privacy, Network & Model Licenses
All agent data stays local on-device with zero telemetry or cloud backend. Network access occurs solely when you actively download models from Hugging Face or connect external OpenAI-compatible/MCP servers. **No GGUF model weights are included in this repository**; users must comply with the licenses and terms of any model they choose to download.

### 6. Permissions & Regulatory Note
This app intentionally avoids `SEND_SMS`, `CALL_PHONE`, `BIND_ACCESSIBILITY_SERVICE`, root, and Shizuku. Communication tools only open prefilled system drafts (`ACTION_SENDTO` / `ACTION_DIAL`). If you redistribute or deploy this software in a commercial/public context, ensure your own compliance with applicable regulations (e.g., GDPR, EU AI Act Art. 50 transparency duties, export controls, and third-party licenses).
