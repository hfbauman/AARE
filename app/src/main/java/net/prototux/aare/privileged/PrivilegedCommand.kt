package net.prototux.aare.privileged

/**
 * The commands a privileged helper runs, each a fixed argv: no shell, nothing expanded, and the
 * only input a package name that [HelperInput] already accepted. Pure, so each argv is tested on
 * the JVM; the helper runs them with [run] ([runFixed]) and judges the result with [succeeded].
 */
sealed class PrivilegedCommand(
    /** The program and its arguments, one element each. */
    val argv: List<String>,
    /** How long it may take before it is killed. */
    val timeoutMs: Long,
    /** Maximum bytes of stdout/stderr to retain from [runFixed]. */
    val maxOutput: Int = 4096,
) {
    /** Runs it (blocks up to [timeoutMs], not on the main thread). */
    fun run(): FixedRun = runFixed(argv, timeoutMs, maxOutput)

    /** Whether [run] did what was asked: by default, it exited with 0. */
    open fun succeeded(r: FixedRun): Boolean = r.ok

    /** Turns the phone's location on or off. */
    class LocationEnabled(on: Boolean) : PrivilegedCommand(listOf("cmd", "location", "set-location-enabled", on.toString()), 10_000)

    /** Wakes the phone's screen, which keeps a virtual display active. Answers at once. */
    data object Wakeup : PrivilegedCommand(listOf("/system/bin/cmd", "power", "wakeup"), 5_000)

    /**
     * Starts AARE's location bridge ([BRIDGE_CLASS] in [appPackage]): a foreground service started
     * by the shell or root gets the while-in-use location a start from the background doesn't.
     */
    class StartLocationBridge(appPackage: String) :
        PrivilegedCommand(listOf("am", "start-foreground-service", "-n", "$appPackage/$BRIDGE_CLASS"), 10_000) {
        override fun succeeded(r: FixedRun) = amSucceeded(r)
    }

    /** Reads the active voice interaction service ("package/class", or "null"): see [voicePackage]. */
    data object ActiveVoiceService : PrivilegedCommand(listOf("cmd", "settings", "get", "secure", "voice_interaction_service"), 5_000)

    /** Shows the active voice interaction service's session, as its assistant gesture would. */
    data object ShowVoiceSession : PrivilegedCommand(listOf("cmd", "voiceinteraction", "show"), 10_000) {
        // It may print its failure (a callback that failed or never came) rather than exit with it.
        override fun succeeded(r: FixedRun) = r.ok && FAILURE_WORDS.none { r.output.contains(it, ignoreCase = true) }
    }

    /** Reads global `power_button_long_press` (5 = assistant). */
    data object PowerLongPressSetting : PrivilegedCommand(listOf("cmd", "settings", "get", "global", "power_button_long_press"), 5_000)

    /** Long-presses KEYCODE_POWER (26) when `power_button_long_press == 5`: opens Gemini with auto-mic both locked & unlocked. */
    data object PowerAssistKey : PrivilegedCommand(listOf("input", "keyevent", "--longpress", KEYCODE_POWER), 5_000) {
        override fun succeeded(r: FixedRun) = ShowVoiceSession.succeeded(r)
    }

    /** Sends KEYCODE_VOICE_ASSIST (231) to open the active voice interaction service with mic listening (works locked on Android 17+ shell). */
    data object AssistKey : PrivilegedCommand(listOf("input", "keyevent", KEYCODE_VOICE_ASSIST), 5_000) {
        override fun succeeded(r: FixedRun) = ShowVoiceSession.succeeded(r)
    }

    /** Hides the active voice interaction service's session: it stops listening or speaking. */
    data object HideVoiceSession : PrivilegedCommand(listOf("cmd", "voiceinteraction", "hide"), 10_000) {
        override fun succeeded(r: FixedRun) = ShowVoiceSession.succeeded(r)
    }

    /** Dumps voice interaction manager state to check whether the active voice overlay is currently shown (`mShown=true`). */
    data object VoiceSessionDump : PrivilegedCommand(listOf("dumpsys", "voiceinteraction"), 5_000, maxOutput = 65_536)

    /** Dumps window displays to check whether [packageName] currently owns focus (`mCurrentFocus` / `mFocusedApp`). */
    data object WindowDisplaysDump : PrivilegedCommand(listOf("dumpsys", "window", "displays"), 5_000, maxOutput = 262_144)

    /** Sends KEYCODE_BACK (4) to dismiss the active voice overlay on Android 17+ shell when `cmd voiceinteraction hide` is denied. */
    data object BackKey : PrivilegedCommand(listOf("input", "keyevent", KEYCODE_BACK), 5_000) {
        override fun succeeded(r: FixedRun) = ShowVoiceSession.succeeded(r)
    }

    /** Opens [packageName]'s voice assist activity in a new task (auto-starts mic on Gemini / Android 17+). */
    class VoiceAssist(packageName: String) : PrivilegedCommand(
        listOf("am", "start", "-a", ACTION_VOICE_ASSIST, "-p", packageName, "-f", FLAG_NEW_TASK), 10_000,
    ) {
        override fun succeeded(r: FixedRun) = amSucceeded(r)
    }

    /** Opens [packageName]'s voice command activity in a new task. */
    class VoiceCommand(packageName: String) : PrivilegedCommand(
        listOf("am", "start", "-a", ACTION_VOICE_COMMAND, "-p", packageName, "-f", FLAG_NEW_TASK), 10_000,
    ) {
        override fun succeeded(r: FixedRun) = amSucceeded(r)
    }

    companion object {
        /** The bridge service's class (LocationBridgeService), as `am -n` takes it after the package. */
        const val BRIDGE_CLASS = "net.prototux.aare.service.LocationBridgeService"
        /** Intent.ACTION_VOICE_COMMAND. */
        const val ACTION_VOICE_COMMAND = "android.intent.action.VOICE_COMMAND"
        /** android.intent.action.VOICE_ASSIST (starts voice assistant with mic listening). */
        const val ACTION_VOICE_ASSIST = "android.intent.action.VOICE_ASSIST"
        /** Intent.FLAG_ACTIVITY_NEW_TASK, as `am -f` takes it. */
        const val FLAG_NEW_TASK = "0x10000000"
        /** KeyEvent.KEYCODE_BACK, as `input keyevent` takes it to dismiss a shown voice overlay. */
        const val KEYCODE_BACK = "4"
        /** KeyEvent.KEYCODE_POWER, as `input keyevent --longpress` takes it when power_button_long_press == 5. */
        const val KEYCODE_POWER = "26"
        /** KeyEvent.KEYCODE_VOICE_ASSIST, as `input keyevent` takes it. */
        const val KEYCODE_VOICE_ASSIST = "231"
        /** Settings.Global.POWER_BUTTON_LONG_PRESS value for digital assistant. */
        const val POWER_LONG_PRESS_ASSISTANT = "5"
        private val FAILURE_WORDS = listOf("fail", "false", "not called", "error", "exception")

        /** `am` reports a refused start ("Error: ...") on its output, with exit 0 on some versions. */
        internal fun amSucceeded(r: FixedRun) = r.ok && !r.output.contains("Error")

        /** The package of [ActiveVoiceService]'s answer, or null when there is none (or it isn't one). */
        fun voicePackage(output: String): String? {
            val component = output.trim()
            if ('/' !in component) return null
            return component.substringBefore('/').takeIf { HelperInput.packageName(it) }
        }

        /** Whether [VoiceSessionDump]'s output reports an active shown voice interaction session (`mShown=true`). */
        fun isVoiceSessionShown(output: String): Boolean =
            output.lineSequence().any { it.trim() == "mShown=true" }

        /** Whether [WindowDisplaysDump]'s output shows a window or activity of [packageName] currently focused. */
        fun isPackageFocused(output: String, packageName: String): Boolean =
            output.lineSequence().any { line ->
                val t = line.trim()
                (t.startsWith("mCurrentFocus=") || t.startsWith("mFocusedApp=")) && t.contains(" $packageName/")
            }
    }
}
