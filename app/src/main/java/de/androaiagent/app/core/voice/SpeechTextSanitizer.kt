package de.androaiagent.app.core.voice

/**
 * Pure-Kotlin speech preparation utilities for TTS output and voice stop commands.
 * Fully JVM-testable with zero Android framework dependencies.
 */
object SpeechTextSanitizer {

    private val thinkBlockRegex = Regex("<think\\b[^>]*>.*?</think>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val unclosedThinkRegex = Regex("<think\\b[^>]*>.*$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val fencedCodeRegex = Regex("```[a-zA-Z0-9_+\\-]*\\s*[\\s\\S]*?```", RegexOption.MULTILINE)
    private val inlineCodeRegex = Regex("`([^`]+)`")
    private val markdownLinkRegex = Regex("\\[([^\\]]+)]\\((https?://[^)\\s]+)\\)")
    private val markdownImageRegex = Regex("!\\[([^\\]]*)]\\([^)]*\\)")
    private val rawUrlRegex = Regex("https?://\\S+")
    private val tableSepRegex = Regex("^[|\\s:\\-]+$", RegexOption.MULTILINE)
    private val headingRegex = Regex("^#{1,6}\\s+", RegexOption.MULTILINE)
    private val bulletRegex = Regex("^\\s*[-*•+]\\s+", RegexOption.MULTILINE)
    private val boldItalicRegex = Regex("(\\*\\*\\*|\\*\\*|\\*|___|__|_)([^\\n]+?)\\1")
    private val htmlTagRegex = Regex("</?[a-zA-Z][a-zA-Z0-9]*[^>]*>")
    private val multiSpaceRegex = Regex("[ \\t]{2,}")
    private val multiNewlineRegex = Regex("\\n{2,}")

    private val stopPhrasesExact = setOf(
        "stop", "stopp", "halt", "ruhe", "schweig", "aus", "beenden", "abbruch", "abbrechen",
        "pause", "shut up", "be quiet", "quiet", "cancel", "never mind", "nevermind",
        "sprechstopp", "sprachstopp", "vorlesen stoppen", "nicht mehr vorlesen",
        "stop talking", "stop speaking", "stop reading", "stop listening", "fertig", "danke das reicht"
    )

    private val stopPhraseRegex = Regex(
        "^(?:bitte\\s+|please\\s+|hey\\s+|okay\\s+|ok\\s+)?(?:" +
            "stopp?|halt|ruhe|abbrechen|beenden|stop\\s+(?:talking|speaking|reading|listening)|" +
            "vorlesen\\s+(?:stoppen|beenden)|hör(?:e)?\\s+auf|" +
            "sprachmodus\\s+(?:aus|beenden)|hands[-\\s]?free\\s+(?:off|stop|aus)" +
            ")\\s*[.!]*$",
        RegexOption.IGNORE_CASE
    )

    /**
     * Strips reasoning tags, code blocks, Markdown markup, and raw URLs so TTS sounds natural.
     */
    fun cleanForSpeech(rawText: String, lang: String = "de"): String {
        if (rawText.isBlank()) return ""
        val codeReplacement = if (lang == "en") " Code block omitted. " else " Code-Block übersprungen. "
        val linkWord = if (lang == "en") "Link" else "Link"

        var text = rawText
        text = thinkBlockRegex.replace(text, " ")
        text = unclosedThinkRegex.replace(text, " ")
        text = fencedCodeRegex.replace(text, codeReplacement)
        text = markdownImageRegex.replace(text) { it.groupValues[1].trim() }
        text = markdownLinkRegex.replace(text) { it.groupValues[1].trim() }
        text = rawUrlRegex.replace(text, linkWord)
        text = inlineCodeRegex.replace(text) { it.groupValues[1] }
        text = tableSepRegex.replace(text, " ")
        text = text.replace("|", ", ")
        text = headingRegex.replace(text, "")
        text = bulletRegex.replace(text, "")
        text = text.replace(Regex("^\\s*>\\s?", RegexOption.MULTILINE), "")
        // Unwrap nested markdown emphasis cleanly
        repeat(2) {
            text = boldItalicRegex.replace(text) { it.groupValues[2] }
        }
        text = htmlTagRegex.replace(text, " ")
        text = text.replace(Regex("[*_~`#]+"), " ")
        // Remove decorative emojis/symbols that TTS reads awkwardly while keeping DE/EN punctuation & currency
        text = text.replace(Regex("[\\x{1F300}-\\x{1FAFF}\\x{2600}-\\x{27BF}]"), " ")
        text = multiNewlineRegex.replace(text, ". ")
        text = text.replace('\n', ' ')
        text = multiSpaceRegex.replace(text, " ")
        text = text.replace(Regex("\\s+([.,!?;:])"), "$1")
        text = text.replace(Regex("\\.\\s*\\."), ".")
        return text.trim()
    }

    /**
     * Splits sanitized text into TTS-friendly chunks on sentence boundaries without dropping content.
     */
    fun splitIntoChunks(cleanText: String, maxChunkChars: Int = 280): List<String> {
        val text = cleanText.trim()
        if (text.isEmpty()) return emptyList()
        val limit = maxChunkChars.coerceAtLeast(40)
        if (text.length <= limit) return listOf(text)

        val sentences = Regex("(?<=[.!?])\\s+")
            .split(text)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val chunks = mutableListOf<String>()
        val current = StringBuilder()

        fun flushCurrent() {
            if (current.isNotEmpty()) {
                chunks.add(current.toString().trim())
                current.setLength(0)
            }
        }

        fun appendOversized(sentence: String) {
            val parts = Regex("(?<=[,;:])\\s+").split(sentence).map { it.trim() }.filter { it.isNotEmpty() }
            for (part in parts) {
                if (part.length <= limit) {
                    if (current.isNotEmpty() && current.length + 1 + part.length > limit) {
                        flushCurrent()
                    }
                    if (current.isNotEmpty()) current.append(' ')
                    current.append(part)
                } else {
                    flushCurrent()
                    val words = part.split(Regex("\\s+"))
                    for (word in words) {
                        if (word.length > limit) {
                            flushCurrent()
                            var idx = 0
                            while (idx < word.length) {
                                val end = (idx + limit).coerceAtMost(word.length)
                                chunks.add(word.substring(idx, end))
                                idx = end
                            }
                        } else {
                            if (current.isNotEmpty() && current.length + 1 + word.length > limit) {
                                flushCurrent()
                            }
                            if (current.isNotEmpty()) current.append(' ')
                            current.append(word)
                        }
                    }
                }
            }
        }

        for (sentence in sentences) {
            if (sentence.length <= limit) {
                if (current.isNotEmpty() && current.length + 1 + sentence.length > limit) {
                    flushCurrent()
                }
                if (current.isNotEmpty()) current.append(' ')
                current.append(sentence)
            } else {
                flushCurrent()
                appendOversized(sentence)
            }
        }
        flushCurrent()
        return chunks
    }

    /**
     * Recognizes concise DE/EN stop commands to cancel TTS or hands-free listening cleanly.
     */
    fun isVoiceStopPhrase(transcript: String): Boolean {
        val normalized = transcript
            .trim()
            .lowercase()
            .replace(Regex("[.,!?;:\"'„“]+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (normalized.isEmpty()) return false
        return normalized in stopPhrasesExact || stopPhraseRegex.matches(normalized)
    }
}
