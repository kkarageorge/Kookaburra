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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import personal.cartalk.core.Project
import personal.cartalk.core.Talk.Phase
import personal.cartalk.core.WatchWords

/**
 * The watch (android/wear) only asks: start, stop, what is going on, or which projects there are. Claude runs on the
 * phone, and the sound is the phone's or its earbuds'. Main thread only.
 */
object WatchLink {
    /** With a project's id, [NEW] or [CURRENT], or nothing for the project the watch opens by itself. */
    const val START = "/talk/start"
    const val STOP = "/talk/stop"
    const val ASK = "/talk/ask"
    const val PROJECTS = "/talk/projects"

    // the answers
    const val STATE = "/talk/state"
    const val LIST = "/talk/list"

    const val NEW = "new"
    const val CURRENT = "current"

    private val scope = MainScope()
    private var job: Job? = null

    fun asked(context: Context, path: String, id: String, tell: (path: String, words: String) -> Unit) {
        val app = context.app
        val talk = app.talk
        var switchTo: String? = null
        when (path) {
            START -> {
                Report.add("Watch: start")
                if (app.muse.state.value.phase.let { it != Phase.IDLE && it != Phase.PROBLEM }) return tell(STATE, WatchWords.museOn)
                if (id !in listOf("", NEW, CURRENT) && project(app, id) == null) return tell(STATE, WatchWords.projectGone)
                val running = talk.busy || talk.state.value.phase == Phase.STOPPING
                // The plain push shows what is running. Picking something says to leave that and go there.
                if (!running) start(app, id) else if (id.isNotEmpty()) switchTo = id
            }
            STOP -> {
                Report.add("Watch: stop")
                talk.stop()
            }
            ASK -> {}
            PROJECTS -> return tell(LIST, list(context))
            else -> return
        }
        // Tell the watch every change until the conversation is over. Later ones, started in the car, are not its business.
        job?.cancel()
        job = scope.launch {
            switchTo?.let { to ->
                tell(STATE, WatchWords.switching(label(context, to)))
                talk.stop()
                talk.state.first { !it.busy && it.phase != Phase.STOPPING }
                start(app, to)
            }
            talk.state
                .transformWhile {
                    emit(it)
                    it.busy || it.phase == Phase.STOPPING
                }
                .map { state -> WatchWords.of(state, state.project?.let { ClaudePins.label(context, it) }) }
                .distinctUntilChanged()
                .collect { tell(STATE, it) }
        }
    }

    private fun start(app: ClaudeApp, id: String) = app.talk.start(fresh = id != CURRENT, project(app, id))

    private fun project(app: ClaudeApp, id: String): Project? =
        if (id.isEmpty()) Project.onWatch(app.options.pinned, app.options.watch) else app.options.pinned.find { it.id == id }

    private fun label(context: Context, id: String) = when (id) {
        NEW -> "New chat"
        CURRENT -> "Last chat"
        else -> project(context.app, id)?.let { ClaudePins.label(context, it) }.orEmpty()
    }

    /** One per line, the id and the short name. First what a push opens, then the others as the car shows them. */
    private fun list(context: Context): String {
        val app = context.app
        val first = project(app, "")
        val off = CarDay.off(context)
        val others = app.options.pinned.filter { it.id != first?.id && !(off && ClaudePins.isWork(context, it)) }
        val projects = (listOfNotNull(first) + others).map { it.id + " " + ClaudePins.label(context, it) }
        val new = "$NEW New chat"
        val carryOn = "$CURRENT Carry on"
        return (if (first == null) listOf(new) + projects + carryOn else projects + carryOn + new).joinToString("\n")
    }
}

/** Google Play services hands over messages from KK's own watch: only from this app, signed with the same key. */
class WatchService : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        val context = applicationContext
        val watch = event.sourceNodeId
        val path = event.path
        val id = String(event.data ?: ByteArray(0))
        Handler(Looper.getMainLooper()).post {
            WatchLink.asked(context, path, id) { answer, words ->
                Wearable.getMessageClient(context).sendMessage(watch, answer, words.toByteArray())
                    .addOnFailureListener { Report.add("Watch: couldn't answer: ${it.javaClass.simpleName}") }
            }
        }
    }
}
