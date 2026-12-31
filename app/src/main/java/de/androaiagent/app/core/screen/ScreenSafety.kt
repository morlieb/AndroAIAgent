package de.androaiagent.app.core.screen

/**
 * Pure safety helpers for screen control (Accessibility + MediaProjection).
 * Sensitive packages (banking, password managers, authenticators, wallets)
 * are never read or operated by the agent — this is the hard guard rail
 * for the opt-in screen-control feature.
 */
object ScreenSafety {

    private val SENSITIVE_HINTS = listOf(
        "bank", "banking", "paypal", "authenticator", "password", "keepass", "bitwarden",
        "wallet", "secure", "finanz", "sparkasse", "volksbank", "ing.", "n26", "revolut",
        "privacy", "1password", "lastpass", "dashlane", "2fa", "totp", "google.authenticator"
    )

    fun isSensitivePackage(packageName: String): Boolean {
        val p = packageName.lowercase()
        return SENSITIVE_HINTS.any { p.contains(it) }
    }

    fun formatNode(node: ScreenNode): String {
        val label = node.text.ifBlank { node.contentDescription.ifBlank { node.className.substringAfterLast('.') } }
        val flags = buildList {
            if (node.clickable) add("tap")
            if (node.editable) add("edit")
            if (node.scrollable) add("scroll")
        }
        return "[$label] @(${node.x},${node.y}) ${node.width}x${node.height}" + (if (flags.isNotEmpty()) " (${flags.joinToString("/")})" else "")
    }

    fun formatSnapshot(snapshot: ScreenSnapshot, maxNodes: Int = 30): String {
        val sb = StringBuilder()
        sb.appendLine("App: ${snapshot.packageName}")
        if (snapshot.windowTitle.isNotBlank()) sb.appendLine("Fenster: ${snapshot.windowTitle}")
        sb.appendLine("Elemente: ${snapshot.nodes.size}")
        snapshot.nodes.take(maxNodes).forEach { sb.appendLine("  • ${formatNode(it)}") }
        if (snapshot.nodes.size > maxNodes) sb.appendLine("  … und ${snapshot.nodes.size - maxNodes} weitere")
        return sb.toString().trimEnd()
    }
}

data class ScreenNode(
    val text: String = "",
    val contentDescription: String = "",
    val className: String = "",
    val resourceId: String = "",
    val x: Int = 0,
    val y: Int = 0,
    val width: Int = 0,
    val height: Int = 0,
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val scrollable: Boolean = false
)

data class ScreenSnapshot(
    val packageName: String = "",
    val windowTitle: String = "",
    val nodes: List<ScreenNode> = emptyList()
)
