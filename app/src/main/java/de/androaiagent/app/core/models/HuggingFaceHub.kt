package de.androaiagent.app.core.models

import de.androaiagent.app.core.device.DeviceProfiles
import de.androaiagent.app.core.device.ModelRecommendation
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder

enum class RamFitLevel {
    OPTIMAL,   // <= 3.5 GB — plenty of headroom on 12 GB Xiaomi 14T Pro
    GOOD,      // <= 5.2 GB — comfortable on 12 GB RAM
    TIGHT,     // <= 6.5 GB — close background apps
    TOO_LARGE  // > 6.5 GB — risk of Android LMK kill
}

data class HfRepoSummary(
    val repoId: String,
    val downloads: Long,
    val likes: Long,
    val gated: Boolean,
    val tags: List<String>
)

data class HfGgufFile(
    val repoId: String,
    val filename: String,
    val sizeBytes: Long,
    val quant: String,
    val ramFit: RamFitLevel,
    val downloadUrl: String
) {
    val sizeGb: Double get() = sizeBytes / 1_073_741_824.0
}

/**
 * Strict HTTPS-only allowlist for Hugging Face API & CDN download hosts.
 * Keeps model downloads strictly separated from the agent's offline-first execution sandbox.
 */
object HuggingFaceUrlValidator {
    private val allowedExactHosts = setOf(
        "huggingface.co",
        "www.huggingface.co",
        "hf.co"
    )
    private val allowedHostSuffixes = listOf(
        ".huggingface.co",
        ".hf.co",
        ".xethub.hf.co"
    )

    fun isAllowed(urlStr: String): Boolean {
        val uri = runCatching { URI(urlStr.trim()) }.getOrNull() ?: return false
        if (uri.scheme?.lowercase() != "https") return false
        if (!uri.userInfo.isNullOrEmpty()) return false
        val host = uri.host?.lowercase() ?: return false
        return host in allowedExactHosts || allowedHostSuffixes.any { host.endsWith(it) }
    }
}

object HuggingFaceHub {
    private val quantRegex = Regex("(IQ[1-4]_[A-Z0-9]+|Q[1-8]_[0-9A-Z_]+|BF16|F16|MXFP4)", RegexOption.IGNORE_CASE)

    fun curatedXiaomi14TProModels(): List<ModelRecommendation> = DeviceProfiles.XIAOMI_14T_PRO_MODELS

    fun resolveDownloadUrl(repoId: String, filename: String): String {
        val safeRepo = repoId.trim().trim('/')
        val safeFile = filename.trim().trimStart('/')
        return "https://huggingface.co/$safeRepo/resolve/main/$safeFile?download=true"
    }

    fun extractQuantTag(filename: String): String {
        return quantRegex.find(filename)?.value?.uppercase() ?: "GGUF"
    }

    fun classifyRamFit(sizeBytes: Long, deviceRamGb: Int = 12): RamFitLevel {
        if (sizeBytes <= 0L) return RamFitLevel.GOOD
        val gb = sizeBytes / 1_073_741_824.0
        val scale = deviceRamGb / 12.0
        return when {
            gb <= 3.5 * scale -> RamFitLevel.OPTIMAL
            gb <= 5.2 * scale -> RamFitLevel.GOOD
            gb <= 6.5 * scale -> RamFitLevel.TIGHT
            else -> RamFitLevel.TOO_LARGE
        }
    }

    fun parseSearchResponse(rawJson: String): List<HfRepoSummary> {
        val arr = JSONArray(rawJson)
        val out = mutableListOf<HfRepoSummary>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id").ifBlank { obj.optString("modelId") }.trim()
            if (id.isEmpty()) continue
            val gatedRaw = obj.opt("gated")
            val gated = gatedRaw == true || (gatedRaw is String && gatedRaw.isNotBlank() && gatedRaw != "false")
            val tagsArr = obj.optJSONArray("tags")
            val tags = mutableListOf<String>()
            if (tagsArr != null) {
                for (j in 0 until tagsArr.length()) tags.add(tagsArr.optString(j))
            }
            out.add(
                HfRepoSummary(
                    repoId = id,
                    downloads = obj.optLong("downloads", 0L),
                    likes = obj.optLong("likes", 0L),
                    gated = gated,
                    tags = tags
                )
            )
        }
        return out
    }

    fun parseRepoFilesResponse(repoId: String, rawJson: String, deviceRamGb: Int = 12): List<HfGgufFile> {
        val root = JSONObject(rawJson)
        val siblings = root.optJSONArray("siblings") ?: return emptyList()
        val out = mutableListOf<HfGgufFile>()
        for (i in 0 until siblings.length()) {
            val s = siblings.optJSONObject(i) ?: continue
            val rfilename = s.optString("rfilename").trim()
            if (!rfilename.endsWith(".gguf", ignoreCase = true)) continue
            // Exclude vision projector files and multi-part shards beyond part 1
            if (rfilename.contains("mmproj", ignoreCase = true)) continue
            if (Regex("-0000[2-9]-of-").containsMatchIn(rfilename)) continue

            val lfsSize = s.optJSONObject("lfs")?.optLong("size", 0L) ?: 0L
            val directSize = s.optLong("size", 0L)
            val sizeBytes = if (lfsSize > 0L) lfsSize else directSize
            val quant = extractQuantTag(rfilename)
            out.add(
                HfGgufFile(
                    repoId = repoId,
                    filename = rfilename,
                    sizeBytes = sizeBytes,
                    quant = quant,
                    ramFit = classifyRamFit(sizeBytes, deviceRamGb),
                    downloadUrl = resolveDownloadUrl(repoId, rfilename)
                )
            )
        }
        // Sort Q4_0 / Q4_K_M optimal models first for Xiaomi 14T Pro
        return out.sortedWith(
            compareBy(
                { it.ramFit.ordinal },
                { if (it.quant == "Q4_0" || it.quant == "Q4_K_M") 0 else 1 },
                { it.sizeBytes }
            )
        )
    }

    fun searchGgufRepos(query: String, hfToken: String = "", limit: Int = 15): List<HfRepoSummary> {
        val enc = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "https://huggingface.co/api/models?search=$enc&filter=gguf&sort=downloads&direction=-1&limit=$limit"
        val body = httpGetHttps(url, hfToken)
        return parseSearchResponse(body)
    }

    fun listRepoGgufFiles(repoId: String, hfToken: String = "", deviceRamGb: Int = 12): List<HfGgufFile> {
        val safeRepo = repoId.trim().trim('/')
        val url = "https://huggingface.co/api/models/$safeRepo?blobs=true"
        val body = httpGetHttps(url, hfToken)
        return parseRepoFilesResponse(safeRepo, body, deviceRamGb)
    }

    private fun httpGetHttps(urlStr: String, hfToken: String): String {
        require(HuggingFaceUrlValidator.isAllowed(urlStr)) { "Blocked non-HuggingFace URL: $urlStr" }
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = false
            connectTimeout = 10_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "AndroAIAgent/2.0 (Android; Xiaomi14TPro)")
            if (hfToken.isNotBlank()) setRequestProperty("Authorization", "Bearer ${hfToken.trim()}")
        }
        try {
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(2_000_000) } ?: ""
            if (status >= 400) {
                val hint = if (status == 401 || status == 403) " (Gated repo? Add HF Token in Model Hub)" else ""
                throw IllegalStateException("Hugging Face HTTP $status$hint")
            }
            return body
        } finally {
            conn.disconnect()
        }
    }
}
