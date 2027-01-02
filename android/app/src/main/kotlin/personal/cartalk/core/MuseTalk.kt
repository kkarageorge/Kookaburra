package personal.cartalk.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import personal.cartalk.core.Talk.Phase
import personal.cartalk.core.Talk.State

/** The phone and the Muse app on it. */
interface MusePhone {
    val museInstalled: Boolean
    val helperOn: Boolean
    val locked: Boolean
    fun museScreen(): MuseScreen
    fun press(node: UiNode): Boolean

    /** Brings Muse up: on its first screen if [fresh], otherwise as it was left. [MuseTalk.handedOff] says how it went. */
    fun openMuse(fresh: Boolean): Boolean
    fun keepAwake(on: Boolean)
}

/**
 * One voice call with the Muse app: opens Muse's chat, presses its phone icon, and hangs up. Simpler than [Talk],
 * because a call has no paused state to bring back. Never run it while a [Talk] is busy: both use the microphone.
 *
 * Call it from one thread only, the one [scope] runs on.
 */
class MuseTalk(
    private val phone: MusePhone,
    private val audio: Audio,
    private val car: Car,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val log: (String) -> Unit,
) {
    private val _state = MutableStateFlow(State(Phase.IDLE))
    val state: StateFlow<State> = _state.asStateFlow()
    val busy get() = state.value.busy
    private val phase get() = state.value.phase
    private var job: Job? = null
    private var call: Call? = null
    private var noPlainPlayUntil = Long.MIN_VALUE

    /** The car may send "play" by itself just after audio changes hands. That must not call Muse straight back. */
    val plainPlayAllowed get() = !busy && phase != Phase.STOPPING && now() >= noPlainPlayUntil

    private inner class Call {
        val startedAt = now()
        var openedAt: Long? = null
        var pressedAt: Long? = null

        /** The call has been heard, so from then on silence means it's over. */
        var heard = false
        private var inCar = car.connectedNow()
        private var soundBefore = audio.callSound
        private var microphoneBefore = audio.microphoneOpen

        /** Audio is anonymous, so what was already on before doesn't count. */
        fun alive(): Boolean {
            val sound = audio.callSound
            val microphone = audio.microphoneOpen
            soundBefore = soundBefore && sound
            microphoneBefore = microphoneBefore && microphone
            return ((sound && !soundBefore) || (microphone && !microphoneBefore)).also { if (it && pressedAt != null) heard = true }
        }

        fun disconnected(): Boolean {
            val connected = car.connected()
            if (connected) inCar = true
            return inCar && !connected
        }
    }

    fun start() {
        if (busy || phase == Phase.STOPPING) return
        log("Start, Muse")
        val trouble = when {
            !phone.museInstalled -> "The Muse app isn't installed"
            !phone.helperOn -> "When parked, turn on the helper in Kookaburra"
            phone.locked -> "When parked, unlock your phone, then try again"
            audio.inPhoneCall -> "You're on a phone call"
            else -> null
        }
        if (trouble != null) return problem(trouble)
        val call = Call().also { this.call = it }
        set(Phase.STARTING, "Opening Muse")
        phone.keepAwake(true)
        if (!phone.openMuse(fresh = true)) return problem(CANT_OPEN)
        replaceJob {
            if (begin(call)) {
                set(Phase.TALKING)
                follow(call)
            }
        }
    }

    fun stop() {
        if (!busy) return
        log("Stop Muse")
        close("")
    }

    fun handedOff(ok: Boolean, why: String) {
        log("Hand-off: $why")
        if (phase != Phase.STARTING) return
        if (ok) call?.openedAt = now() else problem(why)
    }

    fun helperChanged() {
        if (!phone.helperOn && busy) problem("The helper was turned off")
    }

    private suspend fun begin(call: Call): Boolean {
        var attempts = 0
        while (true) {
            delay(TICK)
            if (call.disconnected()) {
                close("")
                return false
            }
            val screen = phone.museScreen()
            val alive = call.alive()
            val openFor = call.openedAt?.let { now() - it }
            if (openFor != null && (screen.inCall || (alive && call.pressedAt != null))) {
                log("Muse's call is open, microphone ${if (audio.microphoneOpen) "open" else "closed"}")
                return true
            }
            if (now() - call.startedAt >= GIVE_UP_AFTER) {
                log("Gave up calling Muse. Buttons:\n" + screen.describe())
                if (call.pressedAt != null) close("Muse's call didn't start. Try it once while parked")
                else problem(if (screen.isEmpty) CANT_OPEN else "Muse is open, but its call button wasn't found")
                return false
            }
            if (openFor == null || openFor <= LET_CHAT_LOAD || attempts >= 3) continue
            if (call.pressedAt?.let { now() - it < RETRY_AFTER } == true) continue
            val button = screen.callButton ?: continue
            attempts++
            if (phone.press(button)) {
                call.pressedAt = now()
                log("Pressed Muse's call button (attempt $attempts)")
            }
        }
    }

    private suspend fun follow(call: Call) {
        var lastOpen = now()
        var described = false
        while (true) {
            delay(TICK)
            if (call.disconnected()) {
                log("The car disconnected, hanging up on Muse")
                return close("")
            }
            val screen = phone.museScreen()
            // A real phone call puts Muse on hold. It isn't over.
            if (call.alive() || screen.inCall || audio.inPhoneCall) lastOpen = now()
            val known = call.heard || screen.callButton != null
            if (now() - lastOpen > if (known) GONE_AFTER else QUIET_END) {
                log("Muse's call is over")
                return finished("")
            }
            if (!described && !screen.isEmpty && now() - call.startedAt > 6000) {
                described = true
                log("Muse's call screen:\n" + screen.describe())
            }
            if (now() - call.startedAt > MAX_LENGTH) return close("")
        }
    }

    private fun close(detail: String) {
        val call = call ?: return
        set(Phase.STOPPING, "Stopping Muse")
        replaceJob { hangUp(call, detail) }
    }

    private suspend fun hangUp(call: Call, detail: String) {
        val since = now()
        var presses = 0
        var quiet = 0
        var broughtForward = false
        var reopened = false
        while (true) {
            val screen = phone.museScreen()
            val alive = call.alive()
            // A press can still turn into a call a few seconds later.
            val pending = !call.heard && call.pressedAt?.let { now() - it < RETRY_AFTER } == true
            val unsure = screen.isEmpty && call.pressedAt != null && !call.heard && !broughtForward
            quiet = if (!alive && !screen.inCall && !pending && !unsure) quiet + 1 else 0
            if (quiet >= 2) return finished(detail)
            if (!phone.helperOn || now() - since > CLOSE_TIMEOUT) {
                log("Couldn't hang up on Muse. Buttons:\n" + screen.describe())
                log("Taking the audio instead: " + audio.interrupt())
                return finished("Muse may still be listening")
            }
            val end = if (alive) screen.endButton else screen.hangUpButton
            var wait = 300L
            when {
                end != null && presses < 4 -> {
                    presses++
                    log("Pressed Muse's hang-up button: ${phone.press(end)}")
                    wait = 700
                }
                (alive || unsure) && screen.isEmpty && !broughtForward -> {
                    log("Muse isn't on the phone's screen, bringing it up to hang up")
                    broughtForward = true
                    phone.openMuse(fresh = false)
                    wait = 1000
                }
                alive && !reopened && now() - since > 5000 -> {
                    log("No hang-up button recognised, opening Muse afresh. Buttons:\n" + screen.describe())
                    reopened = true
                    phone.openMuse(fresh = true)
                    wait = 1000
                }
            }
            delay(wait)
        }
    }

    private fun finished(detail: String) {
        noPlainPlayUntil = now() + 2500
        phone.keepAwake(false)
        set(Phase.IDLE, detail)
    }

    private fun problem(what: String) {
        log("Problem: $what")
        job?.cancel()
        phone.keepAwake(false)
        set(Phase.PROBLEM, what)
    }

    private fun replaceJob(block: suspend () -> Unit) {
        job?.cancel()
        job = scope.launch { block() }
    }

    private fun set(phase: Phase, detail: String = "") {
        _state.value = State(phase, detail)
    }

    private companion object {
        const val TICK = 350L

        /** Muse may first show whatever it had open. */
        const val LET_CHAT_LOAD = 1200L
        const val RETRY_AFTER = 4000L
        const val GIVE_UP_AFTER = 20000L
        const val GONE_AFTER = 4000L
        const val QUIET_END = 25000L
        const val CLOSE_TIMEOUT = 12000L
        const val MAX_LENGTH = 2 * 60 * 60 * 1000L
        const val CANT_OPEN = "Android wouldn't open Muse"
    }
}
