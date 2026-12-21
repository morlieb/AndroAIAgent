package de.androaiagent.app.core.security

import java.net.URI

enum class NetworkMode {
    LOCALHOST_ONLY,
    PRIVATE_LAN_TAILSCALE,
    HTTPS_STRICT
}

data class FirewallVerdict(
    val allowed: Boolean,
    val reason: String
)

/**
 * Pure Kotlin SSRF / Host firewall validating every outbound AndroAIAgent HTTP request.
 */
object NetworkFirewall {
    fun validate(urlString: String, mode: NetworkMode, hasApiKey: Boolean): FirewallVerdict {
        val trimmed = urlString.trim()
        if (trimmed.isEmpty()) return FirewallVerdict(false, "Empty base URL")

        val uri = try {
            URI(trimmed)
        } catch (e: Exception) {
            return FirewallVerdict(false, "Malformed URL: ${e.message}")
        }

        val scheme = uri.scheme?.lowercase() ?: return FirewallVerdict(false, "Missing URL scheme")
        if (scheme != "http" && scheme != "https") {
            return FirewallVerdict(false, "Forbidden scheme '$scheme' (only http/https)")
        }
        if (!uri.userInfo.isNullOrEmpty()) {
            return FirewallVerdict(false, "Embedded URL credentials (user:pass@) are forbidden")
        }
        val host = uri.host?.lowercase()?.trim('[', ']')
            ?: return FirewallVerdict(false, "Missing host in URL")

        val isLoopback = host == "localhost" || host == "127.0.0.1" || host == "::1" || host.startsWith("127.")

        return when (mode) {
            NetworkMode.LOCALHOST_ONLY -> {
                if (isLoopback) FirewallVerdict(true, "loopback allowed")
                else FirewallVerdict(false, "LOCALHOST_ONLY blocks host '$host'")
            }
            NetworkMode.PRIVATE_LAN_TAILSCALE -> {
                if (isLoopback || scheme == "https" || isPrivateIpv4OrTailscale(host)) {
                    FirewallVerdict(true, "private/loopback/https allowed")
                } else {
                    FirewallVerdict(false, "PRIVATE_LAN_TAILSCALE blocks public HTTP host '$host'")
                }
            }
            NetworkMode.HTTPS_STRICT -> {
                if (isLoopback) {
                    FirewallVerdict(true, "loopback allowed")
                } else if (scheme == "https" && hasApiKey) {
                    FirewallVerdict(true, "https with API key allowed")
                } else if (scheme != "https") {
                    FirewallVerdict(false, "HTTPS_STRICT requires https:// for non-local host '$host'")
                } else {
                    FirewallVerdict(false, "HTTPS_STRICT requires a Bearer API key for non-local host '$host'")
                }
            }
        }
    }

    internal fun isPrivateIpv4OrTailscale(host: String): Boolean {
        val parts = host.split(".")
        if (parts.size != 4) return host.endsWith(".local") || host.endsWith(".ts.net")
        val octets = parts.map { it.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false
        val a = octets[0]
        val b = octets[1]
        return when {
            a == 10 -> true // RFC 1918 10.0.0.0/8
            a == 172 && b in 16..31 -> true // RFC 1918 172.16.0.0/12
            a == 192 && b == 168 -> true // RFC 1918 192.168.0.0/16
            a == 100 && b in 64..127 -> true // Tailscale / CGNAT 100.64.0.0/10
            a == 169 && b == 254 -> true // Link-local
            else -> false
        }
    }
}
