package net.prototux.aare.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AssistantTranscriptTest {
    @Test fun ignoresGeminiBoilerplate() {
        assertNull(AssistantTranscript.extract(listOf("Ask Gemini", "Drag handle", "Minimize", "Add attachment", "Microphone", "Live", "Close", " ")))
    }

    @Test fun extractsLiveTranscript() {
        val text = AssistantTranscript.extract(listOf("Ask Gemini", "what's the weather tomorrow", "Close"))
        assertEquals("what's the weather tomorrow", text)
    }

    @Test fun combinesShortPromptAndReply() {
        val text = AssistantTranscript.extract(
            listOf("Ask Gemini", "What time is it?", "It's 12:35 AM.", "Good response", "Bad response"),
        )
        assertEquals("What time is it?\nIt's 12:35 AM.", text)
    }

    @Test fun deduplicatesParentAndChildSubstrings() {
        val text = AssistantTranscript.extract(
            listOf("Navigating to", "Navigating to Home Depot", "Close"),
        )
        assertEquals("Navigating to Home Depot", text)
    }

    @Test fun ignoresUpdatesOutsideActiveSession() {
        AssistantTranscript.endSession()
        AssistantTranscript.update("should be ignored")
        assertNull(AssistantTranscript.text.value)

        AssistantTranscript.startSession("com.google.android.googlequicksearchbox")
        AssistantTranscript.update("hello gemini")
        assertEquals("hello gemini", AssistantTranscript.text.value)

        AssistantTranscript.endSession()
        assertNull(AssistantTranscript.text.value)
    }
}
