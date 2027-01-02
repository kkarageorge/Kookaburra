package personal.cartalk.core

import org.junit.Assert.assertEquals
import org.junit.Test
import personal.cartalk.core.Talk.Phase
import personal.cartalk.core.Talk.State

class WatchWordsTest {
    private fun words(state: State) = WatchWords.of(state).split("\n")

    @Test
    fun saysWhenToTalk() {
        assertEquals(listOf("TALKING", "Talk now", "Tap to stop"), words(State(Phase.TALKING)))
        assertEquals("Speaking", words(State(Phase.TALKING, activity = Activity.SPEAKING))[1])
    }

    @Test
    fun saysWhichProjectIsOpening() {
        assertEquals(listOf("STARTING", "Opening Claude", "On your phone"), words(State(Phase.STARTING)))
        assertEquals("PMO", WatchWords.of(State(Phase.STARTING), "PMO").split("\n")[2])
    }

    @Test
    fun errorsDoNotMentionParking() {
        assertEquals("Unlock your phone, then try again", words(State(Phase.PROBLEM, "When parked, unlock your phone, then try again"))[2])
        assertEquals("The Claude app isn't installed. Install it", words(State(Phase.PROBLEM, "The Claude app isn't installed"))[2])
    }

    @Test
    fun alwaysThreeLines() {
        for (phase in Phase.entries) assertEquals(3, words(State(phase, "one\ntwo")).size)
        assertEquals(3, WatchWords.museOn.split("\n").size)
    }

    @Test
    fun aWarningAfterStoppingIsKept() {
        assertEquals("Claude may still be listening", words(State(Phase.IDLE, "Claude may still be listening"))[2])
        assertEquals("Tap to talk", words(State(Phase.IDLE))[2])
    }
}
