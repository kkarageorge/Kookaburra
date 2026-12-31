package personal.cartalk.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Screens in the order and at the pace that Claude 1.261225 showed them on 31 December 2026, with made-up words. */
class TurnsTest {
    private var time = 100_000L
    private val turns = Turns { time }
    private val question = "Which way to the lighthouse is the quickest"
    private val reply = "The coast road is quickest. " + "It takes about an hour and has two places to stop. ".repeat(5)

    private fun text(s: String) = UiNode(s, role = "TextView", left = 50, top = 500, right = 900, bottom = 600)

    private fun message(s: String) =
        UiNode(clickable = true, state = "Sent just now", role = "View", left = 166, top = 840, right = 1197, bottom = 1080)
            .add(UiNode(s, role = "TextView", left = 200, top = 860, right = 1100, bottom = 1000))

    private fun screen(vararg more: UiNode, microphone: String = "On") = ClaudeScreen(
        listOf(
            UiNode(right = 1248, bottom = 1972).also { root ->
                root.add(UiNode("Ask Claude", role = "EditText", left = 239, top = 1143, right = 1009, bottom = 1296))
                root.add(UiNode(label = "Voice model: Any", clickable = true, left = 77, top = 1577, right = 370, bottom = 1717))
                root.add(
                    UiNode(label = "Microphone", clickable = true, state = microphone, left = 529, top = 1552, right = 720, bottom = 1743),
                )
                root.add(UiNode(label = "Stop voice chat", clickable = true, left = 1025, top = 1571, right = 1178, bottom = 1724))
                more.forEach(root::add)
            },
        ),
    )

    private fun look(vararg more: UiNode, after: Long = 350): Activity? {
        time += after
        return turns.look(screen(*more))
    }

    /** Says [words] a bit at a time. */
    private fun say(words: String, vararg around: UiNode) {
        for (n in 6..words.length step 6) look(*around, text(words.take(n)))
        look(*around, text(words))
    }

    private fun wait(ms: Long, vararg more: UiNode): Activity? {
        repeat((ms / 350).toInt()) { look(*more) }
        return look(*more)
    }

    @Test fun `a whole chat, listening, thinking, speaking and back`() {
        assertEquals(Activity.LISTENING, wait(5000, text("Hello")))
        say(question)
        assertEquals(Activity.LISTENING, look(text(question)))
        assertEquals(Activity.THINKING, look())
        assertEquals(Activity.THINKING, look(message(question)))
        assertEquals(Activity.THINKING, wait(12_000, message(question)))
        assertEquals(Activity.SPEAKING, look(message(question), text(reply)))
        assertEquals(Activity.SPEAKING, wait(10_000, message(question), text(reply)))
        assertEquals(Activity.LISTENING, wait(20_000, message(question), text(reply)))
        say("And the prettiest one", text(reply))
        assertEquals(Activity.THINKING, look(text(reply)))
    }

    @Test fun `the message and the reply arrive together`() {
        wait(5000)
        say(question)
        look()
        assertEquals(Activity.SPEAKING, look(message(question), text(reply)))
    }

    @Test fun `a reply typed in bit by bit is still Claude speaking`() {
        wait(5000)
        say(question)
        look(message(question))
        for (n in 60..reply.length step 60) assertEquals(Activity.SPEAKING, look(message(question), text(reply.take(n))))
        assertEquals(Activity.SPEAKING, wait(5000, message(question), text(reply)))
    }

    @Test fun `talking over Claude switches to listening`() {
        wait(5000)
        say(question)
        look(message(question))
        wait(4000, message(question), text(reply))
        look(message(question), text(reply), text("Stop"))
        assertEquals(Activity.LISTENING, look(message(question), text(reply), text("Stop, never mind")))
    }

    @Test fun `a pause for breath goes back to listening`() {
        wait(5000)
        say(question)
        assertEquals(Activity.THINKING, wait(2000, text(question)))
        assertEquals(Activity.LISTENING, look(text("$question if it rains")))
    }

    @Test fun `one word is enough of a question`() {
        wait(5000, text(reply))
        assertEquals(Activity.THINKING, look(text(reply), message("Yes")))
        assertEquals(Activity.SPEAKING, wait(1800, text(reply), message("Yes"), text("Yes, it is open until five.")))
    }

    @Test fun `the rest of an answer after looking something up`() {
        wait(5000)
        say(question)
        look(message(question))
        assertEquals(Activity.SPEAKING, wait(1800, message(question), text("Let me look.")))
        assertEquals(Activity.LISTENING, wait(8000, message(question), text("Let me look.")))
        assertEquals(Activity.SPEAKING, look(message(question), text("Let me look."), text(reply)))
    }

    @Test fun `older messages loading at the start say nothing about turns`() {
        look()
        assertEquals(Activity.LISTENING, look(message("An older question"), text(reply)))
        assertEquals(Activity.LISTENING, wait(6000, message("An older question"), text(reply)))
    }

    @Test fun `a muted microphone isn't listening, and no voice mode has no turns`() {
        assertNull(turns.look(screen(microphone = "Off")))
        assertNull(Turns { time }.look(ClaudeScreen()))
    }

    /** Your words in their bubble, before it says that they were sent. */
    private fun bubble(s: String) = UiNode(clickable = true, role = "View", left = 115, top = 600, right = 1248, bottom = 753)
        .add(UiNode(s, role = "TextView", left = 200, top = 620, right = 1100, bottom = 740))

    @Test fun `saying more after a pause isn't Claude speaking`() {
        wait(5000)
        say(question)
        assertEquals(Activity.THINKING, look(message(question)))
        assertEquals(Activity.THINKING, look(message(question), text("and")))
        assertEquals(Activity.LISTENING, look(message(question), text("and the prettiest")))
        assertEquals(Activity.THINKING, look(message(question), message("and the prettiest")))
        assertEquals(Activity.THINKING, wait(3000, message(question), message("and the prettiest"), bubble("Please")))
        assertEquals(Activity.THINKING, wait(9000, message(question), message("and the prettiest"), message("Please")))
        assertEquals(Activity.SPEAKING, look(message(question), message("and the prettiest"), message("Please"), text(reply)))
    }

    @Test fun `a message that is marked as sent a moment later`() {
        wait(5000)
        look(bubble("Hello there"))
        assertEquals(Activity.THINKING, look(message("Hello there")))
    }

    @Test fun `still thinking when the word for it has gone`() {
        wait(5000, message("Hi"))
        val word = text("Thinking\u2026")
        assertEquals(Activity.THINKING, look(message("Hi"), word))
        assertEquals(Activity.THINKING, wait(4000, message("Hi")))
        assertEquals(Activity.SPEAKING, look(message("Hi"), text(reply)))
    }

    @Test fun `Claude carries on while another app is on the screen`() {
        wait(5000)
        say(question)
        look(message(question))
        time += 350
        assertEquals(Activity.THINKING, turns.look(ClaudeScreen()))
        assertEquals(Activity.THINKING, wait(6000, message(question)))
        assertEquals(Activity.SPEAKING, look(message(question), text(reply)))
        assertEquals(Activity.SPEAKING, turns.look(ClaudeScreen()))
        time += 60_000
        assertEquals(Activity.LISTENING, turns.look(ClaudeScreen()))
    }

    @Test fun `a long reply that scrolls along is timed as a whole`() {
        wait(5000)
        say(question)
        look(message(question))
        val parts = (1..4).map { "Part $it. $reply" }
        val one = parts[0].count { it.isLetterOrDigit() } * 76L
        for (part in parts) assertEquals(Activity.SPEAKING, wait(5000, text(part)))
        assertEquals(Activity.SPEAKING, wait(one * 4 - 21_000, text(parts[3])))
        assertEquals(Activity.LISTENING, wait(5000, text(parts[3])))
    }
}
