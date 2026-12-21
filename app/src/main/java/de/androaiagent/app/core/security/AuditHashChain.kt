package de.androaiagent.app.core.security

import java.security.MessageDigest

object AuditHashChain {
    const val GENESIS_HASH = "0000000000000000000000000000000000000000000000000000000000000000"

    data class AuditEntry(
        val seq: Long,
        val timestampMs: Long,
        val sessionId: String,
        val userPrompt: String,
        val model: String,
        val toolName: String,
        val argsJson: String,
        val policyDecision: String,
        val approved: Boolean,
        val resultSummary: String,
        val undoId: String,
        val prevHash: String,
        val entryHash: String
    )

    fun canonicalPayload(
        timestampMs: Long,
        sessionId: String,
        userPrompt: String,
        model: String,
        toolName: String,
        argsJson: String,
        policyDecision: String,
        approved: Boolean,
        resultSummary: String,
        undoId: String
    ): String {
        return listOf(
            timestampMs.toString(),
            sessionId,
            userPrompt.take(500),
            model,
            toolName,
            argsJson,
            policyDecision,
            if (approved) "1" else "0",
            resultSummary.take(500),
            undoId
        ).joinToString("|")
    }

    fun sha256Hex(input: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val bytes = md.digest(input.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            sb.append(String.format("%02x", b))
        }
        return sb.toString()
    }

    fun computeEntryHash(prevHash: String, canonicalPayload: String): String {
        return sha256Hex("$prevHash:$canonicalPayload")
    }

    fun verifyChain(entriesAsc: List<AuditEntry>): Pair<Boolean, Int> {
        var expectedPrev = GENESIS_HASH
        for (e in entriesAsc) {
            if (e.prevHash != expectedPrev) return false to entriesAsc.size
            val payload = canonicalPayload(
                timestampMs = e.timestampMs,
                sessionId = e.sessionId,
                userPrompt = e.userPrompt,
                model = e.model,
                toolName = e.toolName,
                argsJson = e.argsJson,
                policyDecision = e.policyDecision,
                approved = e.approved,
                resultSummary = e.resultSummary,
                undoId = e.undoId
            )
            val computed = computeEntryHash(expectedPrev, payload)
            if (computed != e.entryHash) return false to entriesAsc.size
            expectedPrev = computed
        }
        return true to entriesAsc.size
    }
}
