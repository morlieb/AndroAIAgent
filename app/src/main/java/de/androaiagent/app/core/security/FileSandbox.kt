package de.androaiagent.app.core.security

import java.io.File

class SandboxViolationException(message: String) : SecurityException(message)

/**
 * Pure Kotlin canonical-path sandbox blocking traversal, null bytes, and symlink escapes.
 */
object FileSandbox {
    fun resolveSafe(sandboxRoot: File, relativeOrAbsolute: String): File {
        if (relativeOrAbsolute.contains('\u0000')) {
            throw SandboxViolationException("Null byte in path rejected")
        }
        val rootCanonical = sandboxRoot.canonicalPath
        val raw = File(relativeOrAbsolute)
        val candidate = if (raw.isAbsolute) raw else File(sandboxRoot, relativeOrAbsolute)
        val candCanonical = candidate.canonicalPath

        if (candCanonical != rootCanonical && !candCanonical.startsWith(rootCanonical + File.separator)) {
            throw SandboxViolationException("Path escapes workspace sandbox: $relativeOrAbsolute")
        }
        return File(candCanonical)
    }

    fun relativePath(sandboxRoot: File, target: File): String {
        val root = sandboxRoot.canonicalPath
        val path = target.canonicalPath
        return if (path.startsWith(root + File.separator)) {
            path.removePrefix(root + File.separator)
        } else {
            target.name
        }
    }

    fun sanitizeSlug(title: String, fallbackPrefix: String = "note"): String {
        val lowered = title.trim().lowercase()
            .replace("ä", "ae")
            .replace("ö", "oe")
            .replace("ü", "ue")
            .replace("ß", "ss")
        val cleaned = lowered.replace(Regex("[^a-z0-9]+"), "-").trim('-').take(56)
        return cleaned.ifEmpty { "$fallbackPrefix-${System.currentTimeMillis() % 100000}" }
    }
}
