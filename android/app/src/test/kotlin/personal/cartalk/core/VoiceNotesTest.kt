package personal.cartalk.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceNotesTest {
    private val lines = mutableListOf<String>()
    private var time = 10_000L
    private val notes = VoiceNotes({ time }, { lines += it })

    /** Voice mode as Claude 1.261225 names it: only a microphone and a stop button. */
    private fun screen(vararg more: UiNode) = ClaudeScreen(
        listOf(
            UiNode(right = 1248, bottom = 1972).also { root ->
                root.add(UiNode(label = "Microphone", clickable = true, left = 529, top = 1367, right = 720, bottom = 1558))
                root.add(UiNode(label = "Stop", clickable = true, left = 1025, top = 1622, right = 1178, bottom = 1775))
                more.forEach(root::add)
            },
        ),
    )

    private fun text(s: String = "", state: String = "") =
        UiNode(s, state = state, role = "TextView", left = 50, top = 500, right = 900, bottom = 600)

    @Test fun `nothing that is said gets written down`() {
        notes.look(screen(text("Pick up Alex at 5"), text("Your bank balance is low"), text("Lunch"), text("x".repeat(300))))
        time += 2000
        notes.look(screen(text("Pick up Alex at 5 and then drive home")))
        val all = lines.joinToString("\n")
        for (word in listOf("Pick", "Alex", "bank", "Lunch", "xxx", "home", "5 ")) assertFalse(all, "text \"$word" in all)
        for (word in listOf("alex", "bank", "lunch", "xxx", "home")) assertFalse(all, word in all.lowercase())
        assertTrue(all, "(long)" in all)
    }

    @Test fun `a status is written down once, when it comes and when it goes`() {
        notes.look(screen())
        lines.clear()
        repeat(3) { notes.look(screen(text("Thinking\u2026"))) }
        assertEquals(1, lines.count { "+ TextView text \"thinking\"" in it })
        notes.look(screen())
        assertEquals(1, lines.count { "- TextView text \"thinking\"" in it })
    }

    @Test fun `the notes stop before they fill the report`() {
        repeat(1000) {
            time += 1000
            notes.look(if (it % 2 == 0) screen(text("Thinking")) else screen())
        }
        assertEquals(VoiceNotes.MAX, lines.size)
    }

    @Test fun `a status counts on a screen that names only its microphone and stop button`() {
        assertSame(Activity.THINKING, screen(text("Thinking\u2026")).activity)
        assertSame(Activity.LISTENING, screen(text(state = "Listening")).activity)
        assertFalse(screen().voiceOpen)
    }

    @Test fun `a word you say isn't written down, even if it is a control's name`() {
        notes.look(screen(text("Stop"), text("Go ahead"), text("Yes, play")))
        for (word in listOf("ahead", "play", "text \"stop")) assertFalse(word, lines.any { word in it })
        assertTrue(lines.any { "label \"stop\"" in it })
    }
}
