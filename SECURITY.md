# Security Policy & Architecture / Sicherheitshinweise

## Defence-in-Depth Architektur
- **Deterministische 3-Stufen-Policy-Engine** (`PolicyEngine.kt`): Validiert alle Tool-Parameter (Typ, Länge, Integer-Grenzen, Enums), strippt halluzinierte Felder und erzwingt Bestätigung (`CONFIRM_REQUIRED`) für schreibende/externe Aktionen.
- **Taint-Tracking & Progressive-MCP Taint-Guard** (`AgentEngine.kt`, `McpCatalog.kt`): Externe/unvertraute Inhalte (Benachrichtigungen, geteilte Texte, SAF-Dokumente, MCP-Antworten) werden als `UNTRUSTED_DATA` markiert. Nach Kontakt mit `UNTRUSTED_DATA` sperrt der Host deterministisch das automatische Aufklappen von `HIGH_RISK`-Kategorien (`android`, `comms`, `device`, `mcp:*_w`).
- **SHA-256 Hash-Chain Audit-Log** (`AuditHashChain.kt`): manipulationsresistentes lokales Ausführungsprotokoll (im Header als `SECURE` / `TAMPER!` sichtbar).
- **Hardware-gestützter Secret-Vault** (`CryptoVault.kt`): Optionale API-Keys, Hugging-Face-Tokens und MCP-Bearer-Tokens werden über `AndroidKeyStore` (AES-256-GCM) verschlüsselt gespeichert. Backups nutzen PBKDF2WithHmacSHA256 + AES-256-GCM.
- **Netzwerk-Firewall & SSRF-Schutz** (`NetworkFirewall.kt`, `McpClient.kt`, `ModelDownloadManager.kt`): Striktes HTTPS/LAN-Allowlist-Modell, keine eingebetteten URL-Credentials, **deaktivierte Auto-Redirects** bei MCP-Calls, Dateigrößen-Limits.
- **Privacy-by-Design Android-Adapter:** Kein `SEND_SMS`, kein `CALL_PHONE`, kein `AccessibilityService`, kein Shizuku/Root. Benachrichtigungen haben eine optionale OTP/TAN-Maskierung; die SAF-Ordner-Bridge erzwingt Traversal-Guards (`..`, `/`, `\`) und Dateiendungs-Allowlists.
- **Kein Signing-Secret im Repository:** Release-Signing-Keys (`keystore/*.jks`) und Passwörter sind per `.gitignore` ausgeschlossen und werden ausschließlich über Umgebungsvariablen übergeben.

## Schwachstellen melden (Reporting a Vulnerability)
Bitte **keine** Sicherheitslücken öffentlich in Issues posten. Nutze stattdessen die private **GitHub Security Advisories**-Funktion dieses Repositories (sobald öffentlich) oder kontaktiere den Repository-Eigentümer direkt.

## Haftung
Siehe [DISCLAIMER.md](DISCLAIMER.md). Die Sicherheitsmechanismen reduzieren Risiken, garantieren jedoch keine absolute Fehler- oder Angriffsfreiheit.
