package de.androaiagent.app.tools

import android.content.Context
import android.net.Uri
import de.androaiagent.app.core.agent.ToolParam
import de.androaiagent.app.core.agent.ToolRegistry
import de.androaiagent.app.core.agent.ToolResult
import de.androaiagent.app.core.agent.ToolSpec
import de.androaiagent.app.core.config.AgentSettings
import de.androaiagent.app.core.nextcloud.NextcloudClient
import de.androaiagent.app.core.nextcloud.NextcloudPaths
import de.androaiagent.app.core.security.ActionTier
import de.androaiagent.app.core.security.PermissionLevel
import de.androaiagent.app.data.MediaCatalogItem
import de.androaiagent.app.data.MediaCatalogRepository
import java.io.File

/**
 * Nextcloud WebDAV upload of analysed gallery images (category `nextcloud`).
 * Every upload is:
 *  1. sorted into `<base>/<yyyy>/<MM>/<category>` by analysis data,
 *  2. named recognizably (`<date>_<original>_<md5:8>.<ext>`),
 *  3. shipped with a precise `.json` analysis sidecar,
 *  4. verified after upload by re-downloading it and comparing size + MD5.
 * Local originals are never deleted. Uploads are CONFIRM_REQUIRED / SENSITIVE_EXTERNAL
 * and pass NetworkFirewall; the app password lives encrypted in CryptoVault.
 */
object NextcloudTools {
    fun registerAll(
        context: Context,
        registry: ToolRegistry,
        catalog: MediaCatalogRepository,
        settingsProvider: () -> AgentSettings,
        appPasswordProvider: () -> String
    ) {
        fun client(): Pair<NextcloudClient?, ToolResult?> {
            val cfg = settingsProvider()
            if (cfg.nextcloudUrl.isBlank() || cfg.nextcloudUser.isBlank()) {
                return null to ToolResult(false, "Nextcloud ist nicht konfiguriert. Bitte Server-URL & Nutzer unter System → Cloud/API eintragen.")
            }
            val password = appPasswordProvider()
            if (password.isBlank()) {
                return null to ToolResult(false, "Kein Nextcloud-App-Passwort hinterlegt (System → Cloud/API).")
            }
            if (cfg.offlineOnly) {
                return null to ToolResult(false, "Offline-Modus aktiv: Nextcloud-Upload erfordert deaktiviertes 'offlineOnly'.")
            }
            val config = NextcloudClient.fromSettings(cfg.nextcloudUrl, cfg.nextcloudUser, password, cfg.nextcloudBasePath)
            return NextcloudClient(config, { cfg.networkMode to cfg.hasApiKey }) to null
        }

        fun resolveItems(idsCsv: String): Pair<List<MediaCatalogItem>, ToolResult?> {
            val ids = idsCsv.split(',', ';', ' ').mapNotNull { it.trim().toLongOrNull() }
            if (ids.isEmpty()) return emptyList<MediaCatalogItem>() to ToolResult(false, "Keine media_ids angegeben (z. B. media_ids='12,34,56').")
            val items = catalog.getByIds(ids).filter { it.mediaType == "image" }
            if (items.isEmpty()) {
                return emptyList<MediaCatalogItem>() to ToolResult(false, "Keine Bilder mit diesen IDs gefunden (nur mediaType='image' wird hochgeladen).")
            }
            return items to null
        }

        fun stageLocal(item: MediaCatalogItem): Triple<File?, String, ToolResult?> {
            return try {
                val uri = Uri.parse(item.contentUri)
                val tmp = File(context.cacheDir, "nc-upload-${item.mediaId}.tmp")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    tmp.outputStream().use { output -> input.copyTo(output, bufferSize = 16 * 1024) }
                } ?: return Triple(null, "", ToolResult(false, "Bild ${item.displayName} konnte nicht geöffnet werden (Berechtigung?)."))
                val md5 = tmp.inputStream().use { NextcloudPaths.md5Hex(it) }
                Triple(tmp, md5, null)
            } catch (e: Exception) {
                Triple(null, "", ToolResult(false, "Bild ${item.displayName} nicht lesbar: ${e.message}"))
            }
        }

        registry.register(ToolSpec(
            name = "nextcloud_status", category = "nextcloud",
            permission = PermissionLevel.READ_ONLY, actionTier = ActionTier.READ_ONLY,
            requiresNetwork = true,
            descriptionDe = "Prüft die Nextcloud-Verbindung (WebDAV, App-Passwort).",
            descriptionEn = "Checks the Nextcloud connection (WebDAV, app password).",
            params = emptyList(),
            keywordsDe = listOf("nextcloud", "verbindung", "status", "cloud"),
            keywordsEn = listOf("nextcloud", "connection", "status", "cloud"),
            handler = { _, _ ->
                val (c, err) = client()
                if (c == null) return@ToolSpec err ?: ToolResult(false, "Kein Client.")
                val r = c.checkStatus()
                ToolResult(r.ok, r.message)
            }
        ))

        registry.register(ToolSpec(
            name = "nextcloud_list", category = "nextcloud",
            permission = PermissionLevel.READ_ONLY, actionTier = ActionTier.READ_ONLY,
            requiresNetwork = true,
            descriptionDe = "Listet Dateien/Ordner in einem Nextcloud-Ordner (Standard: Basis-Ordner).",
            descriptionEn = "Lists files/folders in a Nextcloud folder (default: base folder).",
            params = listOf(ToolParam("remote_path", "string", defaultValue = "", maxLength = 200)),
            keywordsDe = listOf("nextcloud", "liste", "ordner", "dateien"),
            keywordsEn = listOf("nextcloud", "list", "folder", "files"),
            handler = { args, _ ->
                val (c, err) = client()
                if (c == null) return@ToolSpec err ?: ToolResult(false, "Kein Client.")
                val path = (args["remote_path"] as? String).orEmpty().ifBlank { settingsProvider().nextcloudBasePath }
                val (entries, result) = c.listRemote(path)
                if (!result.ok) return@ToolSpec ToolResult(false, result.message)
                ToolResult(true, entries.joinToString("\n") {
                    val rel = NextcloudPaths.hrefToRemotePath(it.href, settingsProvider().nextcloudUrl, settingsProvider().nextcloudUser)
                    "${if (it.isCollection) "[Ordner]" else "[Datei]"} /$rel${it.contentLength?.let { l -> " ($l Bytes)" } ?: ""}"
                })
            }
        ))

        registry.register(ToolSpec(
            name = "nextcloud_plan_upload", category = "nextcloud",
            permission = PermissionLevel.READ_ONLY, actionTier = ActionTier.READ_ONLY,
            requiresNetwork = false,
            descriptionDe = "Vorschau: zeigt, wohin Bilder nach Analyse sortiert & benannt hochgeladen würden (ohne Upload).",
            descriptionEn = "Preview: shows where images would be sorted & named (no upload).",
            params = listOf(
                ToolParam("media_ids", "string", required = true, maxLength = 2000),
                ToolParam("sort_by", "string", defaultValue = "category", enumValues = listOf("category", "album", "date")),
                ToolParam("remote_base", "string", defaultValue = "", maxLength = 120)
            ),
            keywordsDe = listOf("nextcloud", "vorschau", "sortieren", "planen"),
            keywordsEn = listOf("nextcloud", "preview", "sort", "plan"),
            handler = { args, _ ->
                val (items, err) = resolveItems((args["media_ids"] as? String).orEmpty())
                if (err != null) return@ToolSpec err
                val sortBy = (args["sort_by"] as? String).orEmpty().ifBlank { "category" }
                val base = (args["remote_base"] as? String).orEmpty().ifBlank { settingsProvider().nextcloudBasePath }
                val lines = items.mapNotNull { item ->
                    val (tmp, md5, stageErr) = stageLocal(item)
                    if (stageErr != null) return@mapNotNull "❌ ${item.displayName}: ${stageErr.summary}"
                    val folder = NextcloudPaths.remoteFolder(base, item, sortBy)
                    val name = NextcloudPaths.recognizableFilename(item, md5)
                    tmp?.delete()
                    "📁 /$folder/$name  (md5:$md5, ${item.sizeBytes} Bytes, Kategorie:'${item.category}', GPS:${item.gpsLat},${item.gpsLon}, Gesichter:${item.faceCount}, Schärfe:${item.sharpness})"
                }
                ToolResult(true, "Upload-Plan (${items.size} Bilder):\n" + lines.joinToString("\n"))
            }
        ))

        registry.register(ToolSpec(
            name = "nextcloud_upload_images", category = "nextcloud",
            permission = PermissionLevel.CONFIRM_REQUIRED, actionTier = ActionTier.SENSITIVE_EXTERNAL,
            sensitive = true, requiresNetwork = true,
            descriptionDe = "Lädt analysierte Bilder sortiert nach Nextcloud hoch (mit Analyse-Sidecar) und verifiziert jeden Upload per Download-MD5.",
            descriptionEn = "Uploads analysed images sorted to Nextcloud (with analysis sidecar) and verifies each upload by download MD5.",
            params = listOf(
                ToolParam("media_ids", "string", required = true, maxLength = 2000),
                ToolParam("sort_by", "string", defaultValue = "category", enumValues = listOf("category", "album", "date")),
                ToolParam("remote_base", "string", defaultValue = "", maxLength = 120)
            ),
            keywordsDe = listOf("nextcloud", "hochladen", "upload", "bilder"),
            keywordsEn = listOf("nextcloud", "upload", "images", "backup"),
            handler = { args, _ ->
                val (c, err) = client()
                if (c == null) return@ToolSpec err ?: ToolResult(false, "Kein Client.")
                val (items, resolveErr) = resolveItems((args["media_ids"] as? String).orEmpty())
                if (resolveErr != null) return@ToolSpec resolveErr
                val sortBy = (args["sort_by"] as? String).orEmpty().ifBlank { "category" }
                val base = (args["remote_base"] as? String).orEmpty().ifBlank { settingsProvider().nextcloudBasePath }
                val report = StringBuilder()
                var okCount = 0
                for (item in items) {
                    val (tmp, md5, stageErr) = stageLocal(item)
                    if (stageErr != null || tmp == null) {
                        report.appendLine("❌ ${item.displayName}: ${stageErr?.summary ?: "Staging fehlgeschlagen"}")
                        continue
                    }
                    try {
                        val folder = NextcloudPaths.remoteFolder(base, item, sortBy)
                        val remotePath = "$folder/${NextcloudPaths.recognizableFilename(item, md5)}"
                        val folders = c.ensureFolders(folder)
                        if (!folders.ok) {
                            report.appendLine("❌ ${item.displayName}: ${folders.message}")
                            continue
                        }
                        val upload = c.uploadFile(remotePath, tmp, item.mimeType)
                        if (!upload.ok) {
                            report.appendLine("❌ ${item.displayName}: ${upload.message}")
                            continue
                        }
                        val sidecar = NextcloudPaths.sidecarJson(item, remotePath, md5, tmp.length())
                        val sidecarUpload = c.uploadText("$remotePath.json", sidecar)
                        // Verify: re-download and compare size + MD5.
                        val (remoteSize, remoteMd5) = runCatching { c.downloadAndHash(remotePath) }
                            .getOrElse { null to "" }
                        val verified = remoteMd5.equals(md5, ignoreCase = true) && remoteSize == tmp.length()
                        if (verified) okCount++
                        report.appendLine(
                            "${if (verified) "✅ VERIFIZIERT" else "⚠️ NICHT VERIFIZIERT"} ${item.displayName} → /$remotePath " +
                                "(md5:$md5, ${tmp.length()} Bytes, Sidecar:${if (sidecarUpload.ok) "OK" else "FEHLER: ${sidecarUpload.message}"}, Download-MD5:$remoteMd5)"
                        )
                    } finally {
                        tmp.delete()
                    }
                }
                ToolResult(okCount > 0, "Nextcloud-Upload: $okCount/${items.size} verifiziert hochgeladen.\n$report")
            }
        ))

        registry.register(ToolSpec(
            name = "nextcloud_verify", category = "nextcloud",
            permission = PermissionLevel.READ_ONLY, actionTier = ActionTier.READ_ONLY,
            requiresNetwork = true,
            descriptionDe = "Verifiziert einen hochgeladenen Remote-Pfad: lädt ihn erneut herunter und vergleicht Größe & MD5 mit dem erwarteten Hash.",
            descriptionEn = "Verifies an uploaded remote path: re-downloads it and compares size & MD5 with the expected hash.",
            params = listOf(
                ToolParam("remote_path", "string", required = true, maxLength = 300),
                ToolParam("expected_md5", "string", defaultValue = "", maxLength = 32)
            ),
            keywordsDe = listOf("nextcloud", "verifizieren", "prüfen", "md5"),
            keywordsEn = listOf("nextcloud", "verify", "check", "md5"),
            handler = { args, _ ->
                val (c, err) = client()
                if (c == null) return@ToolSpec err ?: ToolResult(false, "Kein Client.")
                val remotePath = (args["remote_path"] as? String).orEmpty()
                if (remotePath.isBlank()) return@ToolSpec ToolResult(false, "remote_path fehlt.")
                val (entry, propResult) = c.propfindOne(remotePath)
                if (!propResult.ok || entry == null) return@ToolSpec ToolResult(false, "Nicht gefunden: ${propResult.message}")
                val expected = (args["expected_md5"] as? String).orEmpty()
                val (size, md5) = runCatching { c.downloadAndHash(remotePath) }
                    .getOrElse { return@ToolSpec ToolResult(false, "Download zur Verifikation fehlgeschlagen: ${it.message}") }
                val sizeOk = entry.contentLength == null || entry.contentLength == size
                val hashOk = expected.isBlank() || md5.equals(expected, ignoreCase = true)
                ToolResult(
                    sizeOk && hashOk,
                    "Verifikation /$remotePath: Größe $size Bytes (DAV: ${entry.contentLength}), MD5 $md5, erwartet: ${expected.ifBlank { "(kein Hash angegeben — nur Größenprüfung)" }}, ${if (sizeOk && hashOk) "VERIFIZIERT ✅" else "ABWEICHUNG ⚠️"}"
                )
            }
        ))
    }
}
