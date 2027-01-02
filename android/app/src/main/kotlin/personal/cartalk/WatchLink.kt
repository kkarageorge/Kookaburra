package personal.cartalk

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import personal.cartalk.core.Project
import personal.cartalk.core.Talk.Phase
import personal.cartalk.core.WatchWords

/**
 * The watch's button (android/wear). The watch only asks: start, stop, or what is going on. Claude runs on the phone,
 * and the sound is the phone's or its earbuds'. Main thread only.
 */
object WatchLink {
    const val START = "/talk/start"
    const val STOP = "/talk/stop"
    const val ASK = "/talk/ask"
    const val STATE = "/talk/state"

    private val scope = MainScope()
    private var telling: Job? = null

    fun asked(context: Context, path: String, tell: (String) -> Unit) {
        val app = context.app
        when (path) {
            START -> {
                Report.add("Watch: start")
                if (app.muse.state.value.phase.let { it != Phase.IDLE && it != Phase.PROBLEM }) return tell(WatchWords.museOn)
                app.talk.start(fresh = true, Project.onWatch(app.options.pinned, app.options.watch)) // does nothing if a conversation is already running
            }
            STOP -> {
                Report.add("Watch: stop")
                app.talk.stop()
            }
            ASK -> {}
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
                .collect { tell(it) }
        }
    }
}

/** Google Play services hands over messages from KK's own watch: only from this app, signed with the same key. */
class WatchService : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        val context = applicationContext
        val watch = event.sourceNodeId
        val path = event.path
        Handler(Looper.getMainLooper()).post {
            WatchLink.asked(context, path) { words ->
                Wearable.getMessageClient(context).sendMessage(watch, WatchLink.STATE, words.toByteArray())
                    .addOnFailureListener { Report.add("Watch: couldn't answer: ${it.javaClass.simpleName}") }
            }
        }
    }
}
