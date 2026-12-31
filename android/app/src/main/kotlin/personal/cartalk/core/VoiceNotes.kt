package personal.cartalk.core

import java.util.Locale

/**
 * Notes how voice mode's screen changes, to find out how Claude shows that it is thinking or speaking. It never holds
 * what is said: a control's name is written down only if it is short and made up entirely of [WORDS], and a text only if it
 * is one of [STATUS]. A single word that you say, such as "stop", can be a control's name too. Of anything else only the
 * kind of element, its place and a rough length are kept.
 */
class VoiceNotes(private val now: () -> Long, private val log: (String) -> Unit) {
    private var seen: Map<String, Int> = emptyMap()
    private var letters = 0
    private var lettersAt = 0L
    private var lines = 0

    fun look(screen: ClaudeScreen) {
        val nodes = screen.voiceNodes
        val current = nodes.mapNotNull(::describe).groupingBy { it }.eachCount()
        val gone = seen.filter { (what, n) -> (current[what] ?: 0) < n }.keys
        val new = current.filter { (what, n) -> (seen[what] ?: 0) < n }.keys
        seen = current
        new.forEach { note("+ $it") }
        gone.forEach { note("- $it") }

        // Text that grows by itself is a reply being written out or your words being typed in.
        val total = nodes.sumOf { it.text.length }
        if (total != letters && now() - lettersAt >= 1000) {
            note("Amount of text: ${if (total > letters) "more" else "less"}")
            letters = total
            lettersAt = now()
        }
    }

    private fun note(line: String) {
        if (lines < MAX) log("Voice screen $line")
        lines++
    }

    private fun describe(node: UiNode): String? {
        val said = listOf("text" to node.text, "label" to node.label, "state" to node.state)
            .filter { it.second.isNotBlank() }.map { (kind, s) -> "$kind ${safe(s, WORDS.takeIf { kind != "text" })}" }
        if (said.isEmpty() && !node.clickable) return null
        // Messages scroll and grow, so only a control's exact place is worth noting.
        val place = if (node.clickable) "${node.left},${node.top} ${node.width}x${node.height}" else ""
        return listOf(node.role, place, if (node.selected) "selected" else "", if (node.enabled) "" else "off")
            .plus(said).filter { it.isNotEmpty() }.joinToString(" ")
    }

    companion object {
        /** Lines for one conversation, so the notes can't push the rest of the report out. */
        const val MAX = 250

        private val WORDS = (
            "a active again ahead and animation answer app audio avatar bad by call chat claude claude's click close connected connecting " +
                "conversation copy dismiss done double end ended error finished for generating getting go good hands-free icon hear hold in " +
                "interrupt is it just listen listening live logo looking loading message microphone more mic mode model moment mute " +
                "muted now off on one open options output pause paused playing press processing push read ready reconnecting " +
                "recording release replying responding response resume retry say search searching selected send " +
                "settings share something speak speaking speaker start started starting still stop stopped talk talking tap " +
                "the thinking to transcribing transcript try turn typing unmute unmuted up using voice wait waiting " +
                "web while with working writing you your"
            ).split(" ").toSet()

        private val STATUS = (
            "thinking listening speaking searching connecting reconnecting responding processing transcribing paused muted"
            ).split(" ").toSet()

        /** The text itself if it can only be a control or a status, otherwise a rough length. */
        fun safe(s: String, names: Set<String>? = WORDS): String {
            val words = s.lowercase(Locale.ROOT).replace('\u2019', '\'')
                .split(Regex("[^a-z'\\-]+")).filter { it.isNotEmpty() }
            val known =
                if (names == null) words.size == 1 && words[0] in STATUS else words.size in 1..5 && words.all { it in names }
            val plain = s.none { it.isDigit() } && s.length <= 40 && known
            return when {
                plain -> "\"${words.joinToString(" ")}\""
                s.length <= 20 -> "(short)"
                s.length <= 80 -> "(medium)"
                else -> "(long)"
            }
        }
    }
}
