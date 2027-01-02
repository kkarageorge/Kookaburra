package personal.cartalk.core

import personal.cartalk.core.Talk.Phase
import personal.cartalk.core.Talk.State

/** The words on the car's conversation screen, and which project was asked for by voice. The status is the big word. */
object CarWords {
    data class Words(val title: String, val subtitle: String)

    /**
     * [subject] is what the conversation is about: "Briefing", a project's short name, or just [who] ("Claude", "Muse").
     * [talked] means voice mode did open, so play carries that chat on.
     */
    fun of(state: State, who: String, subject: String, talked: Boolean, switchingTo: String? = null): Words {
        val about = if (subject == who) "" else subject
        return when (state.phase) {
            Phase.STARTING -> Words("Opening $who", about.ifEmpty { "One moment" })
            Phase.STOPPING -> if (switchingTo != null) Words("Switching to $switchingTo", "One moment") else Words("Stopping", subject)
            Phase.TALKING -> {
                val briefing = state.briefing && who != "Muse"
                val hint = if (briefing) "Say \u201cyep, next\u201d" else ""
                when (state.activity) {
                    Activity.LISTENING -> Words("Listening", join(subject, hint))
                    Activity.THINKING -> Words("Thinking", subject)
                    Activity.SPEAKING -> Words("Speaking", subject)
                    null -> Words("Talking to $who", join(about, hint).ifEmpty { "Press pause to stop" })
                }
            }
            Phase.PROBLEM -> Words("Couldn\u2019t start $who", error(state.detail))
            Phase.IDLE -> {
                val muse = who == "Muse"
                val title = if (!talked) "$subject stopped" else if (muse) "Muse call ended" else "$subject paused"
                Words(title, state.detail.ifEmpty { if (!talked) "Play to start" else if (muse) "Play to call again" else "Play to carry on" })
            }
        }
    }

    private fun join(a: String, b: String) = listOf(a, b).filter { it.isNotEmpty() }.joinToString(" \u00b7 ")

    /** What went wrong, always ending with what to do about it. */
    fun error(detail: String): String = when {
        detail.isEmpty() -> "Tap to try again"
        detail.contains("When parked") || detail.contains("while parked") -> detail
        detail.contains("isn't installed") -> "$detail. When parked, install it"
        detail.contains("helper was turned off") -> "$detail. When parked, turn it on in Kookaburra"
        detail.contains("phone call") -> "$detail. Try again after it"
        else -> "$detail. Tap to try again"
    }

    /** Which project [query] names, or -1. Each has several names; the longest one that was said wins. */
    fun match(query: String, projects: List<List<String>>): Int {
        val said = " ${plain(query)} "
        var best = -1
        var length = 0
        projects.forEachIndexed { i, names ->
            for (name in names.map(::plain)) {
                // Initials can arrive spelled out: "P M O".
                val heard = said.contains(" $name ") || (name.length in 2..4 && said.contains(" ${name.toList().joinToString(" ")} "))
                if (name.isNotEmpty() && heard && name.length > length) {
                    best = i
                    length = name.length
                }
            }
        }
        return best
    }

    private fun plain(s: String) = s.lowercase().replace("&", " and ").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
}
