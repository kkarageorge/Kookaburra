package personal.cartalk

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import personal.cartalk.core.Ask
import personal.cartalk.core.MuseTalk
import personal.cartalk.core.Options
import personal.cartalk.core.Project
import personal.cartalk.core.Talk

/** Holds the one Claude conversation and the one Muse call that the car menu, the setup screen and the helper share. Main thread only. */
class ClaudeApp private constructor(context: Context) {
    val phone by lazy { AndroidPhone(context) }
    val car by lazy { AndroidCar(context) }
    val options: Options by lazy { SavedOptions(context) }
    val talk by lazy {
        Talk(
            phone = phone,
            audio = AndroidAudio(context),
            car = car,
            options = options,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
            now = SystemClock::elapsedRealtime,
            log = Report::add,
        ).also { it.beforeStart = { ask.stop() } }
    }

    /** A written message from the watch. Never at the same time as [talk]. */
    val ask by lazy {
        Ask(
            phone = phone,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
            now = SystemClock::elapsedRealtime,
            log = Report::add,
        )
    }

    val muse by lazy {
        MuseTalk(
            phone = phone,
            audio = AndroidAudio(context),
            car = car,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
            now = SystemClock::elapsedRealtime,
            log = Report::add,
        )
    }

    companion object {
        @Volatile private var one: ClaudeApp? = null

        fun of(context: Context): ClaudeApp =
            one ?: synchronized(this) { one ?: ClaudeApp(context.applicationContext).also { one = it } }
    }
}

val Context.app get() = ClaudeApp.of(this)

private class SavedOptions(context: Context) : Options {
    private val prefs = context.getSharedPreferences("claude", Context.MODE_PRIVATE)

    override var autoResume: Boolean
        get() = prefs.getBoolean("autoResume", true)
        set(on) = prefs.edit().putBoolean("autoResume", on).apply()

    override var pinned: List<Project>
        get() = Project.load(prefs.getString("pinned", "").orEmpty())
        set(projects) = prefs.edit().putString("pinned", Project.save(projects)).apply()

    override var watch: String?
        get() = prefs.getString("watch", null)
        set(id) = prefs.edit().putString("watch", id).apply()
}
