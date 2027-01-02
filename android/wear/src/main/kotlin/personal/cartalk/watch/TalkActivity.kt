package personal.cartalk.watch

import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable

/**
 * One push: opening this asks Kookaburra on the phone to start Claude's voice mode in the project chosen for the watch.
 * After that the first screen is one button, stop or start again. Scroll down for the other projects, the last chat and a
 * new one. It buzzes once when Claude is ready for you, twice if it couldn't start.
 * It holds no microphone and no internet permission: the conversation is on the phone.
 */
class TalkActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val noAnswer = Runnable { show("PROBLEM", "No answer", "Open Kookaburra on your phone, then tap to try again") }
    private val fromPhone = MessageClient.OnMessageReceivedListener {
        val words = String(it.data ?: ByteArray(0))
        main.post { if (!isDestroyed) if (it.path == STATE) heard(words) else if (it.path == LIST) heardList(words) }
    }
    private lateinit var circle: ImageView
    private lateinit var title: TextView
    private lateinit var hint: TextView
    private lateinit var where: TextView
    private lateinit var page: ScrollView
    private lateinit var rows: LinearLayout
    private var phase = ""

    /** What the button starts: an id from the phone's list, or nothing until that is in, for the phone's own choice. */
    private var id = ""
    private var choices = emptyList<Pair<String, String>>()

    /** The conversation was started from here, so the watch knows which project it is in. */
    private var mine = false

    /** A plain push is waiting for its first answer. If that is "talking", something was running already. */
    private var plain = false

    /** This opening already asked to start, so coming to the front doesn't have to ask what is going on. */
    private var justAsked = false

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        setContentView(screen())
        page.requestFocus() // so the bezel scrolls it
        Wearable.getMessageClient(this).addListener(fromPhone)
        // Coming back from the recent apps, or rebuilt by the watch, is not a push.
        val again = saved != null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (again) show("", "Claude", "One moment") else pushed(intent)
        ask(PROJECTS, quiet = true)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        pushed(intent)
    }

    override fun onResume() {
        super.onResume()
        if (!justAsked) ask(ASK)
        justAsked = false
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        Wearable.getMessageClient(this).removeListener(fromPhone)
        super.onDestroy()
    }

    private fun pushed(intent: Intent) {
        justAsked = true
        val sample = intent.getStringExtra("sample")
        // test copies only: shows a made-up answer from the phone
        if (sample != null && applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            val words = sample.replace('|', '\n')
            if (!intent.getBooleanExtra("list", false)) { page.scrollTo(0, 0); return heard(words) }
            heardList(words)
            page.post { page.scrollTo(0, page.height * 3 / 4) }
            return
        }
        // The push always means the same project, whatever was picked last.
        id = choices.firstOrNull()?.first.orEmpty()
        showRows()
        page.scrollTo(0, 0)
        start(plain = true)
    }

    /** [plain]: if Claude is already talking, show that instead of going somewhere else. */
    private fun start(plain: Boolean = false) {
        mine = true
        this.plain = plain
        show("STARTING", "Opening Claude", "On your phone")
        ask(START, if (plain) "" else id)
    }

    private fun picked(choice: String) {
        page.smoothScrollTo(0, 0)
        // It is running already: the button up there stops it.
        if (mine && choice == id && (phase == "STARTING" || phase == "TALKING")) return
        id = choice
        showRows()
        start()
    }

    private fun tapped() {
        when (phase) {
            "STARTING", "TALKING" -> {
                show("STOPPING", "Stopping", "One moment")
                ask(STOP)
            }
            "STOPPING" -> {}
            else -> start()
        }
    }

    /** [quiet]: nothing has to happen if the phone doesn't answer. An older Kookaburra there has no list. */
    private fun ask(path: String, data: String = "", quiet: Boolean = false) {
        if (!quiet) {
            main.removeCallbacks(noAnswer)
            main.postDelayed(noAnswer, 8000)
        }
        val failed = { if (!quiet) notConnected() }
        Wearable.getNodeClient(this).connectedNodes
            .addOnSuccessListener { nodes ->
                if (nodes.isEmpty()) return@addOnSuccessListener failed()
                for (node in nodes) {
                    Wearable.getMessageClient(this).sendMessage(node.id, path, data.toByteArray()).addOnFailureListener { failed() }
                }
            }
            .addOnFailureListener { failed() }
    }

    private fun notConnected() {
        if (isDestroyed) return
        main.removeCallbacks(noAnswer)
        show("PROBLEM", "Phone not connected", "Tap to try again")
    }

    private fun heard(words: String) {
        val lines = words.split("\n")
        if (isDestroyed || lines.size != 3) return
        main.removeCallbacks(noAnswer)
        if (plain && lines[0] == "TALKING") mine = false
        plain = false
        show(lines[0], lines[1], lines[2])
    }

    /** One per line: the id, a space, the short name. The first is what a push opens. */
    private fun heardList(words: String) {
        choices = words.lines().filter { ' ' in it }.map { it.substringBefore(' ') to it.substringAfter(' ') }
        Log.i("ClaudeWatch", "LIST: ${choices.size}")
        if (choices.none { it.first == id }) id = choices.firstOrNull()?.first.orEmpty()
        showRows()
    }

    private fun showRows() {
        rows.removeAllViews()
        for ((choice, name) in choices) rows.addView(row(name, if (choice == id) GOLD else DARK) { picked(choice) })
        showWhere()
    }

    /** Above the circle: the project this is about, or nothing if the phone or the car started something else. */
    private fun showWhere() {
        val other = !mine && phase in setOf("STARTING", "TALKING", "STOPPING")
        where.text = if (other) "" else choices.firstOrNull { it.first == id }?.second.orEmpty()
    }

    private fun show(now: String, big: String, small: String) {
        Log.i("ClaudeWatch", "$now: $big / $small")
        if (now != phase) {
            if (now == "TALKING") buzz(0, 120) else if (now == "PROBLEM") buzz(0, 60, 120, 60)
        }
        phase = now
        if (now == "IDLE") mine = false
        showWhere()
        title.text = big
        hint.text = small
        circle.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (now == "PROBLEM") RED else GOLD)
            if (now == "TALKING") setStroke(dp(3), CREAM)
        }
    }

    private fun buzz(vararg pattern: Long) {
        getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createWaveform(pattern, -1))
    }

    private fun screen() = ScrollView(this).also { page = it }.apply {
        setBackgroundColor(Color.BLACK)
        isVerticalScrollBarEnabled = false
        isFocusableInTouchMode = true
        rows = column()
        addView(column().apply {
            addView(button(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(rows, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            setPadding(0, 0, 0, dp(50)) // the last row clears the round bottom
        })
    }

    private fun button() = column().apply {
        gravity = Gravity.CENTER
        setPadding(dp(22), dp(20), dp(22), dp(6))
        // the top of the first row shows, so there is something to scroll for
        minimumHeight = resources.displayMetrics.heightPixels - dp(22)
        where = label(13f, CREAM)
        circle = ImageView(context).apply { setImageResource(R.drawable.talk); setPadding(dp(4), dp(6), dp(4), dp(2)) }
        title = label(22f, Color.WHITE)
        hint = label(14f, Color.rgb(0xD0, 0xD0, 0xD0))
        addView(where, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(4) })
        addView(circle, LinearLayout.LayoutParams(dp(56), dp(56)))
        addView(title, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) })
        addView(hint, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        setOnClickListener { tapped() }
    }

    private fun column() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
    }

    private fun row(name: String, color: Int, run: () -> Unit) = label(16f, Color.WHITE).apply {
        text = name
        maxLines = 2
        minHeight = dp(48)
        setPadding(dp(14), dp(6), dp(14), dp(6))
        background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(color) }
        setOnClickListener { run() }
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6); marginStart = dp(16); marginEnd = dp(16) }
    }

    private fun label(size: Float, color: Int) = TextView(this).apply {
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    private companion object {
        // the same words as WatchLink on the phone
        const val START = "/talk/start"
        const val STOP = "/talk/stop"
        const val ASK = "/talk/ask"
        const val PROJECTS = "/talk/projects"
        const val STATE = "/talk/state"
        const val LIST = "/talk/list"
        val GOLD = Color.rgb(0x6B, 0x54, 0x10)
        val CREAM = Color.rgb(0xF4, 0xF1, 0xE4)
        val DARK = Color.rgb(0x2E, 0x2C, 0x26)
        val RED = Color.rgb(0x9B, 0x2C, 0x2C)
    }
}
