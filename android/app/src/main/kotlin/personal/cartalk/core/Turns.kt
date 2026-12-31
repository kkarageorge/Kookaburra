package personal.cartalk.core

import java.util.Locale

/**
 * Works out whose turn it is in a voice chat. Claude's app has no word for it on its screen (checked with version
 * 1.261225), but the text there gives it away: your words are typed in as you speak, then they become a message, then
 * the reply appears. The last look at the screen is kept in memory only, and none of it is ever logged.
 */
class Turns(private val now: () -> Long) {
    private val began = now()
    private var turn = Activity.LISTENING
    private var since = began
    private var last: List<String>? = null
    private var changedAt = began

    /** What you are saying, as far as it has been typed in. */
    private var draft = ""
    private var draftAt = 0L

    /** What was on the screen when you finished. Anything else is the reply. */
    private var known: Set<String> = emptySet()

    /** Short texts that turned up while Claude was speaking. If one grows, you have started talking. */
    private var fresh: Set<String> = emptySet()
    private var speakingUntil = 0L

    fun look(screen: ClaudeScreen): Activity? {
        val nodes = screen.voiceNodes
        if (nodes.isEmpty()) return null
        val written = nodes.filter { it.text.isNotBlank() && it.role != "EditText" }
        val texts = written.map { plain(it.text) }.filter { it.isNotEmpty() }
        val before = last ?: texts
        val time = now()
        val settled = time - changedAt >= SETTLED
        val added = texts.filter { it !in before }
        val gone = before.filter { it !in texts }
        val loaded = time - began > LOADING
        val sent = loaded && written.any { it.inMessage() && plain(it.text) in added }

        /** The text that one of [old] has grown into. */
        fun grown(old: Collection<String>) = added.firstOrNull { new -> old.any { it in gone && grows(it, new) } }

        when (turn) {
            Activity.LISTENING -> {
                val words = grown(gone)
                if (words != null) {
                    draft = words
                    draftAt = time
                }
                val finished = draft.isNotEmpty() && (
                    texts.none { same(draft, it) } || written.sentTexts().any { same(draft, it) } || time - draftAt >= PAUSE
                )
                when {
                    sent || finished -> think(before + texts.filter { same(draft, it) } + written.sentTexts())
                    // The rest of an answer, after Claude has looked something up.
                    loaded && draft.isEmpty() && added.any { it.length >= LONG } -> {
                        known = before.toSet()
                        become(Activity.SPEAKING)
                    }
                }
            }
            Activity.THINKING -> grown(listOf(draft))?.let { listen(it) }
            Activity.SPEAKING -> {
                val words = grown(fresh)
                when {
                    words != null -> listen(words)
                    sent -> think(before + written.sentTexts())
                    settled && added.any { it.length >= LONG } -> {
                        known = before.toSet()
                        become(Activity.SPEAKING)
                    }
                    settled -> fresh = fresh + added
                }
            }
        }
        // The reply can arrive in the same moment as your message, and it can be typed in bit by bit.
        if (turn == Activity.THINKING || (turn == Activity.SPEAKING && fresh.isEmpty() && added.isNotEmpty())) {
            val reply = texts.filter { it !in known && !(same(draft, it) && it.length <= draft.length * 5 / 4 + 3) }
            if (reply.isNotEmpty()) {
                if (turn == Activity.THINKING) become(Activity.SPEAKING)
                speakingUntil = since + reply.sumOf { it.length } * PER_LETTER + SETTLED
            }
        }
        if (turn == Activity.SPEAKING && time > speakingUntil) listen("")
        if (turn == Activity.THINKING && time - since > GIVE_UP) listen("")

        if (texts != before) changedAt = time
        last = texts
        val muted = nodes.any { plain(it.label) == "microphone" && plain(it.state) == "off" }
        return if (turn == Activity.LISTENING && muted) null else turn
    }

    private fun listen(words: String) {
        become(Activity.LISTENING)
        draft = words
        draftAt = since
    }

    private fun think(seen: Collection<String>) {
        known = seen.toSet()
        become(Activity.THINKING)
    }

    private fun become(next: Activity) {
        turn = next
        since = now()
        fresh = emptySet()
        if (next == Activity.SPEAKING) draft = ""
    }

    private companion object {
        /** A chat's older messages can still be loading this long after voice mode opens. */
        const val LOADING = 4000L

        /** A pause this long means you have finished, even if your words stay where they are. */
        const val PAUSE = 1500L
        const val SETTLED = 1500L
        const val GIVE_UP = 90_000L

        /** Nobody says this many letters between two looks at the screen. */
        const val LONG = 40

        /** Claude read out 280 letters in 17 seconds and 590 in 36. [plain] drops about one in five. */
        const val PER_LETTER = 76L

        fun plain(s: String) = s.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

        /** [new] is [old] with more words, allowing for the last few being heard differently. */
        fun grows(old: String, new: String) = old.isNotEmpty() && new.length > old.length && same(old, new)

        fun same(a: String, b: String): Boolean {
            val shorter = minOf(a.length, b.length)
            return shorter > 0 && a.commonPrefixWith(b).length >= maxOf(1, shorter * 6 / 10)
        }

        /** Your sent messages are the only texts inside something that can be pressed and describes itself. */
        fun UiNode.inMessage() = andParents().take(4).any { it.clickable && it.state.isNotBlank() }

        fun List<UiNode>.sentTexts() = filter { it.inMessage() }.map { plain(it.text) }
    }
}
