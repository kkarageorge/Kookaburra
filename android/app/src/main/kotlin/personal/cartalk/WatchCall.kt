package personal.cartalk

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telecom.CallAudioState
import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import personal.cartalk.core.Talk

/**
 * A TEST, not a feature: can Claude's live voice use the watch's microphone and speaker? The watch takes sound from the
 * phone only during a call, and Claude won't start voice mode during one (seen on KK's phone, 2-Jan-2027). So this first
 * opens the watch's microphone the way a voice assistant would, without a call. Then it uses a call of Kookaburra's own,
 * to nobody, in two orders: hang up and then start Claude, and Claude first and then the call. Nothing is dialled or recorded.
 * Main thread only.
 */
@Suppress("DEPRECATION") // the newer call-endpoint functions need Android 14
object WatchCall {
    private const val BLUETOOTH = "Bluetooth"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var call: Call? = null
    private var earlier = ""
    private var headsets: BluetoothHeadset? = null
    private var listening: BluetoothDevice? = null

    /** Set while the sound link to the watch is held open without a call. */
    private var keptOn: AudioManager? = null

    /** What to show, for the setup screen. */
    var result = ""
        private set
    val running get() = call != null || job?.isActive == true

    fun start(context: Context) {
        if (running) return
        earlier = ""
        val app = context.applicationContext
        job = scope.launch { run(app) }
    }

    fun stop(context: Context) {
        context.app.talk.stop()
        end("Test stopped")
    }

    private suspend fun run(context: Context) {
        val audio = context.getSystemService(AudioManager::class.java)
        val talk = context.app.talk

        // 1: the way a headset opens its microphone for a voice assistant. No call, so nothing for Claude to refuse.
        say("Try 1 of 3: asking the watch to listen")
        val asked = listen(context)
        val first = if (asked != null) asked else if (startClaude(talk)) microphone(audio) else "Claude didn't start"
        if (first == BLUETOOTH) return talkNow(talk, "Try 1 worked")
        earlier = "Try 1, as a voice assistant: $first. "
        stopListening()
        if (!quiet(talk)) return end("Claude didn't close")

        // 2: a call wakes the sound link to the watch. Hang up, and start Claude while the link may still be there.
        if (!callOnWatch(context)) return
        Report.add("Watch test 2: during the call, apps can use a Bluetooth microphone: ${bluetooth(audio) != null}")
        hangUp()
        delay(1000)
        val left = bluetooth(audio)
        val held = left != null && Build.VERSION.SDK_INT >= 31 && audio.setCommunicationDevice(left)
        if (held) keptOn = audio
        Report.add("Watch test 2: after the call, still there: ${left != null}, kept: $held")
        say("Try 2 of 3: the call is over. Starting Claude")
        val second = if (startClaude(talk)) microphone(audio) else "Claude didn't start"
        if (second == BLUETOOTH) return talkNow(talk, "Try 2 worked")
        earlier += "Try 2, hang up first: $second. "
        letGo()

        // 3: Claude won't start during a call, but may carry on when one opens.
        if (!talk.busy) {
            talk.start(fresh = true)
            if (!settled(talk)) return end("Try 3, Claude first: Claude didn't start")
        }
        say("Try 3 of 3: Claude is on. Opening the call")
        if (!callOnWatch(context)) return
        delay(5000) // time for Claude to pause, and for the helper to press "Tap to resume"
        val third = if (talk.busy) microphone(audio) else "Claude stopped"
        if (third == BLUETOOTH) return talkNow(talk, "Try 3 worked")
        talk.stop()
        end("Try 3, Claude first: $third")
    }

    private suspend fun talkNow(talk: Talk, words: String) {
        say("$words: Claude's microphone is over Bluetooth. Talk into the watch now")
        talk.state.first { !it.busy }
        end("$words, and Claude has stopped")
    }

    private suspend fun quiet(talk: Talk): Boolean {
        talk.stop()
        return withTimeoutOrNull(20000) { talk.state.first { !it.busy && it.phase != Talk.Phase.STOPPING } } != null
    }

    /** Null when the watch has opened its microphone link, otherwise why not. */
    @SuppressLint("MissingPermission") // a refusal is one of the answers
    private suspend fun listen(context: Context): String? {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return "no Bluetooth"
        adapter.getProfileProxy(
            context,
            object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) { headsets = proxy as BluetoothHeadset }
                override fun onServiceDisconnected(profile: Int) { headsets = null }
            },
            BluetoothProfile.HEADSET,
        )
        withTimeoutOrNull(4000) { while (headsets == null) delay(200) }
        val headsets = headsets ?: return "Bluetooth didn't answer"
        return try {
            val watch = headsets.connectedDevices.firstOrNull { it.isWatch(context) } ?: return "no watch connected for calls"
            if (!headsets.startVoiceRecognition(watch)) return "the watch refused"
            listening = watch
            withTimeoutOrNull(6000) { while (!headsets.isAudioConnected(watch)) delay(200) } ?: return "the watch's microphone didn't open"
            Report.add("Watch test 1: the watch's sound link is open")
            null
        } catch (e: SecurityException) {
            Report.add("Watch test 1: ${e.message}")
            "Android doesn't allow it"
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopListening() {
        val watch = listening ?: return
        listening = null
        try { headsets?.stopVoiceRecognition(watch) } catch (e: SecurityException) { Report.add("Watch test 1: ${e.message}") }
    }

    private suspend fun startClaude(talk: Talk): Boolean {
        talk.start(fresh = true)
        return settled(talk).also { if (it) delay(4000) } && talk.busy
    }

    private suspend fun settled(talk: Talk) =
        withTimeoutOrNull(40000) { talk.state.first { !it.busy || it.phase == Talk.Phase.TALKING } }?.busy == true

    /** Opens the call and moves its sound to the watch. If that fails, the test is over. */
    private suspend fun callOnWatch(context: Context): Boolean {
        val telecom = context.getSystemService(TelecomManager::class.java)
        val account = PhoneAccountHandle(ComponentName(context, WatchCallService::class.java), "watch-test")
        say("Opening a call to nobody")
        try {
            telecom.registerPhoneAccount(PhoneAccount.builder(account, "Kookaburra").setCapabilities(PhoneAccount.CAPABILITY_SELF_MANAGED).build())
            telecom.placeCall(
                Uri.fromParts(PhoneAccount.SCHEME_SIP, "watch-test", null),
                Bundle().apply { putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, account) },
            )
        } catch (e: RuntimeException) {
            return failed("Android wouldn't open the call: ${e.javaClass.simpleName}")
        }
        withTimeoutOrNull(5000) { while (call?.sound == null) delay(200) } ?: return failed("Android didn't open the call")
        val call = call ?: return failed("The call ended by itself")
        // the list of devices can arrive a moment after the call opens
        withTimeoutOrNull(4000) { while (call.sound?.supportedBluetoothDevices.orEmpty().none { it.isWatch(context) }) delay(200) }
        val devices = call.sound?.supportedBluetoothDevices.orEmpty()
        val watch = devices.firstOrNull { it.isWatch(context) }
        Report.add("Watch test: ${devices.size} Bluetooth devices for calls, a watch among them: ${watch != null}")
        if (watch == null) return failed("Android doesn't offer the watch for calls made by an app")
        call.requestBluetoothAudio(watch)
        withTimeoutOrNull(6000) { while (!call.onWatch(context)) delay(200) }
            ?: return failed("The watch is offered, but the sound didn't move to it")
        Report.add("Watch test: the call's sound is on the watch")
        return true
    }

    private fun failed(words: String): Boolean {
        end(words)
        return false
    }

    /** The Bluetooth microphone that Android offers to apps, if there is one. Away from calls it leaves the watch out. */
    private fun bluetooth(audio: AudioManager) =
        if (Build.VERSION.SDK_INT < 31) null
        else audio.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET }

    /** Which microphone is in use. Android says so without showing what is recorded, or by which app. */
    private fun microphone(audio: AudioManager) =
        when (val type = audio.activeRecordingConfigurations.firstOrNull()?.audioDevice?.type) {
            null -> "Claude's microphone was closed"
            AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Claude used the phone's microphone"
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET -> BLUETOOTH
            else -> "Claude's microphone was type $type"
        }

    internal fun opened(new: Call) { call = new }

    internal fun closed(old: Call) {
        if (call !== old) return
        call = null
        if (job?.isActive == true) say("The call ended by itself")
        job?.cancel()
    }

    private fun end(words: String) {
        say(words)
        hangUp()
        letGo()
        stopListening()
        job?.cancel()
    }

    private fun letGo() {
        if (Build.VERSION.SDK_INT >= 31) keptOn?.clearCommunicationDevice()
        keptOn = null
    }

    private fun hangUp() {
        val open = call
        call = null
        open?.setDisconnected(DisconnectCause(DisconnectCause.LOCAL))
        open?.destroy()
    }

    private fun say(words: String) {
        result = earlier + words
        Report.add("Watch test: $words")
    }

    @SuppressLint("MissingPermission") // asked for before the test starts; without it nothing counts as a watch
    private fun BluetoothDevice.isWatch(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 31 && context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return false
        return bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.WEARABLE || name.orEmpty().contains("watch", ignoreCase = true)
    }

    internal class Call : Connection() {
        var sound: CallAudioState? = null
            private set

        init {
            connectionProperties = PROPERTY_SELF_MANAGED
            audioModeIsVoip = true
        }

        fun onWatch(context: Context) =
            sound?.let { it.route == CallAudioState.ROUTE_BLUETOOTH && it.activeBluetoothDevice?.isWatch(context) == true } ?: false

        @Deprecated("Deprecated in Java")
        override fun onCallAudioStateChanged(state: CallAudioState) { sound = state }

        // hung up on the watch, or by a real call coming in
        override fun onDisconnect() = finish()
        override fun onAbort() = finish()

        private fun finish() {
            setDisconnected(DisconnectCause(DisconnectCause.LOCAL))
            destroy()
            Handler(Looper.getMainLooper()).post { closed(this) }
        }
    }
}

/** Android asks this for the call that [WatchCall] opens. No other app can. */
class WatchCallService : ConnectionService() {
    override fun onCreateOutgoingConnection(account: PhoneAccountHandle?, request: ConnectionRequest?): Connection =
        WatchCall.Call().also {
            it.setInitializing()
            it.videoState = VideoProfile.STATE_AUDIO_ONLY
            it.setActive()
            WatchCall.opened(it)
        }

    override fun onCreateOutgoingConnectionFailed(account: PhoneAccountHandle?, request: ConnectionRequest?) {
        Report.add("Watch test: Android refused the call")
    }
}
