package personal.cartalk.core

import org.junit.Assert.assertEquals
import org.junit.Test
import personal.cartalk.core.Talk.Phase
import personal.cartalk.core.Talk.State

/** Made-up project names only. */
class CarWordsTest {
    private fun words(state: State, who: String = "Claude", subject: String = who, talked: Boolean = true, to: String? = null) =
        CarWords.of(state, who, subject, talked, to).let { "${it.title} / ${it.subtitle}" }

    @Test fun `the status is the big word`() {
        assertEquals("Listening / Claude", words(State(Phase.TALKING, activity = Activity.LISTENING)))
        assertEquals("Thinking / Garden", words(State(Phase.TALKING, activity = Activity.THINKING), subject = "Garden"))
        assertEquals("Speaking / Briefing", words(State(Phase.TALKING, activity = Activity.SPEAKING, briefing = true), subject = "Briefing"))
        assertEquals("Listening / Briefing \u00b7 Say \u201cyep, next\u201d", words(State(Phase.TALKING, activity = Activity.LISTENING, briefing = true), subject = "Briefing"))
        assertEquals("Talking to Claude / Press pause to stop", words(State(Phase.TALKING)))
        assertEquals("Talking to Muse / Press pause to stop", words(State(Phase.TALKING), "Muse"))
        assertEquals("Talking to Claude / Garden", words(State(Phase.TALKING), subject = "Garden"))
    }

    @Test fun `a paused chat says that play carries it on`() {
        assertEquals("Briefing paused / Play to carry on", words(State(Phase.IDLE), subject = "Briefing"))
        assertEquals("Claude paused / Claude may still be listening", words(State(Phase.IDLE, "Claude may still be listening")))
        assertEquals("Muse call ended / Play to call again", words(State(Phase.IDLE), "Muse"))
        assertEquals("Briefing stopped / Play to start", words(State(Phase.IDLE), subject = "Briefing", talked = false))
    }

    @Test fun `switching says where to`() {
        assertEquals("Switching to Muse / One moment", words(State(Phase.STOPPING), to = "Muse"))
        assertEquals("Stopping / Claude", words(State(Phase.STOPPING)))
        assertEquals("Opening Claude / Garden", words(State(Phase.STARTING), subject = "Garden"))
    }

    @Test fun `every error ends with what to do`() {
        assertEquals("When parked, turn on the helper in Kookaburra", CarWords.error("When parked, turn on the helper in Kookaburra"))
        assertEquals("Android wouldn't open Claude. Tap to try again", CarWords.error("Android wouldn't open Claude"))
        assertEquals("The Muse app isn't installed. When parked, install it", CarWords.error("The Muse app isn't installed"))
    }

    @Test fun `a project can be asked for by either name`() {
        val projects = listOf(listOf("Big Garden Plan", "BGP"), listOf("Cats & Dogs", "Cats"), listOf("Garden", "Garden"))
        assertEquals(0, CarWords.match("play big garden plan", projects))
        assertEquals(0, CarWords.match("B G P", projects))
        assertEquals(1, CarWords.match("Cats and dogs", projects))
        assertEquals(1, CarWords.match("play cats on kookaburra", projects))
        assertEquals(2, CarWords.match("garden", projects))
        assertEquals(-1, CarWords.match("catsuit", projects))
        assertEquals(-1, CarWords.match("", projects))
    }
}
