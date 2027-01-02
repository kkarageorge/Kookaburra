package personal.cartalk.core

import java.util.Locale

/**
 * Finds the two controls this app may press in the Muse app: the phone icon that starts a voice call in the chat, and
 * the one that hangs up. Always by wording. The exact wording of Muse's Android app was not known when this was
 * written (2-Jan-2027), so a few likely ones are accepted, and [describe] shows what was there when none of them fits.
 */
class MuseScreen(private val roots: List<UiNode> = emptyList()) {
    /** Muse isn't on the phone's screen. */
    val isEmpty get() = roots.isEmpty()

    /** Starts a voice call. It sits at the top right of the chat; the same words in a message don't count. */
    val callButton: UiNode? by lazy {
        roots.firstNotNullOfOrNull { root ->
            if (root.all().any { it.says(HANG_UP) && it.button(root) != null }) return@firstNotNullOfOrNull null
            root.all().filter { it.says(CALL) && it.inTopRight(root) }
                .mapNotNull { it.button(root) }.filter { it.width <= root.width / 2 }.maxByOrNull { it.centerX }
        }
    }

    /** A call is on the screen, going by a control that only a call has. */
    val inCall get() = hangUpButton != null

    val hangUpButton: UiNode? by lazy { find(HANG_UP) }

    /** Also takes shorter wording. Use it only while a call is known to be running. */
    val endButton: UiNode? get() = hangUpButton ?: find(END)

    /** For the report. Labels can contain chat titles, so only words from a fixed list are written down. */
    fun describe(): String = buildString {
        appendLine("  Muse call button: ${callButton != null}, in a call: $inCall")
        for (root in roots) for (node in root.all()) {
            val name = when {
                clean(node.label).isNotEmpty() -> known(node.label) ?: "(unknown, ${clean(node.label).split(' ').size} words)"
                node.clickable -> "(no label)"
                else -> continue
            }
            appendLine("  [${node.left},${node.top} ${node.width}x${node.height}] $name${if (node.clickable) "" else ", not a button"}")
        }
    }

    private fun find(names: Regex): UiNode? = roots.firstNotNullOfOrNull { root ->
        root.all().filter { it.says(names) }.mapNotNull { it.button(root) }.maxByOrNull { it.centerY }
    }

    private companion object {
        private const val WITH = "(?: (?:with |to )?(?:muse|meta ai))?(?: button)?"
        val CALL = Regex(
            "(?:phone|(?:(?:start|begin|make|new) )?(?:an? )?(?:(?:(?:voice|audio|phone|live) )?call|(?:live )?voice(?: (?:chat|mode|conversation))?))$WITH",
        )
        val HANG_UP = Regex("(?:hang up|(?:end|leave|stop|finish) (?:the |this )?(?:(?:voice|audio|phone|live) )?(?:call|voice chat|voice mode|conversation))$WITH")
        val END = Regex("end|leave|disconnect")
        val WORDS = setOf(
            "a", "add", "ai", "an", "and", "app", "assistant", "attach", "audio", "back", "begin", "button", "call", "camera",
            "chat", "close", "conversation", "dictate", "dismiss", "end", "file", "gallery", "hang", "headphones", "history",
            "home", "image", "input", "leave", "live", "make", "menu", "message", "meta", "mic", "microphone", "mode", "more",
            "muse", "mute", "navigate", "navigation", "new", "open", "options", "phone", "photo", "profile", "record", "search",
            "send", "settings", "share", "speak", "speaker", "start", "stop", "talk", "the", "to", "type", "unmute", "up", "use",
            "video", "voice", "with",
        )
        val space = Regex("[\\s,.\u2026]+")

        fun clean(s: String) = s.lowercase(Locale.ROOT).replace(space, " ").trim()
        fun known(s: String) = clean(s).takeIf { words -> words.split(' ').all { it in WORDS } }
        fun UiNode.says(names: Regex) = names.matches(clean(label)) || names.matches(clean(text))
        fun UiNode.inTopRight(root: UiNode) = centerY < root.top + root.height / 5 && centerX > root.centerX

        /** What to press for this label. It may be as wide as the screen, but a tall clickable area around it would do something else. */
        fun UiNode.button(root: UiNode) = andParents().take(4)
            .firstOrNull { it.clickable }?.takeIf { it.enabled && it.height <= root.height / 4 }
    }
}
