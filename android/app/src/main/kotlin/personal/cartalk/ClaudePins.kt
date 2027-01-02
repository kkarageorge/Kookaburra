package personal.cartalk

import android.content.Context
import io.github.kkarageorge.kookaburra.R
import personal.cartalk.core.Project

/** Projects that Claude pinned for KK from a chat, with the icons they have in the Claude app. They arrive as a numbered
 *  list, and each list is used once, so a project he unpins on the phone stays unpinned. Fetching the list is
 *  Kookaburra's job; nothing here goes online. */
object ClaudePins {
    private fun prefs(context: Context) = context.getSharedPreferences("claude", Context.MODE_PRIVATE)

    /** True if the car's buttons changed. The three lists belong together, in order. Main thread only. */
    @JvmStatic
    fun apply(context: Context, number: Int, names: List<String>, links: List<String>, icons: List<String>): Boolean {
        val prefs = prefs(context)
        // "pinList" was the counter before lists had icons (version 31): the current list is used once more to get them
        if (number <= prefs.getInt("pinListIcons", 0)) return false
        val options = context.app.options
        val sent = names.indices.mapNotNull { i -> Project.from(names[i], links[i])?.let { it to icons[i] } }
        options.pinned = merge(options.pinned, sent.map { it.first })
        prefs.edit().putInt("pinListIcons", number)
            .apply { for ((project, icon) in sent) putString("icon:" + project.id, icon) }.apply()
        return true
    }

    /** The short names for the car screen and which projects are work. Unlike the list itself these count every time, by the
     *  project's id: [Project.name] has to stay exactly as Claude shows it. True if something changed. */
    @JvmStatic
    fun describe(context: Context, links: List<String>, labels: List<String>, work: List<Boolean>): Boolean {
        val prefs = prefs(context)
        var changed = false
        val edit = prefs.edit()
        for (i in links.indices) {
            val id = Project.from("x", links[i])?.id ?: continue
            if (prefs.getString("label:$id", "") != labels[i] || prefs.getBoolean("work:$id", false) != work[i]) {
                changed = true
                edit.putString("label:$id", labels[i]).putBoolean("work:$id", work[i])
            }
        }
        if (changed) edit.apply()
        return changed
    }

    fun label(context: Context, project: Project): String =
        prefs(context).getString("label:" + project.id, "").orEmpty().ifEmpty { project.name }

    fun isWork(context: Context, project: Project) = prefs(context).getBoolean("work:" + project.id, false)

    /** The list's projects first, in its order, then the ones he pinned himself. */
    fun merge(old: List<Project>, sent: List<Project>): List<Project> =
        sent.distinctBy { it.id } + old.filter { pin -> sent.none { it.id == pin.id } }

    fun icon(context: Context, project: Project): Int = when (prefs(context).getString("icon:" + project.id, "")) {
        "atom" -> R.drawable.claude_icon_atom
        "chart" -> R.drawable.claude_icon_chart
        "heart" -> R.drawable.claude_icon_heart
        "ghost" -> R.drawable.claude_icon_ghost
        "bars" -> R.drawable.claude_icon_bars
        else -> R.drawable.claude_project
    }
}
