package net.prototux.aare.host

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Live text mirrored from a phone assistant's overlay (e.g. Gemini) by [AssistantTranscriptService]
 * while a [PhoneAssistantController] session is active.
 *
 * [activePackage] is set only during an active phone-assistant session so the accessibility service
 * does nothing and reads no window content at any other time.
 */
object AssistantTranscript {
    @Volatile
    var activePackage: String? = null
        private set

    private val _text = MutableStateFlow<String?>(null)
    val text: StateFlow<String?> = _text.asStateFlow()

    fun startSession(packageName: String) {
        _text.value = null
        activePackage = packageName
    }

    fun endSession() {
        activePackage = null
        _text.value = null
    }

    fun update(transcript: String?) {
        if (activePackage == null) return
        if (!transcript.isNullOrBlank()) _text.value = transcript
    }

    /**
     * Picks the meaningful live transcript / reply text from raw node strings collected from the
     * assistant's window, filtering out UI chrome labels and duplicate parent/child strings.
     */
    fun extract(rawNodes: List<String>): String? {
        val cleaned = rawNodes.mapNotNull { raw ->
            val trimmed = raw.trim().replace(WHITESPACE, " ")
            trimmed.takeIf { isMeaningful(it) }
        }
        if (cleaned.isEmpty()) return null

        // Deduplicate exact matches preserving order, and drop fragments that are already
        // contained verbatim inside a longer sibling/parent node in the same snapshot.
        val distinct = cleaned.distinct()
        val kept = distinct.filterIndexed { i, candidate ->
            distinct.none { other ->
                other.length > candidate.length && other.contains(candidate, ignoreCase = true)
            } || distinct.indexOf(candidate) != i
        }
        if (kept.isEmpty()) return null
        if (kept.size == 1) return kept[0]

        val last = kept.last()
        val prev = kept[kept.size - 2]
        val combined = "$prev\n$last"
        return if (combined.length <= MAX_COMBINED_CHARS) combined else last
    }

    private fun isMeaningful(text: String): Boolean {
        if (text.length < 2) return false
        if (text.none { it.isLetterOrDigit() }) return false
        return text.lowercase() !in BOILERPLATE
    }

    private val WHITESPACE = Regex("\\s+")
    private const val MAX_COMBINED_CHARS = 220

    private val BOILERPLATE = setOf(
        "ask gemini",
        "ask anything",
        "ask google",
        "gemini",
        "google",
        "gemini live",
        "live",
        "listening",
        "listening...",
        "listening…",
        "thinking",
        "thinking...",
        "thinking…",
        "show thinking",
        "tap to talk",
        "tap to speak",
        "microphone",
        "voice",
        "voice input",
        "close",
        "dismiss",
        "cancel",
        "send",
        "stop",
        "keyboard",
        "camera",
        "photos",
        "add",
        "add attachment",
        "add files",
        "attach",
        "attach file",
        "upload",
        "minimize",
        "collapse",
        "drag handle",
        "go live",
        "talk live with gemini",
        "pause",
        "resume",
        "more",
        "more options",
        "expand",
        "open",
        "open app",
        "open gemini",
        "share",
        "copy",
        "good response",
        "bad response",
        "sources",
        "learn more",
        "try again",
        "microphone automatic start is disabled this time. tap to talk.",
        "gemini can make mistakes, so double-check it",
    )
}
