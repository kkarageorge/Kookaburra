package personal.cartalk.core

import personal.cartalk.core.Talk.Phase
import personal.cartalk.core.Talk.State

/** What the watch shows for a conversation, and how it travels there: three lines, the phase, the big word and the hint. */
object WatchWords {
    /** [about] is the project's name for the screen, if the conversation is in one. */
    fun of(state: State, about: String? = null): String {
        val (title, hint) = when (state.phase) {
            Phase.STARTING -> "Opening Claude" to (about ?: "On your phone")
            Phase.TALKING -> when (state.activity) {
                Activity.LISTENING -> "Listening"
                Activity.THINKING -> "Thinking"
                Activity.SPEAKING -> "Speaking"
                null -> "Talk now"
            } to "Tap to stop"
            Phase.STOPPING -> "Stopping" to "One moment"
            Phase.PROBLEM -> "Couldn\u2019t start" to plain(CarWords.error(state.detail))
            Phase.IDLE -> "Stopped" to state.detail.ifEmpty { "Tap to talk" }
        }
        return listOf(state.phase.name, title, hint).joinToString("\n") { it.replace('\n', ' ') }
    }

    /** Muse has the microphone, so Claude can't start. */
    val museOn = "${Phase.PROBLEM.name}\nMuse is on a call\nEnd it first, then tap to try again"

    val projectGone = "${Phase.PROBLEM.name}\nProject not pinned\nPin it again in Kookaburra on your phone"

    /** A written message: the step on the first line, then the reply so far or what went wrong. */
    fun of(state: Ask.State): String = state.step.name + "\n" + (if (state.text.length > LONGEST) state.text.take(LONGEST) + "\u2026" else state.text)

    /** A message to the watch may not be much longer than this, and nobody reads more on a watch. */
    private const val LONGEST = 6000

    /** The car's wording, without its reminder to park. */
    private fun plain(error: String) =
        error.replace(Regex("When parked, (.)")) { it.groupValues[1].uppercase() }
}
