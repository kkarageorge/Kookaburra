package personal.cartalk.core

import java.util.Locale

/**
 * Works out whose turn it is in a voice chat. Claude's app shows a word for it only now and then (checked with
 * version 1.261225), but the text there gives it away: your words are typed in as you speak, then they become a message,
 * then the reply appears. The last look at the screen is kept in memory only, and none of it is ever logged.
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

    /** Your messages that were on the screen at the last look. */
    private var sentBefore: Set<String> = emptySet()

    /** A short text that turned up while Claude was thinking. It is a short reply, or you saying something more. */
    private var maybe = ""
    private var maybeAt = 0L

    /** Short texts that turned up while Claude was speaking. If one grows, you have started talking. */
    private var fresh: Set<String> = emptySet()

    /** All of the reply so far. The screen scrolls along with a long one, so no single look shows all of it. */
    private var reply: List<String> = emptyList()
    private var saidThinking = false

    fun look(screen: ClaudeScreen): Activity? {
        val nodes = screen.voiceNodes
        // Claude carries on behind another app.
        if (nodes.isEmpty()) return if (last == null) null else expire()
        val written = nodes.filter { it.text.isNotBlank() && it.role != "EditText" && !it.isStatus() }
        val texts = written.map { plain(it.text) }.filter { it.isNotEmpty() }
        val before = last ?: texts
        val time = now()
        val settled = time - changedAt >= SETTLED
        val added = texts.filter { it !in before }
        val gone = before.filter { it !in texts }
        val loaded = time - began > LOADING
        // Your words sit in an empty bubble first, and only a moment later does it say that they were sent.
        val messages = written.filter { it.inMessage() }.map { plain(it.text) }.toSet()
        val yours = written.filter { it.inBubble() }.map { plain(it.text) }.toSet()
        val sent = loaded && last != null && messages.any { it !in sentBefore }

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
                    texts.none { same(draft, it) } || messages.any { same(draft, it) } || time - draftAt >= PAUSE
                )
                when {
                    sent || finished -> think(before + texts.filter { same(draft, it) } + messages)
                    // The rest of an answer, after Claude has looked something up.
                    loaded && draft.isEmpty() && added.any { it.length >= LONG && it !in yours } -> {
                        known = before.toSet()
                        become(Activity.SPEAKING)
                    }
                }
            }
            Activity.THINKING -> {
                if (sent) known = known + messages
                val words = grown(listOf(draft, maybe).filter { it.isNotEmpty() })
                // Nobody says that much between two looks, so then it is the reply being written out.
                if (words != null && words.length - maxOf(draft.length, maybe.length) < LONG) listen(words)
            }
            Activity.SPEAKING -> {
                val words = grown(fresh)
                when {
                    words != null -> listen(words)
                    sent -> think(before + messages)
                    settled -> fresh = fresh + added.filter { it.length < LONG }
                }
            }
        }
        val replies = texts.filter {
            it !in known && it !in yours && !(same(draft, it) && it.length <= draft.length * 5 / 4 + 3)
        }
        if (turn == Activity.THINKING) {
            val short = replies.firstOrNull()
            when {
                replies.any { it.length >= LONG } -> become(Activity.SPEAKING)
                short == null -> maybe = ""
                short != maybe -> {
                    maybe = short
                    maybeAt = time
                }
                time - maybeAt >= SETTLED -> become(Activity.SPEAKING)
            }
        }
        if (turn == Activity.SPEAKING) for (part in replies) if (part !in fresh) {
            // A part that is still being written out replaces what there was of it.
            reply = reply.filterNot { grows(it, part) || it == part } + part
        }

        // The word is only there for a moment. What follows it is still thinking, until the reply comes.
        val saysThinking = screen.activity == Activity.THINKING
        if (saysThinking && !saidThinking && turn != Activity.THINKING) think(texts)
        saidThinking = saysThinking

        if (texts != before) changedAt = time
        last = texts
        sentBefore = messages
        val muted = nodes.any { plain(it.label) == "microphone" && plain(it.state) == "off" }
        return if (expire() == Activity.LISTENING && muted) null else turn
    }

    /** Goes back to listening once the reply must have been read out, or none came. */
    private fun expire(): Activity {
        val lasted = now() - since
        if (turn == Activity.SPEAKING && lasted > reply.sumOf { it.length } * PER_LETTER + SETTLED) listen("")
        if (turn == Activity.THINKING && lasted > GIVE_UP) listen("")
        return turn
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
        reply = emptyList()
        maybe = ""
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

        /** Your words, sent or about to be. A card in a reply can be pressed too, but it has a name. */
        fun UiNode.inBubble() = andParents().take(4).any { it.clickable && it.label.isBlank() }

        fun UiNode.isStatus() = plain(text) in STATUS

        val STATUS = setOf("thinking", "claudeisthinking", "listening", "speaking")
    }
}
