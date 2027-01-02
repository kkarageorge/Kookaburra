package personal.cartalk.watch

import android.app.Activity
import android.app.RemoteInput
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.wear.input.RemoteInputIntentHelper
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable

/**
 * One push and the watch listens: its own dictation turns the words into text, Kookaburra on the phone sends them to Claude
 * in the project chosen for the watch, and the reply is shown and read aloud here. Below that button: Claude's live voice
 * mode on the phone, typing, and the other projects. It buzzes once when Claude is ready or has answered, twice if
 * something went wrong. It holds no microphone and no internet permission: the watch's own screens listen, and Claude is
 * on the phone.
 */
class TalkActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val noAnswer = Runnable { show("PROBLEM", "No answer", "Open Kookaburra on your phone, then tap to try again") }
    private val noReply = Runnable { heardReply("PROBLEM\nNo answer. Open Kookaburra on your phone, then try again") }
    private val sendNow = Runnable { send() }
    private val fromPhone = MessageClient.OnMessageReceivedListener {
        val words = String(it.data ?: ByteArray(0))
        main.post {
            if (isDestroyed) return@post
            when (it.path) {
                STATE -> heard(words)
                LIST -> heardList(words)
                REPLY -> heardReply(words)
            }
        }
    }
    private lateinit var circle: ImageView
    private lateinit var title: TextView
    private lateinit var hint: TextView
    private lateinit var home: ScrollView
    private lateinit var more: LinearLayout
    private lateinit var chat: ScrollView
    private lateinit var chatTitle: TextView
    private lateinit var chatText: TextView
    private lateinit var chatButtons: LinearLayout
    private var phase = ""

    /** The project in use: its id (empty until the phone has said, then the phone's own choice) and its short name. */
    private var id = ""
    private var name = ""

    /** The step a written message is at, empty when there is none on the screen. */
    private var step = ""
    private var words = ""

    /** The watch's own voice, for reading a reply aloud. Null until the first message, and if the watch has none. */
    private var voice: TextToSpeech? = null
    private var voiceReady = false
    private var unread = ""

    /** This opening already asked to start, so coming to the front doesn't have to ask what is going on. */
    private var justAsked = false

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        setContentView(LinearLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(homeScreen(), LinearLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(chatScreen(), LinearLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        })
        home.requestFocus() // so the bezel scrolls it
        Wearable.getMessageClient(this).addListener(fromPhone)
        heardList("") // writing to Claude works before the list is in
        // Coming back from the recent apps, or rebuilt by the watch, is not a push.
        val again = saved != null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (again) show("", "", "") else pushed(intent)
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
        voice?.shutdown()
        Wearable.getMessageClient(this).removeListener(fromPhone)
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (step.isNotEmpty()) closeChat() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    private fun pushed(intent: Intent) {
        justAsked = true
        // test copies only: shows a made-up answer from the phone
        val test = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        val sample = intent.getStringExtra("sample")?.replace('|', '\n')
        if (test && sample != null) {
            when (intent.getStringExtra("as")) {
                "list" -> { closeChat(); heardList(sample); main.post { home.scrollTo(0, circle.rootView.height * 3 / 4) } }
                "reply" -> { step = "WAITING"; heardReply(sample) }
                else -> { closeChat(); heard(sample) }
            }
            return
        }
        closeChat()
        home.scrollTo(0, 0)
        if (test && intent.getBooleanExtra("live", false)) return start("")
        show("", "", "")
        speak()
    }

    // ---- live voice mode, on the phone ----

    /** [project] is an id from the list, or empty for the one the phone has chosen for the watch. */
    private fun start(project: String) {
        show("STARTING", "Opening Claude", "On your phone")
        ask(START, project)
    }

    private fun tapped() {
        when (phase) {
            "STARTING", "TALKING" -> {
                show("STOPPING", "Stopping", "One moment")
                ask(STOP)
            }
            "STOPPING" -> {}
            else -> speak()
        }
    }

    private fun ask(path: String, data: String = "", quiet: Boolean = false) {
        val wait = if (path == SAY) noReply else noAnswer
        if (!quiet) {
            main.removeCallbacks(wait)
            main.postDelayed(wait, 8000)
        }
        val failed = { if (!quiet) notConnected(path) }
        Wearable.getNodeClient(this).connectedNodes
            .addOnSuccessListener { nodes ->
                if (nodes.isEmpty()) return@addOnSuccessListener failed()
                for (node in nodes) {
                    Wearable.getMessageClient(this).sendMessage(node.id, path, data.toByteArray()).addOnFailureListener { failed() }
                }
            }
            .addOnFailureListener { failed() }
    }

    private fun notConnected(path: String) {
        if (isDestroyed) return
        if (path == SAY) return heardReply("PROBLEM\nPhone not connected")
        main.removeCallbacks(noAnswer)
        show("PROBLEM", "Phone not connected", "Tap to try again")
    }

    private fun heard(words: String) {
        val lines = words.split("\n")
        if (lines.size != 3) return
        main.removeCallbacks(noAnswer)
        show(lines[0], lines[1], lines[2])
    }

    private fun show(now: String, big: String, small: String) {
        Log.i("ClaudeWatch", "$now: $big / $small")
        if (now != phase) {
            if (now == "TALKING") buzz(0, 120) else if (now == "PROBLEM") buzz(0, 60, 120, 60)
        }
        phase = now
        // nothing is running on the phone: the button listens
        val quiet = now.isEmpty() || (now == "IDLE" && small == "Tap to talk")
        title.text = if (quiet) name.replaceFirstChar { it.uppercase() }.ifEmpty { "Claude" } else big
        hint.text = if (quiet) "Tap to speak" else small
        circle.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (now == "PROBLEM") RED else GOLD)
            if (now == "TALKING") setStroke(dp(3), CREAM)
        }
    }

    private fun buzz(vararg pattern: Long) {
        getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createWaveform(pattern, -1))
    }

    // ---- the projects ----

    /** One per line: the id, a space, the short name. The first is the one the phone has chosen for the watch. */
    private fun heardList(words: String) {
        val projects = words.lines().filter { ' ' in it }.map { it.substringBefore(' ') to it.substringAfter(' ') }
        if (projects.isNotEmpty() && projects.none { it.first == id }) choose(projects[0])
        Log.i("ClaudeWatch", "LIST: ${projects.size}")
        more.removeAllViews()
        if (phase.isEmpty() || phase == "IDLE") show(phase, "", "Tap to talk")
        more.addView(row("Live voice on phone", GOLD) { live() })
        more.addView(row("Type a message", DARK) { write() })
        if (projects.size > 1) more.addView(label(14f, GREY).apply { text = "Speak to"; setPadding(0, dp(10), 0, dp(2)) })
        if (projects.size > 1) for (project in projects) more.addView(row(project.second, DARK) { picked(project, words) })
    }

    private fun choose(project: Pair<String, String>) {
        id = project.first
        name = if (project.first == "new") "a new chat" else project.second
    }

    private fun picked(project: Pair<String, String>, list: String) {
        if (phase == "STARTING" || phase == "TALKING" || phase == "STOPPING") {
            home.smoothScrollTo(0, 0) // one conversation at a time: the button up there stops it
            return
        }
        choose(project)
        heardList(list)
        home.smoothScrollTo(0, 0)
        speak()
    }

    /** Claude's own voice mode. The sound and the microphone are the phone's or its earbuds'. */
    private fun live() {
        home.smoothScrollTo(0, 0)
        if (phase != "STARTING" && phase != "TALKING" && phase != "STOPPING") start(id)
    }

    // ---- a message, spoken or typed ----

    /** The watch's own listening screen. Without one, its screen for writing, which can usually dictate too. */
    private fun speak() {
        hush() // or it would hear its own voice
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, if (name.isEmpty()) "Speak to Claude" else "Speak to $name")
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, SPOKEN)
            Log.i("ClaudeWatch", "LISTEN")
        } catch (_: ActivityNotFoundException) {
            Log.i("ClaudeWatch", "LISTEN: no such screen")
            write()
        }
    }

    /** The watch's own screen for typing. */
    private fun write() {
        hush() // or it would dictate its own voice
        val input = RemoteInput.Builder(WORDS).setLabel(if (name.isEmpty()) "Message Claude" else "Message $name").build()
        val intent = RemoteInputIntentHelper.createActionRemoteInputIntent()
        RemoteInputIntentHelper.putRemoteInputsExtra(intent, listOf(input))
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, TYPED)
        } catch (_: ActivityNotFoundException) {
            step = "PROBLEM"
            heardReply("PROBLEM\nThis watch has no screen for writing")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(request, result, data)
        justAsked = true
        val said = if (request == SPOKEN) data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        else data?.let(RemoteInput::getResultsFromIntent)?.getCharSequence(WORDS)
        words = said?.toString()?.trim().orEmpty()
        if (words.isEmpty()) return
        // Dictation mishears. There is a moment to call it back.
        step = "CONFIRM"
        chat(if (name.isEmpty()) "Sending to Claude" else "Sending to $name", words, "Cancel" to ::closeChat, "Send now" to ::send)
        main.postDelayed(sendNow, 4000)
    }

    private fun send() {
        main.removeCallbacks(sendNow)
        if (step != "CONFIRM") return
        step = "SENDING"
        warmUpVoice()
        chat("Sending", words, "Close" to ::closeChat)
        ask(SAY, id + "\n" + words)
    }

    private fun heardReply(answer: String) {
        if (step.isEmpty() || step == "CONFIRM") return
        main.removeCallbacks(noReply)
        val before = step
        step = answer.substringBefore('\n')
        val text = answer.substringAfter('\n', "")
        Log.i("ClaudeWatch", "REPLY $step")
        when (step) {
            "SENDING" -> chat("Sending", words, "Close" to ::closeChat)
            "WAITING" -> chat("Claude is thinking", words, "Close" to ::closeChat)
            "READING" -> chat("Claude is answering", text, "Close" to ::closeChat)
            "DONE" -> chat("Claude", text, "Reply" to ::speak, "Read again" to { readAloud(text) }, "Close" to ::closeChat)
            "PROBLEM" -> chat("Not sent", text, "Try again" to ::speak, "Close" to ::closeChat)
            else -> return closeChat()
        }
        if (step != before) if (step == "DONE") { buzz(0, 120); readAloud(text) } else if (step == "PROBLEM") buzz(0, 60, 120, 60)
    }

    /** Long replies are read out in pieces, because the voice takes only so much at a time. */
    private fun readAloud(text: String) {
        val voice = voice
        if (voice == null || !voiceReady) {
            unread = text
            return
        }
        unread = ""
        voice.stop()
        for ((i, piece) in pieces(text, TextToSpeech.getMaxSpeechInputLength() - 1).withIndex()) {
            voice.speak(piece, TextToSpeech.QUEUE_ADD, null, "reply$i")
        }
    }

    private fun pieces(text: String, most: Int): List<String> = text.lines().filter { it.isNotBlank() }.flatMap { it.chunked(most) }

    private fun hush() {
        unread = ""
        voice?.stop()
    }

    /** Takes a moment, so it is asked for when a message is sent. */
    private fun warmUpVoice() {
        if (voice != null) return
        voice = TextToSpeech(applicationContext) { status ->
            main.post {
                voiceReady = status == TextToSpeech.SUCCESS
                Log.i("ClaudeWatch", "VOICE $voiceReady")
                if (voiceReady && unread.isNotEmpty()) readAloud(unread)
            }
        }
    }

    private fun chat(top: String, text: String, vararg buttons: Pair<String, () -> Unit>) {
        if (chat.visibility != View.VISIBLE) chat.scrollTo(0, 0)
        home.visibility = View.GONE
        chat.visibility = View.VISIBLE
        chat.requestFocus()
        chatTitle.text = top
        chatText.text = text
        chatButtons.removeAllViews()
        buttons.forEachIndexed { i, (label, run) -> chatButtons.addView(row(label, if (i == 0 && buttons.size > 1) GOLD else DARK, run)) }
        // Waiting for an answer isn't touching the watch, and the app would be gone when the answer comes.
        if (step in BUSY) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    /** What was sent stays sent; the phone stops reading the answer. */
    private fun closeChat() {
        hush()
        main.removeCallbacks(sendNow)
        main.removeCallbacks(noReply)
        if (step in BUSY) ask(FORGET, quiet = true)
        step = ""
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        chat.visibility = View.GONE
        home.visibility = View.VISIBLE
        home.requestFocus()
    }

    // ---- the screens ----

    private fun homeScreen() = scroller().also { home = it }.apply {
        val page = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(22), dp(20), dp(22), dp(4))
            // the top of the next row shows, so there is something to scroll for
            minimumHeight = resources.displayMetrics.heightPixels - dp(24)
            circle = ImageView(context).apply { setImageResource(R.drawable.talk); setPadding(dp(4), dp(6), dp(4), dp(2)) }
            title = label(22f, Color.WHITE)
            hint = label(14f, GREY)
            addView(circle, LinearLayout.LayoutParams(dp(60), dp(60)))
            addView(title, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
            addView(hint, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(2) })
            setOnClickListener { tapped() }
        }
        more = column()
        addView(column().apply {
            addView(page, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(more, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            setPadding(0, 0, 0, dp(50))
        })
    }

    private fun chatScreen() = scroller().also { chat = it }.apply {
        visibility = View.GONE
        chatTitle = label(14f, CREAM)
        chatText = label(16f, Color.WHITE).apply { setLineSpacing(0f, 1.1f) }
        chatButtons = column()
        addView(column().apply {
            setPadding(0, dp(28), 0, dp(50))
            addView(chatTitle, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { marginStart = dp(40); marginEnd = dp(40) })
            addView(chatText, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6); bottomMargin = dp(10); marginStart = dp(20); marginEnd = dp(20) })
            addView(chatButtons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        })
    }

    private fun scroller() = ScrollView(this).apply {
        isVerticalScrollBarEnabled = false
        isFocusableInTouchMode = true
    }

    private fun column() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
    }

    private fun row(words: String, color: Int, run: () -> Unit) = label(16f, Color.WHITE).apply {
        text = words
        maxLines = 2
        minHeight = dp(48)
        setPadding(dp(12), dp(6), dp(12), dp(6))
        background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(color) }
        setOnClickListener { run() }
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6); marginStart = dp(18); marginEnd = dp(18) }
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
        const val SAY = "/talk/say"
        const val FORGET = "/talk/forget"
        const val STATE = "/talk/state"
        const val LIST = "/talk/list"
        const val REPLY = "/talk/reply"
        const val WORDS = "words"
        const val SPOKEN = 1
        const val TYPED = 2
        val BUSY = setOf("SENDING", "WAITING", "READING")
        val GOLD = Color.rgb(0x6B, 0x54, 0x10)
        val CREAM = Color.rgb(0xF4, 0xF1, 0xE4)
        val RED = Color.rgb(0x9B, 0x2C, 0x2C)
        val GREY = Color.rgb(0xD0, 0xD0, 0xD0)
        val DARK = Color.rgb(0x2E, 0x2C, 0x26)
    }
}
