package net.prototux.aare.host

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Optional accessibility service that mirrors live transcribed speech and replies from a phone
 * assistant's overlay (such as Gemini) to AARE's [PhoneAssistantBar] on the car screen.
 *
 * Reads window text ONLY while [AssistantTranscript.activePackage] is set (during an active
 * phone-assistant session); at all other times [onAccessibilityEvent] returns immediately.
 */
class AssistantTranscriptService : AccessibilityService() {

    override fun onServiceConnected() {
        Log.i(TAG, "AssistantTranscriptService connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = AssistantTranscript.activePackage ?: return
        val texts = ArrayList<String>(24)

        // 1. Collect any text carried directly on the event from the assistant package.
        if (event != null && event.packageName?.toString() == pkg) {
            event.text?.forEach { cs ->
                cs?.toString()?.takeIf { it.isNotBlank() }?.let { texts.add(it) }
            }
            event.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { texts.add(it) }
        }

        // 2. Collect roots from interactive windows, the active window, and the event's own source
        // (overlay / VoiceInteractionSession windows may only be reachable via event.source).
        val roots = ArrayList<AccessibilityNodeInfo>()
        runCatching {
            for (w in windows) {
                val r = w.root ?: continue
                if (r.packageName?.toString() == pkg) roots.add(r)
                else recycleCompat(r)
            }
        }
        if (roots.isEmpty()) {
            val active = rootInActiveWindow
            if (active != null && active.packageName?.toString() == pkg) {
                roots.add(active)
            } else if (active != null) {
                recycleCompat(active)
            }
        }
        if (roots.isEmpty() && event?.packageName?.toString() == pkg) {
            val src = event.source
            if (src != null) {
                roots.add(walkToRoot(src))
            }
        }

        for (root in roots) {
            try {
                collectText(root, texts, depth = 0)
            } finally {
                recycleCompat(root)
            }
        }

        val extracted = AssistantTranscript.extract(texts)
        if (texts.isNotEmpty() || roots.isNotEmpty()) {
            Log.i(TAG, "pkg=$pkg roots=${roots.size} raw=${texts.size} extracted=${extracted != null}")
        }
        AssistantTranscript.update(extracted)
    }

    override fun onInterrupt() = Unit

    private fun walkToRoot(start: AccessibilityNodeInfo): AccessibilityNodeInfo {
        var cur = start
        var steps = 0
        while (steps++ < MAX_DEPTH) {
            val p = cur.parent ?: break
            recycleCompat(cur)
            cur = p
        }
        return cur
    }

    private fun collectText(node: AccessibilityNodeInfo, out: MutableList<String>, depth: Int) {
        if (depth > MAX_DEPTH || out.size >= MAX_NODES) return
        val showingHint = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && node.isShowingHintText
        val txt = if (!showingHint) node.text?.toString()?.takeIf { it.isNotBlank() } else null
        if (txt != null) {
            out.add(txt)
        } else if (!node.isClickable) {
            // Compose / custom voice-transcription views sometimes expose text via contentDescription.
            // Skip clickable nodes so icon button descriptions ("Microphone", "Close") don't drown out speech.
            node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
        }
        val count = node.childCount
        for (i in 0 until count) {
            if (out.size >= MAX_NODES) break
            val child = node.getChild(i) ?: continue
            try {
                collectText(child, out, depth + 1)
            } finally {
                recycleCompat(child)
            }
        }
    }

    companion object {
        private const val TAG = "AareTranscript"
        private const val MAX_DEPTH = 24
        private const val MAX_NODES = 160

        @Suppress("DEPRECATION")
        private fun recycleCompat(node: AccessibilityNodeInfo) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                runCatching { node.recycle() }
            }
        }

        /** Whether this accessibility service is currently enabled in Android settings. */
        fun isEnabled(context: Context): Boolean {
            val enabled = runCatching {
                Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            }.getOrNull().orEmpty()
            if (enabled.isBlank()) return false
            val target = ComponentName(context, AssistantTranscriptService::class.java)
            return enabled.split(':').any { entry ->
                ComponentName.unflattenFromString(entry) == target
            }
        }
    }
}
