@file:OptIn(ExperimentalCoroutinesApi::class)

package personal.cartalk.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import personal.cartalk.core.Ask.Step

/** A made-up Claude with one project's chat: what is in it, a message box, and a Send button once something is typed. */
private class FakeChat(private val scope: CoroutineScope) : Phone {
    lateinit var ask: Ask
    override var claudeInstalled = true
    override val claudeIsAssistant = false
    override var helperOn = true
    override var locked = false
    override val screenOn = true
    var title = "Boat plans"
    var chat = mutableListOf<Pair<String, Boolean>>() // the text, and whether it ends a complete reply
    var box = ""
    var sent = mutableListOf<String>()
    var open = false
    var awake = false

    /** The message itself has scrolled off the top. */
    var scrolled = false
    var answer: suspend FakeChat.(String) -> Unit = { delay(3000); chat += "Hello back" to true }

    override fun claudeScreen(): ClaudeScreen {
        if (!open) return ClaudeScreen()
        val root = UiNode(right = 1080, bottom = 2400)
        root.add(UiNode(title, left = 300, top = 200, right = 600, bottom = 280))
        root.add(UiNode(label = "Open overview", clickable = true, left = 900, top = 200, right = 1040, bottom = 280))
        var y = 500
        for ((text, complete) in chat.drop(if (scrolled) sent.size else 0)) {
            root.add(UiNode().add(UiNode(text, left = 54, top = y, right = 1000, bottom = y + 60)))
            y += 80
            if (complete) root.add(UiNode(label = "Copy message", clickable = true, left = 54, top = y, right = 120, bottom = y + 40))
            y += 60
        }
        root.add(UiNode(box, editable = true, left = 200, top = 2200, right = 880, bottom = 2320, source = "box"))
        if (box.isNotEmpty()) root.add(UiNode(label = "Send message", clickable = true, left = 900, top = 2200, right = 1020, bottom = 2320, source = "send"))
        return ClaudeScreen(listOf(root))
    }

    override fun press(node: UiNode): Boolean {
        check(node.source == "send")
        sent += box
        chat += box to false
        val said = box
        box = ""
        scope.launch { answer(said) }
        return true
    }

    override fun type(node: UiNode, text: String): Boolean { check(node.source == "box"); box = text; return true }
    override fun touch(node: UiNode) = throw AssertionError("touched")
    override fun goBack() = throw AssertionError("went back")
    override fun keepAwake(on: Boolean) { awake = on }
    override fun open(how: Opening, project: Project?): Boolean {
        scope.launch { delay(300); open = true; ask.handedOff(true, "opened") }
        return true
    }
}

class AskTest {
    private val boat = Project("chan_Boat", "Boat plans")

    private fun chat(scenario: suspend TestScope.(FakeChat, Ask) -> Unit) = runTest {
        val phone = FakeChat(backgroundScope)
        val ask = Ask(phone, backgroundScope, { 1_000_000 + currentTime }, {}).also { phone.ask = it }
        scenario(phone, ask)
    }

    private fun TestScope.pass(ms: Long) { advanceTimeBy(ms); runCurrent() }

    @Test
    fun sendsOnceAndReadsTheReply() = chat { phone, ask ->
        phone.chat += "An older answer" to true
        ask.start("  hello ", boat)
        pass(4000)
        assertEquals(listOf("hello"), phone.sent)
        assertEquals(Step.WAITING, ask.state.value.step)
        assertTrue(phone.awake)
        pass(6000)
        assertEquals(Ask.State(Step.DONE, "Hello back"), ask.state.value)
        assertFalse(phone.awake)
        pass(60000)
        assertEquals(1, phone.sent.size)
    }

    @Test
    fun aStatusIsNotAReplyAndALongOneIsFollowed() = chat { phone, ask ->
        phone.answer = {
            chat += "Thinking\u2026" to false
            delay(4000); chat[chat.lastIndex] = "First part" to false
            delay(4000); chat += "Second part" to true
        }
        ask.start("hello", boat)
        pass(5500)
        assertEquals(Step.WAITING, ask.state.value.step)
        pass(3500)
        assertEquals(Ask.State(Step.READING, "First part"), ask.state.value)
        pass(7000)
        assertEquals(Ask.State(Step.DONE, "First part\nSecond part"), ask.state.value)
    }

    @Test
    fun theSameWordsAsBeforeDoNotBringBackTheOldReply() = chat { phone, ask ->
        phone.chat += "hello" to false
        phone.chat += "Old answer" to true
        phone.answer = { delay(5000); chat += "New answer" to true }
        ask.start("hello", boat)
        pass(6000)
        assertEquals(Step.WAITING, ask.state.value.step)
        pass(8000)
        assertEquals("New answer", ask.state.value.text)
    }

    @Test
    fun neverTypesOverSomethingThatWasWaiting() = chat { phone, ask ->
        phone.box = "a draft"
        ask.start("hello", boat)
        pass(5000)
        assertEquals(Step.PROBLEM, ask.state.value.step)
        assertEquals("a draft", phone.box)
        assertTrue(phone.sent.isEmpty())
    }

    @Test
    fun neverSendsIntoAnotherProject() = chat { phone, ask ->
        phone.title = "Garden"
        ask.start("hello", boat)
        pass(30000)
        assertEquals(Step.PROBLEM, ask.state.value.step)
        assertEquals("", phone.box)
        assertTrue(phone.sent.isEmpty())
        assertFalse(phone.awake)
    }

    @Test
    fun saysWhatIsWrongBeforeOpeningAnything() = chat { phone, ask ->
        phone.locked = true
        ask.start("hello", boat)
        assertEquals("Unlock your phone, then try again", ask.state.value.text)
        phone.locked = false
        phone.helperOn = false
        ask.start("hello", boat)
        assertEquals(Step.PROBLEM, ask.state.value.step)
        pass(1000)
        assertFalse(phone.open)
    }

    @Test
    fun noAnswerEndsInTheEnd() = chat { phone, ask ->
        phone.answer = {}
        ask.start("hello", boat)
        pass(200000)
        assertEquals(Step.DONE, ask.state.value.step)
        assertTrue(ask.state.value.text.startsWith("Sent."))
    }

    @Test
    fun theWatchGetsTheStepThenTheReply() {
        assertEquals("DONE\none\ntwo", WatchWords.of(Ask.State(Step.DONE, "one\ntwo")))
        assertTrue(WatchWords.of(Ask.State(Step.DONE, "x".repeat(20000))).length < 7000)
    }
}
