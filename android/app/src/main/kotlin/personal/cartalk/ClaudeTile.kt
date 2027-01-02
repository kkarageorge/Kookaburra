package personal.cartalk

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import io.github.kkarageorge.kookaburra.R
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import personal.cartalk.core.Activity
import personal.cartalk.core.CarWords
import personal.cartalk.core.Project
import personal.cartalk.core.Talk.Phase

/** What Kookaburra's car menu needs to start, show and stop a Claude conversation or a Muse call. Main thread only. */
class ClaudeTile(private val context: Context, private val changed: Runnable) {
    class Item(@JvmField val id: String, @JvmField val title: String, @JvmField val sub: String?, @JvmField val icon: Int, @JvmField val group: String? = null)

    private val talk = context.app.talk
    private val muse = context.app.muse
    private val options = context.app.options
    private val scope = MainScope()

    /** What was asked for last. Play after a pause keeps it, so the screen still says what the chat is about. */
    private var last = NEW

    /** Voice mode did open for it, so play carries that chat on instead of starting over. */
    private var talked = false

    /** The message for the briefing or the week ahead, loaded by Kookaburra before either is started. Never logged. */
    var briefing: String? = null

    init {
        scope.launch {
            talk.state.collect {
                if (it.phase == Phase.TALKING) talked = true
                changed.run()
            }
        }
        scope.launch { muse.state.collect { changed.run() } }
    }

    fun release() = scope.cancel()

    /** The Talk tab. [hideWork]: a day off, when work projects stay off the screen (asking for one by voice still works). */
    fun items(hideWork: Boolean): List<Item> = listOfNotNull(
        Item(NEW, "Talk to Claude", "New chat", R.drawable.claude_talk),
        Item(CURRENT, "Carry on", "Last Claude chat", R.drawable.car_carry_on),
        Item(MUSE, "Talk to Muse", null, R.drawable.muse_talk).takeIf { context.app.phone.museInstalled },
    ) + options.pinned.filterNot { hideWork && ClaudePins.isWork(context, it) }
        .map { Item(PROJECT + it.id, ClaudePins.label(context, it), null, ClaudePins.icon(context, it), "Projects") }

    /** Off in Android's settings, or switched on there but not running: nothing can be started until that is fixed. */
    val helperOn get() = context.app.phone.helperOn

    /** Muse's own icon, taken from the app on this phone. */
    fun museIcon(): Drawable? = try {
        context.packageManager.getApplicationIcon(AndroidPhone.MUSE)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    private fun Phase.isOn() = this != Phase.IDLE && this != Phase.PROBLEM

    /** Muse is what the car shows: the one that is running, otherwise the one that was asked for last. */
    private val onMuse
        get() = if (muse.state.value.phase.isOn()) true else if (talk.state.value.phase.isOn()) false else last == MUSE
    private val state get() = if (onMuse) muse.state.value else talk.state.value
    private val phase get() = state.phase
    private val who get() = if (onMuse) "Muse" else "Claude"

    /** Something else than [id] is running, and has to close first. */
    fun mustCloseFirst(id: String) = phase.isOn() && (id != last || (id == MUSE) != onMuse)

    val busy get() = state.busy
    val stopping get() = phase == Phase.STOPPING
    val talking get() = phase == Phase.TALKING
    val starting get() = phase == Phase.STARTING || phase == Phase.STOPPING
    val problem get() = phase == Phase.PROBLEM

    private fun subject(id: String): String = when (id) {
        MUSE -> "Muse"
        BRIEF -> "Briefing"
        WEEK -> "Week ahead"
        else -> options.pinned.find { PROJECT + it.id == id }?.let { ClaudePins.label(context, it) } ?: "Claude"
    }

    private fun isBriefing(id: String) = id == BRIEF || id == WEEK

    /** [next] is what starts once this has closed, or null. */
    fun words(next: String?): CarWords.Words {
        val running = state
        val about = if (onMuse) "Muse" else running.project?.let { ClaudePins.label(context, it) } ?: if (last == MUSE) "Claude" else subject(last)
        val to = when (next) {
            null -> null
            NEW -> if (onMuse) "Claude" else "a new chat"
            CURRENT -> if (onMuse) "Claude" else "the last chat"
            else -> subject(next)
        }
        return CarWords.of(running.copy(briefing = !onMuse && isBriefing(last)), who, about, onMuse || talked, to)
    }

    /** A picture for each status. The briefing keeps the Kookaburra all the way through. */
    val art: Int
        get() = when {
            onMuse -> R.drawable.muse_talk
            last == BRIEF -> R.mipmap.kookaburra_tile
            last == WEEK -> R.drawable.car_week
            talking && state.activity == Activity.THINKING -> R.drawable.claude_thinking
            talking && state.activity == Activity.LISTENING -> R.drawable.car_listening
            talking && state.activity == Activity.SPEAKING -> R.drawable.car_speaking
            else -> project(last)?.let { ClaudePins.icon(context, it) } ?: R.drawable.claude_talk
        }

    private fun project(id: String) = options.pinned.find { PROJECT + it.id == id }

    /** The project that was asked for by voice, as an id for [start], or null. Hidden work projects count too. */
    fun projectSaid(query: String): String? {
        val pinned = options.pinned
        return pinned.getOrNull(CarWords.match(query, pinned.map { listOf(it.name, ClaudePins.label(context, it)) }))?.let { PROJECT + it.id }
    }

    /** False if [id] is a project that is no longer pinned. */
    fun start(id: String): Boolean {
        val project: Project? = project(id)
        when {
            id == MUSE -> muse.start()
            isBriefing(id) -> {
                val prompt = briefing ?: return false
                if (!talk.busy) talked = false
                last = id
                talk.start(fresh = true, prompt = prompt)
            }
            id != NEW && id != CURRENT && project == null -> return false
            else -> {
                if (!talk.busy) talked = false
                last = id
                talk.start(fresh = id != CURRENT, project)
            }
        }
        last = id
        return true
    }

    /** The plain play button, while a conversation is what the car shows. */
    fun play() {
        when {
            talking -> if (!onMuse) talk.resumeNow()
            // the car can press play by itself just after the sound changes hands
            !(if (onMuse) muse.plainPlayAllowed else talk.plainPlayAllowed) -> Report.add("Car: ignored play")
            // after a pause the chat is still open in Claude: carry it on, whatever it was started from
            !onMuse && talked -> talk.start(fresh = false)
            else -> if (!start(last)) start(NEW)
        }
    }

    fun stop() = if (onMuse) muse.stop() else talk.stop()

    companion object {
        const val PREFIX = "claude:"
        const val NEW = PREFIX + "new"
        const val CURRENT = PREFIX + "current"
        const val MUSE = PREFIX + "muse"
        const val BRIEF = PREFIX + "brief"
        const val WEEK = PREFIX + "week"
        const val PROJECT = PREFIX + "project:"
    }
}
