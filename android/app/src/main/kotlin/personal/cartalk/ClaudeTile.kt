package personal.cartalk

import android.content.Context
import io.github.kkarageorge.kookaburra.R
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import personal.cartalk.core.Activity
import personal.cartalk.core.Talk
import personal.cartalk.core.Talk.Phase

/** What Kookaburra's car menu needs to start, show and stop a Claude conversation. Main thread only. */
class ClaudeTile(private val context: Context, private val changed: Runnable) {
    class Item(@JvmField val id: String, @JvmField val title: String, @JvmField val subtitle: String, @JvmField val icon: Int)

    private val talk = context.app.talk
    private val options = context.app.options
    private val scope = MainScope()
    private var last = NEW

    init {
        scope.launch { talk.state.collect { changed.run() } }
    }

    fun release() = scope.cancel()

    fun items(): List<Item> = listOf(
        Item(NEW, "Talk to Claude", "New chat", R.drawable.claude_talk),
        Item(CURRENT, "Keep talking", "Last open chat", R.drawable.claude_continue),
    ) + options.pinned.map { Item(PROJECT + it.id, it.name, "Pinned project", ClaudePins.icon(context, it)) }

    private val phase get() = talk.state.value.phase

    val busy get() = talk.busy
    val stopping get() = phase == Phase.STOPPING
    val talking get() = phase == Phase.TALKING
    val starting get() = phase == Phase.STARTING || phase == Phase.STOPPING
    val problem get() = phase == Phase.PROBLEM

    val title: String
        get() = when (phase) {
            Phase.STARTING -> "Opening Claude"
            Phase.TALKING -> talk.state.value.project?.name ?: "Talking to Claude"
            else -> "Talk to Claude"
        }

    val subtitle: String
        get() {
            val state = talk.state.value
            return when (state.phase) {
                Phase.STARTING -> state.project?.name ?: "One moment"
                Phase.TALKING -> when (state.activity) {
                    Activity.THINKING -> "Thinking\u2026"
                    Activity.LISTENING -> "Listening"
                    Activity.SPEAKING -> "Speaking"
                    null -> "Press pause to stop"
                }
                else -> state.detail.ifEmpty { "Press play to start" }
            }
        }

    val art: Int
        get() = when {
            talking && talk.state.value.activity == Activity.THINKING -> R.drawable.claude_thinking
            talk.state.value.project != null -> ClaudePins.icon(context, talk.state.value.project!!)
            talk.state.value.fresh -> R.drawable.claude_talk
            else -> R.drawable.claude_continue
        }

    /** False if [id] is a project that is no longer pinned. */
    fun start(id: String): Boolean {
        val project = options.pinned.find { PROJECT + it.id == id }
        if (id != NEW && id != CURRENT && project == null) return false
        last = id
        talk.start(fresh = id != CURRENT, project)
        return true
    }

    /** The plain play button, while Claude is what the car shows. */
    fun play() {
        when {
            talking -> talk.resumeNow()
            // the car can press play by itself just after the sound changes hands
            talk.plainPlayAllowed -> if (!start(last)) start(NEW)
            else -> Report.add("Car: ignored play")
        }
    }

    fun stop() = talk.stop()

    companion object {
        const val PREFIX = "claude:"
        const val NEW = PREFIX + "new"
        const val CURRENT = PREFIX + "current"
        const val PROJECT = PREFIX + "project:"
    }
}
