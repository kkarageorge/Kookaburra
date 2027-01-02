package personal.cartalk

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import io.github.kkarageorge.kookaburra.BriefingService
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import personal.cartalk.core.Project
import personal.cartalk.core.Talk.Phase

/** "Claude in the Car": turn the helper on, try it, pin projects, share a problem report. */
class ClaudeSetup : Activity() {
    private val scope = MainScope()
    private var refreshing: Job? = null
    private val talk by lazy { app.talk }
    private lateinit var checks: TextView
    private lateinit var helperButton: View
    private lateinit var status: TextView
    private lateinit var testButton: TextView
    private lateinit var museButton: TextView
    private lateinit var pins: LinearLayout
    private lateinit var watchResult: TextView
    private lateinit var watchButton: TextView

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val body = column().apply { setPadding(dp(12), dp(12), dp(12), dp(24)) }
        body.fill()
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(body)
        }
        val screen = column().apply {
            setBackgroundColor(Color.WHITE)
            addView(header(), LinearLayout.LayoutParams(MATCH_PARENT, dp(56)))
            addView(View(context).apply { setBackgroundColor(LINE) }, LinearLayout.LayoutParams(MATCH_PARENT, dp(1)))
            addView(scroll.apply { setBackgroundColor(PAGE) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            @Suppress("DEPRECATION") // the replacement needs Android 11
            setOnApplyWindowInsetsListener { view, insets ->
                view.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
                insets
            }
        }
        @Suppress("DEPRECATION")
        run {
            window.statusBarColor = Color.WHITE
            window.navigationBarColor = Color.WHITE
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
        setContentView(screen)
    }

    private fun header() = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(
            text("‹", 28).apply {
                gravity = Gravity.CENTER
                contentDescription = "Back"
                setPadding(0, 0, 0, dp(4))
                setOnClickListener { finish() }
            },
            LinearLayout.LayoutParams(dp(48), MATCH_PARENT),
        )
        addView(text("Claude in the Car", 20, bold = true))
    }

    private fun LinearLayout.fill() {
        card("Setup") {
            checks = text("").also(::addView)
            helperButton = button("Turn on the helper", main = true) {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }.also(::addView)
            addView(
                quiet(
                    "In the list, open Installed apps, then Kookaburra: Claude in the car. The helper starts Claude's " +
                        "voice mode, presses \"Tap to resume\", and starts a voice call in Muse. It only looks at those two apps.",
                ),
            )
            addView(
                button("Switch greyed out? Open App info") {
                    val app = Uri.fromParts("package", packageName, null)
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app))
                },
            )
            addView(quiet("There, tap the three dots, then Allow restricted settings. Then come back and try again."))
        }
        card("Try It While Parked") {
            status = text("").also(::addView)
            testButton = button("Talk to Claude", main = true) {
                if (talk.busy) talk.stop() else if (!app.muse.busy) talk.start(fresh = true)
            }.also(::addView)
            museButton = button("Talk to Muse") {
                if (app.muse.busy) app.muse.stop() else if (!talk.busy) app.muse.start()
            }.also(::addView)
        }
        card("Test: Talk Through Your Watch") {
            addView(quiet("Tries three ways to have Claude listen through your watch, and stops at the first that works. Takes about three minutes. Keep the phone unlocked."))
            watchResult = text("").also(::addView)
            watchButton = button("Start the test") {
                when {
                    WatchCall.running -> WatchCall.stop(context)
                    talk.busy || app.muse.busy -> {}
                    Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED ->
                        requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 1)
                    else -> WatchCall.start(context)
                }
                show()
            }.also(::addView)
        }
        card("Pinned Projects") {
            addView(
                quiet(
                    "Each one gets its own button on the car screen, and your watch opens one of them. To add one yourself, copy the project's address from claude.ai in a " +
                        "browser, and type its name exactly as Claude shows it.",
                ),
            )
            pins = column().also(::addView)
            showPins()
            val name = field("Project name", InputType.TYPE_TEXT_FLAG_CAP_SENTENCES).also(::addView)
            val link = field("Address, https://claude.ai/…", InputType.TYPE_TEXT_VARIATION_URI).also(::addView)
            addView(
                button("Pin project") {
                    val project = Project.from(name.text.toString(), link.text.toString())
                    when {
                        name.text.isBlank() -> name.error = "Type the project's name"
                        project == null -> link.error = "This isn't the address of a Claude project"
                        else -> {
                            val old = app.options.pinned
                            // Pinning the same project again corrects its name.
                            val known = old.any { it.id == project.id }
                            pin(if (known) old.map { if (it.id == project.id) project else it } else old + project)
                            name.text.clear()
                            link.text.clear()
                        }
                    }
                },
            )
        }
        card("Something Wrong?") {
            addView(
                Switch(context).apply {
                    text = "Press \"Tap to resume\" for me"
                    textSize = 15f
                    setTextColor(INK)
                    minHeight = dp(48)
                    isChecked = app.options.autoResume
                    setOnCheckedChangeListener { _, on -> app.options.autoResume = on }
                },
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT),
            )
            addView(button("Share report") { share() })
            addView(quiet("Lists app versions and what the helper did. It has no chat text or project names."))
        }
    }

    override fun onResume() {
        super.onResume()
        showPins()
        refreshing = scope.launch {
            launch { talk.state.collect { show() } }
            launch { app.muse.state.collect { show() } }
            // The checklist changes without telling us.
            while (true) {
                show()
                delay(2000)
            }
        }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) WatchCall.start(this)
    }

    override fun onPause() {
        refreshing?.cancel()
        super.onPause()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun show() {
        fun mark(ok: Boolean) = if (ok) "✓" else "✗"
        checks.text = listOf(
            if (app.phone.claudeInstalled) "✓  Claude app installed" else "✗  Claude app not installed",
            "${mark(app.phone.helperOn)}  Helper " + if (app.phone.helperOn) "on" else "off",
            if (app.car.connected()) "✓  Connected to Android Auto" else "–  Not connected to Android Auto",
        ).joinToString("\n")
        helperButton.visibility = if (app.phone.helperOn) View.GONE else View.VISIBLE
        val claude = talk.state.value
        val muse = app.muse.state.value
        // Whichever is doing something; otherwise whichever has something to say.
        val onMuse = claude.phase == Phase.IDLE && claude.detail.isEmpty() || muse.busy || muse.phase == Phase.STOPPING
        val state = if (onMuse) muse else claude
        val who = if (onMuse) "Muse" else "Claude"
        status.text = when (state.phase) {
            Phase.STARTING -> "Opening $who"
            Phase.TALKING -> "Talking to $who"
            Phase.STOPPING -> "Stopping $who"
            Phase.PROBLEM -> state.detail
            Phase.IDLE -> state.detail.ifEmpty { "Ready" }
        }
        testButton.text = if (claude.busy) "Stop" else "Talk to Claude"
        museButton.text = if (muse.busy) "Stop" else "Talk to Muse"
        watchResult.text = WatchCall.result
        watchResult.visibility = if (WatchCall.result.isEmpty()) View.GONE else View.VISIBLE
        watchButton.text = if (WatchCall.running) "Stop the test" else "Start the test"
        museButton.visibility = if (app.phone.museInstalled) View.VISIBLE else View.GONE
    }

    private fun pin(projects: List<Project>) {
        app.options.pinned = projects
        BriefingService.claudePinsChanged()
        showPins()
    }

    private fun showPins() {
        pins.removeAllViews()
        val onWatch = Project.onWatch(app.options.pinned, app.options.watch)
        for (project in app.options.pinned) {
            val watched = project.id == onWatch?.id
            pins.addView(text(project.name, bold = true))
            if (watched) pins.addView(quiet("Your watch opens this one"))
            pins.addView(
                LinearLayout(this).apply {
                    addView(button("Try it") { if (!talk.busy && !app.muse.busy) talk.start(fresh = true, project) })
                    addView(button("Unpin") { pin(app.options.pinned.filter { it.id != project.id }) })
                },
            )
            // on its own row: three buttons don't fit the cover screen with larger text
            pins.addView(
                button(if (watched) "Take off watch" else "Use on watch") {
                    app.options.watch = if (watched) "" else project.id
                    showPins()
                },
            )
        }
    }

    private fun share() {
        fun version(name: String) = app.phone.versionOf(name) ?: "not found"
        val report = """
            |Kookaburra ${version(packageName)}
            |Phone ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (${Build.ID})
            |Claude ${version(AndroidPhone.CLAUDE)}
            |Muse ${version(AndroidPhone.MUSE)}
            |Android Auto ${version(AndroidPhone.ANDROID_AUTO)}
            |Claude is the assistant: ${app.phone.claudeIsAssistant}
            |
            |
        """.trimMargin() + Report.text()
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report)
        startActivity(Intent.createChooser(send, "Share report"))
    }

    // ---- the house look: white cards, 20 / 15 / 13, one blue for actions ----

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun LinearLayout.card(title: String, content: LinearLayout.() -> Unit) {
        val card = column().apply {
            background = box(Color.WHITE, LINE, 8)
            setPadding(dp(16), dp(12), dp(16), dp(16))
            addView(text(title, 20, bold = true))
            content()
        }
        addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(12) })
    }

    private fun box(fill: Int, edge: Int, radius: Int) = GradientDrawable().apply {
        setColor(fill)
        setStroke(dp(1), edge)
        cornerRadius = dp(radius).toFloat()
    }

    private fun text(content: String, size: Int = 15, bold: Boolean = false) = TextView(this).apply {
        text = content
        textSize = size.toFloat()
        setTextColor(INK)
        setLineSpacing(0f, 1.25f)
        setPadding(0, dp(4), 0, dp(4))
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun quiet(content: String) = text(content, 13).apply { setTextColor(QUIET) }

    private fun button(label: String, main: Boolean = false, onClick: () -> Unit) = text(label).apply {
        gravity = Gravity.CENTER
        minHeight = dp(44)
        setPadding(dp(16), 0, dp(16), 0)
        background = if (main) box(ACTION, ACTION, 6) else box(Color.WHITE, LINE, 6)
        if (main) setTextColor(Color.WHITE)
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            topMargin = dp(8)
            bottomMargin = dp(4)
            marginEnd = dp(8)
        }
        setOnClickListener { onClick() }
    }

    private fun field(hint: String, type: Int) = EditText(this).apply {
        this.hint = hint
        inputType = InputType.TYPE_CLASS_TEXT or type
        textSize = 15f
        setTextColor(INK)
        setHintTextColor(QUIET)
        minHeight = dp(48)
    }

    private fun dp(value: Int) = Math.round(value * resources.displayMetrics.density)

    private companion object {
        const val PAGE = 0xFFF5F5F5.toInt()
        const val INK = 0xFF242424.toInt()
        const val QUIET = 0xFF616161.toInt()
        const val LINE = 0xFFD1D1D1.toInt()
        const val ACTION = 0xFF0F6CBD.toInt()
    }
}
