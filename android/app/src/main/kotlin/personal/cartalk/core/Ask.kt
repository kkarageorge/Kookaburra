package personal.cartalk.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * One written message to Claude, asked for from the watch: opens the project (or a new chat), types the words, sends
 * them, and reads the reply off Claude's screen. No voice mode and no sound. Never run it while a [Talk] is busy.
 *
 * Call it from one thread only, the one [scope] runs on. The message and the reply are never logged.
 */
class Ask(
    private val phone: Phone,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val log: (String) -> Unit,
) {
    enum class Step { IDLE, SENDING, WAITING, READING, DONE, PROBLEM }

    /** [text] is the reply so far, or what went wrong. */
    data class State(val step: Step, val text: String = "") {
        val busy get() = step == Step.SENDING || step == Step.WAITING || step == Step.READING
    }

    private val _state = MutableStateFlow(State(Step.IDLE))
    val state: StateFlow<State> = _state.asStateFlow()
    val busy get() = state.value.busy
    private var job: Job? = null
    private var openedAt: Long? = null

    fun start(words: String, project: Project?) {
        val message = words.trim()
        if (busy || message.isEmpty()) return
        log("Message from the watch, " + if (project != null) "pinned project" else "new chat")
        val trouble = when {
            !phone.claudeInstalled -> "The Claude app isn't installed"
            !phone.helperOn -> "Turn on the helper in Kookaburra"
            phone.locked -> LOCKED
            else -> null
        }
        if (trouble != null) return problem(trouble)
        openedAt = null
        _state.value = State(Step.SENDING)
        phone.keepAwake(true)
        if (!phone.open(if (project != null) Opening.PROJECT else Opening.NEW_CHAT, project)) return problem("Android wouldn't open Claude")
        job?.cancel()
        job = scope.launch { run(message, project) }
    }

    /** Stops following. A message that was already sent stays sent. */
    fun stop() {
        if (!busy) return
        log("Stopped following the message")
        end(State(Step.IDLE))
    }

    fun handedOff(ok: Boolean, why: String) {
        log("Hand-off: $why")
        if (state.value.step != Step.SENDING) return
        if (ok) openedAt = now() else problem(if (why.startsWith("When parked, unlock")) LOCKED else why)
    }

    private suspend fun run(message: String, project: Project?) {
        val startedAt = now()
        var typed = false
        var old: String? = null
        while (true) {
            delay(TICK)
            if (!phone.helperOn) return problem("The helper was turned off")
            if (now() - startedAt > GIVE_UP_AFTER) {
                log("Gave up sending, typed: $typed. Buttons:\n" + phone.claudeScreen().describeButtons())
                return problem(if (typed) "It's typed in Claude on your phone, but not sent" else "Couldn't find the place to type in Claude")
            }
            if (openedAt?.let { now() - it > LET_CHAT_LOAD } != true) continue
            val screen = phone.claudeScreen()
            val page = when {
                project == null -> if (typed) screen else screen.newChat
                project.threaded -> screen.threadedProjectPage(project.name)
                else -> screen.projectPage(project.name)
            } ?: continue
            if (!typed) {
                val box = page.messageBox ?: continue
                // Typing replaces what is in the box, so never over something that is waiting there.
                if (page.sendButton != null) return problem("There's an unsent message in Claude. Send or clear it on your phone first")
                old = page.reply(message)?.text
                typed = phone.type(box, message)
                if (typed) log("Typed the message")
                continue
            }
            val send = page.sendButton ?: continue
            if (phone.press(send)) break
        }
        log("Sent the message")
        _state.value = State(Step.WAITING)
        read(message, old)
    }

    private suspend fun read(message: String, old: String?) {
        val sentAt = now()
        var last = ""
        var changedAt = sentAt
        while (true) {
            delay(READ_TICK)
            val reply = phone.claudeScreen().reply(message, seen = last.isNotEmpty())
            // The same words may have been sent before. Their old reply isn't this one's.
            val text = reply?.text?.takeIf { it != old || now() - sentAt > OLD_COUNTS_AFTER }.orEmpty()
            if (text.isNotEmpty() && text != last) {
                last = text
                changedAt = now()
                _state.value = State(Step.READING, text)
            }
            val still = now() - changedAt
            if (last.isNotEmpty() && (still > STEADY || (reply?.finished == true && still > SETTLED))) {
                log("The reply is in")
                return end(State(Step.DONE, last))
            }
            if (now() - sentAt > LONGEST) {
                log("No end to the reply. Buttons:\n" + phone.claudeScreen().describeButtons())
                return end(State(Step.DONE, last.ifEmpty { "Sent. Claude hasn't answered yet, so look on your phone later" }))
            }
        }
    }

    private fun problem(what: String) {
        log("Problem: $what")
        end(State(Step.PROBLEM, what))
    }

    private fun end(state: State) {
        phone.keepAwake(false)
        _state.value = state
        job?.cancel()
    }

    private companion object {
        const val TICK = 350L
        const val READ_TICK = 700L
        const val LET_CHAT_LOAD = 1800L
        const val GIVE_UP_AFTER = 24000L
        const val SETTLED = 1500L

        /** Without a sign that the reply is finished: it hasn't changed for this long. */
        const val STEADY = 8000L
        const val OLD_COUNTS_AFTER = 30000L
        const val LONGEST = 180000L
        const val LOCKED = "Unlock your phone, then try again"
    }
}
