package personal.cartalk

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import io.github.kkarageorge.kookaburra.CarDay
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import personal.cartalk.core.Ask
import personal.cartalk.core.Project
import personal.cartalk.core.Talk.Phase
import personal.cartalk.core.WatchWords

/**
 * What the watch (android/wear) may ask for: start or stop a conversation, the list of projects, or a written message.
 * Claude runs on the phone, and the sound is the phone's or its earbuds'. Main thread only.
 */
object WatchLink {
    /** With a project's id, or [NEW] for a new chat, or nothing for the project the watch opens by itself. */
    const val START = "/talk/start"
    const val STOP = "/talk/stop"
    const val ASK = "/talk/ask"
    const val PROJECTS = "/talk/projects"

    /** A project as for [START] on the first line, then the message. */
    const val SAY = "/talk/say"
    const val FORGET = "/talk/forget"

    // the answers
    const val STATE = "/talk/state"
    const val LIST = "/talk/list"
    const val REPLY = "/talk/reply"
    const val NEW = "new"

    private val scope = MainScope()
    private var telling: Job? = null
    private var replying: Job? = null

    fun asked(context: Context, path: String, data: String, tell: (path: String, words: String) -> Unit) {
        val app = context.app
        val museOn = app.muse.state.value.phase.let { it != Phase.IDLE && it != Phase.PROBLEM }
        when (path) {
            START -> {
                Report.add("Watch: start")
                if (museOn) return tell(STATE, WatchWords.museOn)
                if (gone(app, data)) return tell(STATE, WatchWords.projectGone)
                app.talk.start(fresh = true, project(app, data)) // does nothing if a conversation is already running
            }
            STOP -> {
                Report.add("Watch: stop")
                app.talk.stop()
            }
            ASK -> {}
            PROJECTS -> return tell(LIST, list(context))
            SAY -> {
                val to = data.substringBefore('\n')
                val trouble = when {
                    museOn -> "Muse is on a call. End it first"
                    app.talk.state.value.phase.let { it != Phase.IDLE && it != Phase.PROBLEM } -> "You're talking to Claude. Stop that first"
                    app.ask.busy -> "Claude is still on your last message"
                    gone(app, to) -> "That project isn't pinned any more"
                    else -> null
                }
                if (trouble != null) return tell(REPLY, WatchWords.of(Ask.State(Ask.Step.PROBLEM, trouble)))
                app.ask.start(data.substringAfter('\n', ""), project(app, to))
                replying?.cancel()
                replying = scope.launch {
                    app.ask.state
                        .transformWhile {
                            emit(it)
                            it.busy
                        }
                        .collect { tell(REPLY, WatchWords.of(it)) }
                }
                return
            }
            FORGET -> return app.ask.stop()
            else -> return
        }
        // Tell the watch every change until the conversation is over. Later ones, started in the car, are not its business.
        telling?.cancel()
        telling = scope.launch {
            app.talk.state
                .transformWhile {
                    emit(it)
                    it.busy || it.phase == Phase.STOPPING
                }
                .map { state -> WatchWords.of(state, state.project?.let { ClaudePins.label(context, it) }) }
                .distinctUntilChanged()
                .collect { tell(STATE, it) }
        }
    }

    private fun project(app: ClaudeApp, id: String): Project? = when (id) {
        "" -> Project.onWatch(app.options.pinned, app.options.watch)
        NEW -> null
        else -> app.options.pinned.find { it.id == id }
    }

    private fun gone(app: ClaudeApp, id: String) = id.isNotEmpty() && id != NEW && project(app, id) == null

    /** One per line, the id and the short name: what the watch opens by itself, the others as in the car, a new chat. */
    private fun list(context: Context): String {
        val app = context.app
        val first = Project.onWatch(app.options.pinned, app.options.watch)
        val off = CarDay.off(context)
        val others = app.options.pinned.filter { it.id != first?.id && !(off && ClaudePins.isWork(context, it)) }
        return (listOfNotNull(first) + others).map { it.id + " " + ClaudePins.label(context, it) }
            .let { if (first == null) listOf("$NEW New chat") + it else it + "$NEW New chat" }
            .joinToString("\n")
    }
}

/** Google Play services hands over messages from KK's own watch: only from this app, signed with the same key. */
class WatchService : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        val context = applicationContext
        val watch = event.sourceNodeId
        val path = event.path
        val data = String(event.data ?: ByteArray(0))
        Handler(Looper.getMainLooper()).post {
            WatchLink.asked(context, path, data) { answer, words ->
                Wearable.getMessageClient(context).sendMessage(watch, answer, words.toByteArray())
                    .addOnFailureListener { Report.add("Watch: couldn't answer: ${it.javaClass.simpleName}") }
            }
        }
    }
}
