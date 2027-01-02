package personal.cartalk

import android.content.Context
import io.github.kkarageorge.kookaburra.R
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import personal.cartalk.core.Activity
import personal.cartalk.core.Talk
import personal.cartalk.core.Talk.Phase

/** What Kookaburra's car menu needs to start, show and stop a Claude conversation or a Muse call. Main thread only. */
class ClaudeTile(private val context: Context, private val changed: Runnable) {
    class Item(@JvmField val id: String, @JvmField val title: String, @JvmField val icon: Int)

    private val talk = context.app.talk
    private val muse = context.app.muse
    private val options = context.app.options
    private val scope = MainScope()
    private var last = NEW

    /** The message for the voice briefing, loaded by Kookaburra before [BRIEF] is started. Never logged. */
    var briefing: String? = null

    init {
        scope.launch { talk.state.collect { changed.run() } }
        scope.launch { muse.state.collect { changed.run() } }
    }

    fun release() = scope.cancel()

    fun items(): List<Item> = listOfNotNull(
        Item(NEW, "Talk to Claude", R.drawable.claude_talk),
        Item(BRIEF, "Voice briefing", R.drawable.tab_kookaburra),
        Item(CURRENT, "Keep talking", R.drawable.claude_continue),
        Item(MUSE, "Talk to Muse", R.drawable.muse_talk).takeIf { context.app.phone.museInstalled },
    ) + options.pinned.map { Item(PROJECT + it.id, it.name, ClaudePins.icon(context, it)) }

    private fun Phase.isOn() = this != Phase.IDLE && this != Phase.PROBLEM

    /** Muse is what the car shows: the one that is running, otherwise the one that was asked for last. */
    private val onMuse
        get() = if (muse.state.value.phase.isOn()) true else if (talk.state.value.phase.isOn()) false else last == MUSE
    private val state get() = if (onMuse) muse.state.value else talk.state.value
    private val phase get() = state.phase
    private val who get() = if (onMuse) "Muse" else "Claude"

    /** [id] belongs to the other app than the one that is running, which has to close first. */
    fun mustCloseFirst(id: String) = phase.isOn() && (id == MUSE) != onMuse

    val busy get() = state.busy
    val stopping get() = phase == Phase.STOPPING
    val talking get() = phase == Phase.TALKING
    val starting get() = phase == Phase.STARTING || phase == Phase.STOPPING
    val problem get() = phase == Phase.PROBLEM

    val title: String
        get() = when (phase) {
            Phase.STARTING -> "Opening $who"
            Phase.TALKING -> if (state.briefing) "Voice briefing" else state.project?.name ?: "Talking to $who"
            else -> "Talk to $who"
        }

    val subtitle: String
        get() {
            val state = this.state
            return when (state.phase) {
                Phase.STARTING -> if (state.briefing) "Giving Claude today's briefing" else state.project?.name ?: "One moment"
                Phase.TALKING -> when (state.activity) {
                    Activity.THINKING -> "Thinking\u2026"
                    Activity.LISTENING -> if (state.briefing) "Say \u201cyep, next\u201d" else "Listening"
                    Activity.SPEAKING -> "Speaking"
                    null -> if (state.briefing) "Say \u201cyep, next\u201d to move on" else "Press pause to stop"
                }
                else -> state.detail.ifEmpty { "Press play to start" }
            }
        }

    val art: Int
        get() = when {
            onMuse -> R.drawable.muse_talk
            talking && talk.state.value.activity == Activity.THINKING -> R.drawable.claude_thinking
            talk.state.value.project != null -> ClaudePins.icon(context, talk.state.value.project!!)
            talk.state.value.fresh -> R.drawable.claude_talk
            else -> R.drawable.claude_continue
        }

    /** False if [id] is a project that is no longer pinned. */
    fun start(id: String): Boolean {
        if (id == MUSE) {
            last = id
            muse.start()
            return true
        }
        if (id == BRIEF) {
            val prompt = briefing ?: return false
            last = id
            talk.start(fresh = true, prompt = prompt)
            return true
        }
        val project = options.pinned.find { PROJECT + it.id == id }
        if (id != NEW && id != CURRENT && project == null) return false
        last = id
        talk.start(fresh = id != CURRENT, project)
        return true
    }

    /** The plain play button, while Claude is what the car shows. */
    fun play() {
        when {
            talking -> if (!onMuse) talk.resumeNow()
            // the car can press play by itself just after the sound changes hands
            (if (onMuse) muse.plainPlayAllowed else talk.plainPlayAllowed) -> if (!start(last)) start(NEW)
            else -> Report.add("Car: ignored play")
        }
    }

    fun stop() = if (onMuse) muse.stop() else talk.stop()

    companion object {
        const val PREFIX = "claude:"
        const val NEW = PREFIX + "new"
        const val CURRENT = PREFIX + "current"
        const val MUSE = PREFIX + "muse"
        const val BRIEF = PREFIX + "brief"
        const val PROJECT = PREFIX + "project:"
    }
}
