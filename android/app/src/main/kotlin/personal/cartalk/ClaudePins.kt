package personal.cartalk

import android.content.Context
import personal.cartalk.core.Project

/** Projects that Claude pinned for KK from a chat. They arrive as a numbered list, and each list is used once, so a
 *  project he unpins on the phone stays unpinned. Fetching the list is Kookaburra's job; nothing here goes online. */
object ClaudePins {
    /** True if the pins changed. [names] and [links] belong together, in order. Main thread only. */
    @JvmStatic
    fun apply(context: Context, number: Int, names: List<String>, links: List<String>): Boolean {
        val prefs = context.getSharedPreferences("claude", Context.MODE_PRIVATE)
        if (number <= prefs.getInt("pinList", 0)) return false
        val options = context.app.options
        val before = options.pinned
        val after = merge(before, names.zip(links).mapNotNull { (name, link) -> Project.from(name, link) })
        options.pinned = after
        prefs.edit().putInt("pinList", number).apply()
        return after != before
    }

    /** Corrects the names of projects already pinned and adds the others at the end. */
    fun merge(old: List<Project>, sent: List<Project>): List<Project> =
        old.map { pin -> sent.find { it.id == pin.id } ?: pin } + sent.filter { new -> old.none { it.id == new.id } }.distinctBy { it.id }
}
