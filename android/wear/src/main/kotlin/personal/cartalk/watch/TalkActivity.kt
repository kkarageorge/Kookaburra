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
import android.widget.TextView
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable

/**
 * One push: opening this asks Kookaburra on the phone to start Claude's voice mode. After that the whole screen is one
 * button, stop or start again. It buzzes once when Claude is ready for you, twice if it couldn't start.
 * It holds no microphone and no internet permission: the conversation is on the phone.
 */
class TalkActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val noAnswer = Runnable { show("PROBLEM", "No answer", "Open Kookaburra on your phone, then tap to try again") }
    private val fromPhone = MessageClient.OnMessageReceivedListener { if (it.path == STATE) main.post { heard(String(it.data)) } }
    private lateinit var circle: ImageView
    private lateinit var title: TextView
    private lateinit var hint: TextView
    private var phase = ""

    /** This opening already asked to start, so coming to the front doesn't have to ask what is going on. */
    private var justAsked = false

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        setContentView(screen())
        Wearable.getMessageClient(this).addListener(fromPhone)
        // Coming back from the recent apps, or rebuilt by the watch, is not a push.
        val again = saved != null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (again) show("", "Claude", "One moment") else pushed(intent)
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
        main.removeCallbacks(noAnswer)
        Wearable.getMessageClient(this).removeListener(fromPhone)
        super.onDestroy()
    }

    private fun pushed(intent: Intent) {
        justAsked = true
        val sample = intent.getStringExtra("sample")
        // test copies only: shows a made-up answer from the phone
        if (sample != null && applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) return heard(sample.replace('|', '\n'))
        start()
    }

    private fun start() {
        show("STARTING", "Opening Claude", "On your phone")
        ask(START)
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

    private fun ask(path: String) {
        main.removeCallbacks(noAnswer)
        main.postDelayed(noAnswer, 8000)
        Wearable.getNodeClient(this).connectedNodes
            .addOnSuccessListener { nodes ->
                if (nodes.isEmpty()) return@addOnSuccessListener notConnected()
                for (node in nodes) {
                    Wearable.getMessageClient(this).sendMessage(node.id, path, null).addOnFailureListener { notConnected() }
                }
            }
            .addOnFailureListener { notConnected() }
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
        show(lines[0], lines[1], lines[2])
    }

    private fun show(now: String, big: String, small: String) {
        Log.i("ClaudeWatch", "$now: $big / $small")
        if (now != phase) {
            if (now == "TALKING") buzz(0, 120) else if (now == "PROBLEM") buzz(0, 60, 120, 60)
        }
        phase = now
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

    private fun screen() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setBackgroundColor(Color.BLACK)
        setPadding(dp(22), dp(8), dp(22), dp(8))
        circle = ImageView(context).apply { setImageResource(R.drawable.talk); setPadding(dp(4), dp(6), dp(4), dp(2)) }
        title = label(22f, Color.WHITE)
        hint = label(14f, Color.rgb(0xD0, 0xD0, 0xD0))
        addView(circle, LinearLayout.LayoutParams(dp(60), dp(60)))
        addView(title, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
        addView(hint, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(2) })
        setOnClickListener { tapped() }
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
        const val STATE = "/talk/state"
        val GOLD = Color.rgb(0x6B, 0x54, 0x10)
        val CREAM = Color.rgb(0xF4, 0xF1, 0xE4)
        val RED = Color.rgb(0x9B, 0x2C, 0x2C)
    }
}
