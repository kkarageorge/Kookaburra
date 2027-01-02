package personal.cartalk

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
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

/**
 * A TEST, not a feature: can Claude's live voice use the watch's microphone and speaker? The watch takes sound from the
 * phone only during a call. So this opens a call of Kookaburra's own, to nobody, asks Android to send its sound to the
 * watch, and then starts Claude. Claude may ignore that, or pause because of the call. Nothing is dialled or recorded.
 * Main thread only.
 */
@Suppress("DEPRECATION") // the newer call-endpoint functions need Android 14
object WatchCall {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var call: Call? = null

    /** What to show, for the setup screen. */
    var result = ""
        private set
    val running get() = call != null || job?.isActive == true

    fun start(context: Context) {
        if (running) return
        val app = context.applicationContext
        val telecom = app.getSystemService(TelecomManager::class.java)
        val account = PhoneAccountHandle(ComponentName(app, WatchCallService::class.java), "watch-test")
        say("Opening a call to nobody")
        try {
            telecom.registerPhoneAccount(PhoneAccount.builder(account, "Kookaburra").setCapabilities(PhoneAccount.CAPABILITY_SELF_MANAGED).build())
            telecom.placeCall(
                Uri.fromParts(PhoneAccount.SCHEME_SIP, "watch-test", null),
                Bundle().apply { putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, account) },
            )
        } catch (e: RuntimeException) {
            return say("Android wouldn't open the call: ${e.javaClass.simpleName}")
        }
        job = scope.launch { run(app) }
    }

    fun stop(context: Context) {
        context.app.talk.stop()
        end("Test stopped")
    }

    private suspend fun run(context: Context) {
        withTimeoutOrNull(5000) { while (call?.sound == null) delay(200) } ?: return end("Android didn't open the call")
        val call = call ?: return end("The call ended by itself")
        // the list of devices can arrive a moment after the call opens
        withTimeoutOrNull(4000) { while (call.sound?.supportedBluetoothDevices.orEmpty().none { it.isWatch(context) }) delay(200) }
        val devices = call.sound?.supportedBluetoothDevices.orEmpty()
        val watch = devices.firstOrNull { it.isWatch(context) }
        Report.add("Watch test: ${devices.size} Bluetooth devices for calls, a watch among them: ${watch != null}")
        if (watch == null) return end("Android doesn't offer the watch for calls made by an app")
        call.requestBluetoothAudio(watch)
        withTimeoutOrNull(6000) { while (!call.onWatch(context)) delay(200) } ?: return end("The watch is offered, but the sound didn't move to it")
        say("The sound is on the watch. Starting Claude")
        val talk = context.app.talk
        talk.start(fresh = true)
        val started = withTimeoutOrNull(40000) { talk.state.first { !it.busy || it.phase == personal.cartalk.core.Talk.Phase.TALKING } }
        if (started?.busy != true) return end("Claude didn't start during the call")
        delay(3000)
        say("Talk into the watch now. Call sound on the watch: ${if (call.onWatch(context)) "yes" else "no"}. Claude's microphone: ${microphone(context)}")
        talk.state.first { !it.busy }
        end("Test over")
    }

    /** Which microphone is in use. Android says so without showing what is recorded, or by which app. */
    private fun microphone(context: Context) =
        when (val type = context.getSystemService(AudioManager::class.java).activeRecordingConfigurations.firstOrNull()?.audioDevice?.type) {
            null -> "closed"
            AudioDeviceInfo.TYPE_BUILTIN_MIC -> "the phone's"
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET -> "over Bluetooth"
            else -> "type $type"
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
        val open = call
        call = null
        open?.setDisconnected(DisconnectCause(DisconnectCause.LOCAL))
        open?.destroy()
        job?.cancel()
    }

    private fun say(words: String) {
        result = words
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
