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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import personal.cartalk.core.Talk.Phase

/** A made-up Muse app: its chat has a phone icon at the top right, and a call screen with a hang-up button. */
private class FakeMuse(private val scope: CoroutineScope) : MusePhone, Audio, Car {
    enum class Screen { CLOSED, CHAT, CALL }

    lateinit var talk: MuseTalk
    override var museInstalled = true
    override var helperOn = true
    override var locked = false
    var screen = Screen.CLOSED
    var hidden = false
    var callLabel = "Start voice call"
    var endLabel = "End call"
    var ignoredPresses = 0
    var callRuns = false
    var silent = false
    var inCar = true
    var calls = 0
    var hangUps = 0
    var freshOpens = 0
    var opens = 0
    var awake = false
    var otherMicrophone = false

    override fun museScreen(): MuseScreen {
        if (hidden || screen == Screen.CLOSED) return MuseScreen()
        val root = UiNode(right = 1080, bottom = 2400)
        root.add(UiNode(label = "Open menu", clickable = true, left = 20, top = 100, right = 120, bottom = 200, source = "menu"))
        root.add(UiNode("Call Muse", clickable = true, left = 54, top = 900, right = 900, bottom = 1000, source = "message"))
        if (screen == Screen.CHAT) {
            root.add(UiNode(clickable = true, left = 940, top = 100, right = 1060, bottom = 200, source = "call").add(UiNode(label = callLabel, left = 970, top = 130, right = 1030, bottom = 170)))
        } else {
            root.add(UiNode(label = "Mute", clickable = true, left = 200, top = 2100, right = 340, bottom = 2240, source = "mute"))
            root.add(UiNode(label = endLabel, clickable = true, left = 700, top = 2100, right = 840, bottom = 2240, source = "end"))
        }
        return MuseScreen(listOf(root))
    }

    override fun press(node: UiNode): Boolean {
        when (node.source) {
            "call" -> if (++calls > ignoredPresses) scope.launch { delay(900); callRuns = true; screen = Screen.CALL }
            "end" -> { hangUps++; callRuns = false; screen = Screen.CHAT }
            else -> throw AssertionError("pressed ${node.source}")
        }
        return true
    }

    override fun openMuse(fresh: Boolean): Boolean {
        opens++
        if (fresh) freshOpens++
        scope.launch {
            delay(300)
            hidden = false
            if (fresh && !callRuns) screen = Screen.CHAT
            talk.handedOff(true, "opened Muse")
        }
        return true
    }

    override fun keepAwake(on: Boolean) { awake = on }
    override val musicPlaying = false
    override val musicJustStarted = false
    override val promptPlaying = false
    override val callSound get() = false
    override val microphoneOpen get() = otherMicrophone || (callRuns && !silent)
    override var inPhoneCall = false
    override var onMusicStarted: () -> Unit = {}
    override fun claudeIsOn(on: Boolean) {}
    override fun interrupt() = true
    override fun connected() = inCar
    override fun connectedNow() = inCar
}

class MuseTalkTest {
    private class Scene(private val test: TestScope) {
        val muse = FakeMuse(test.backgroundScope)
        val log = mutableListOf<String>()
        val talk = MuseTalk(muse, muse, muse, test.backgroundScope, { test.currentTime }, { log += it }).also { muse.talk = it }
        val phase get() = talk.state.value.phase
        val detail get() = talk.state.value.detail
        fun pass(ms: Long) { test.advanceTimeBy(ms); test.runCurrent() }
    }

    private fun scene(what: Scene.() -> Unit) = runTest { Scene(this).what() }

    @Test fun `one tap opens Muse's first screen and starts one call`() = scene {
        talk.start(); pass(6000)
        assertEquals(Phase.TALKING, phase); assertEquals(1, muse.calls); assertEquals(1, muse.freshOpens); assertTrue(muse.awake)
        pass(60_000); assertEquals(Phase.TALKING, phase); assertEquals(1, muse.calls)
    }

    @Test fun `stop hangs up`() = scene {
        talk.start(); pass(6000); talk.stop(); pass(3000)
        assertEquals(Phase.IDLE, phase); assertEquals(1, muse.hangUps); assertFalse(muse.callRuns); assertFalse(muse.awake); assertEquals("", detail)
    }

    @Test fun `stop while the call is still starting doesn't leave it running`() = scene {
        talk.start(); while (muse.calls == 0) pass(100)
        talk.stop(); pass(9000)
        assertFalse(muse.callRuns); assertEquals(Phase.IDLE, phase)
    }

    @Test fun `hanging up on the phone ends it here too`() = scene {
        talk.start(); pass(6000); muse.callRuns = false; muse.screen = FakeMuse.Screen.CHAT; pass(6000)
        assertEquals(Phase.IDLE, phase); assertEquals(1, muse.calls)
    }

    @Test fun `a call carries on behind another app and can still be stopped`() = scene {
        talk.start(); pass(6000); muse.hidden = true; pass(60_000); assertEquals(Phase.TALKING, phase)
        talk.stop(); pass(5000)
        assertFalse(muse.callRuns); assertEquals(Phase.IDLE, phase)
    }

    @Test fun `leaving the car hangs up`() = scene {
        talk.start(); pass(6000); muse.inCar = false; pass(4000)
        assertFalse(muse.callRuns); assertEquals(Phase.IDLE, phase)
    }

    @Test fun `an ignored press is tried again`() = scene {
        muse.ignoredPresses = 1; talk.start(); pass(10_000)
        assertEquals(Phase.TALKING, phase); assertEquals(2, muse.calls)
    }

    @Test fun `a muted microphone during the call isn't the end of it`() = scene {
        talk.start(); pass(6000); muse.silent = true; pass(60_000)
        assertEquals(Phase.TALKING, phase)
    }

    @Test fun `a real phone call isn't the end of it`() = scene {
        talk.start(); pass(6000); muse.silent = true; muse.hidden = true; muse.inPhoneCall = true; pass(60_000)
        assertEquals(Phase.TALKING, phase)
    }

    @Test fun `an unknown button is never pressed, and the report has no private words`() = scene {
        muse.callLabel = "Zebra dentist Tuesday"; talk.start(); pass(25_000)
        assertEquals(Phase.PROBLEM, phase); assertEquals("Muse is open, but its call button wasn't found", detail); assertEquals(0, muse.calls)
        assertTrue(log.any { "(unknown, 3 words)" in it && "open menu" in it }); assertFalse(log.any { "ebra" in it })
    }

    @Test fun `a microphone that was already on doesn't count as the call`() = scene {
        muse.otherMicrophone = true; muse.ignoredPresses = 9; talk.start(); pass(40_000)
        assertEquals(Phase.IDLE, phase); assertEquals("Muse's call didn't start. Try it once while parked", detail)
    }

    @Test fun `says what is missing`() = scene {
        muse.museInstalled = false; talk.start(); assertEquals("The Muse app isn't installed", detail)
        muse.museInstalled = true; muse.helperOn = false; talk.start(); assertTrue("helper" in detail)
        muse.helperOn = true; muse.locked = true; talk.start(); assertTrue("unlock" in detail)
        assertEquals(0, muse.opens)
    }

    @Test fun `play doesn't call back by itself after a hang-up`() = scene {
        talk.start(); pass(6000); talk.stop(); pass(1500)
        assertFalse(talk.plainPlayAllowed); pass(3500); assertTrue(talk.plainPlayAllowed)
    }

    private fun topRight(label: String) = MuseScreen(listOf(UiNode(right = 1080, bottom = 2400).add(UiNode(label = label, clickable = true, left = 940, top = 100, right = 1060, bottom = 200))))

    @Test fun `likely names for the call button`() {
        for (name in listOf("Call", "Call Muse", "Voice call", "Start voice call", "Start a call with Muse", "Audio call", "Voice chat", "Start voice chat", "Voice mode", "Phone", "Call button"))
            assertNotNull(name, topRight(name).callButton)
        for (name in listOf("Video call", "Missed call", "End call", "Call history", "New chat", "Voice settings", "Call Mum"))
            assertNull(name, topRight(name).callButton)
    }

    @Test fun `a hang-up button can be as wide as the screen`() {
        val wide = UiNode(label = "End call", clickable = true, left = 20, top = 2200, right = 1060, bottom = 2300)
        assertTrue(MuseScreen(listOf(UiNode(right = 1080, bottom = 2400).add(wide))).inCall)
    }
}
