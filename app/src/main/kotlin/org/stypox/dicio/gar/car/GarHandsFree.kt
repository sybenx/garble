package org.stypox.dicio.gar.car

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import org.stypox.dicio.gar.conversation.GarContinuedListening

/**
 * GAR, gar/DESIGN.md "Driving and Bluetooth hands-free". The call-style Bluetooth link (HFP
 * voice recognition, an SCO audio connection) to a car, a headset or earbuds: while a session
 * holds it, Garble listens on the device's mic and speaks over its call channel, which cuts in
 * over whatever the car plays. [GarLinkPlan] decides when; this object opens and closes it.
 *
 * Opening asks the hands-free profile to start voice recognition on the device
 * (`BluetoothHeadset.startVoiceRecognition`). That is also how Garble accepts a press of the
 * car's voice button, which Android passes on as `VOICE_COMMAND` and gives the app 5 s to accept.
 * Once the device's audio connects, Android makes it the call route by itself, so the mic records
 * from the device. If the profile refuses, Garble asks for the device as the communication device
 * instead (Android 12 on) or for a plain SCO connection (before). While open it holds transient
 * audio focus, so music apps pause and resume after.
 *
 * Without a hands-free device, or without the Bluetooth permission, nothing here does anything
 * and every caller takes its old path. Thread-safe.
 */
@SuppressLint("MissingPermission") // every Bluetooth call checks hasPermission() first
object GarHandsFree {
    private const val TAG = "GarHandsFree"

    private val lock = Object()
    private val plan = GarLinkPlan()
    private var appContext: Context? = null
    private var handler: Handler? = null
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var headset: BluetoothHeadset? = null

    /** What [open] did, so that [close] undoes exactly that. Handler thread only. */
    private var opened: Opened? = null
    private var focus: AudioFocusRequest? = null

    @Volatile
    private var linkAddress: String? = null

    /** Run once the link is up or given up on; under [lock]. */
    private val whenSettled = ArrayList<() -> Unit>()

    /** A skill wants the phone's own mic and speaker (see [standDown]). */
    @Volatile
    private var standingDown = false

    /** Stops listening and speaking; set by the evaluator. */
    @Volatile
    var onStopSession: () -> Unit = {}

    private class Opened(
        val device: BluetoothDevice,
        val voiceRecognition: Boolean,
        val communicationDevice: Boolean,
        val legacySco: Boolean,
    )

    /** From `App.onCreate`. Listens for hands-free devices and their audio. */
    fun install(context: Context) {
        synchronized(lock) {
            if (appContext != null) return
            appContext = context.applicationContext
        }
        val app = context.applicationContext
        handler = Handler(HandlerThread("GarHandsFree").apply { start() }.looper)
        try {
            app.getSystemService(BluetoothManager::class.java)?.adapter?.getProfileProxy(
                app,
                object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                        headset = proxy as? BluetoothHeadset
                    }

                    override fun onServiceDisconnected(profile: Int) {
                        headset = null
                    }
                },
                BluetoothProfile.HEADSET,
            )
        } catch (e: RuntimeException) {
            Log.w(TAG, "No hands-free profile", e)
        }
        val filter = IntentFilter().apply {
            addAction(BluetoothHeadset.ACTION_AUDIO_STATE_CHANGED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(
            app, receiver, filter, null, handler, ContextCompat.RECEIVER_EXPORTED,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            app.getSystemService(AudioManager::class.java)
                ?.addOnModeChangedListener({ it.run() }) { mode ->
                    if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_RINGTONE ||
                        mode == AudioManager.MODE_CALL_SCREENING
                    ) {
                        apply(synchronized(lock) { plan.callStarted() })
                    }
                }
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val device = deviceOf(intent) ?: return
            val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
            val ours = device.address == linkAddress
            when (intent.action) {
                BluetoothHeadset.ACTION_AUDIO_STATE_CHANGED -> when (state) {
                    BluetoothHeadset.STATE_AUDIO_CONNECTED -> if (ours) settle { plan.linkUp() }
                    BluetoothHeadset.STATE_AUDIO_DISCONNECTED -> if (ours) lost("audio")
                }
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED ->
                    if (ours && state == BluetoothProfile.STATE_DISCONNECTED) lost("disconnected")
            }
        }
    }

    private fun deviceOf(intent: Intent): BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }

    private fun lost(why: String) {
        val steps = synchronized(lock) {
            if (plan.state == LinkState.CLOSED) return
            Log.i(TAG, "The link went away ($why)")
            plan.linkLost().also { settleLocked() }
        }
        apply(steps)
    }

    // ---- holders ------------------------------------------------------------------------------

    fun hold(holder: LinkHolder) {
        if (appContext == null) return
        apply(synchronized(lock) { plan.hold(holder, now()) })
    }

    fun drop(holder: LinkHolder) {
        if (appContext == null) return
        apply(synchronized(lock) { plan.drop(holder, now()) })
    }

    /** Speech recognition's state changed: busy holds the link. */
    fun sttBusy(busy: Boolean) = if (busy) hold(LinkHolder.STT) else drop(LinkHolder.STT)

    /**
     * The car's voice button was pressed: open the link now, which accepts the press within the
     * car's 5 s, and let the session that follows keep it.
     */
    fun buttonPressed() {
        hold(LinkHolder.BUTTON)
        drop(LinkHolder.BUTTON)
    }

    /**
     * For the mic, on the capture thread: holds the link for the capture and waits for it up to
     * [GarLinkPlan.WAIT_MILLIS] from when it was asked for. Returns the device's mic when the link
     * is up, null to record from the phone as always. Pair with [captureEnded].
     */
    fun captureStarting(): AudioDeviceInfo? {
        if (appContext == null || !anyDevice()) return null
        hold(LinkHolder.CAPTURE)
        synchronized(lock) {
            while (true) {
                val left = plan.waitLeft(now())
                if (left <= 0) break
                lock.wait(left)
            }
            plan.waitExpired(now())
            if (plan.state != LinkState.UP) return null
        }
        return linkInput()
    }

    fun captureEnded() = drop(LinkHolder.CAPTURE)

    /**
     * For speech: when a hands-free device is connected, holds the link for speech and runs
     * [speak] on the main thread once it is up (with true: say it on the call channel) or given
     * up on (false). Without one, runs [speak] right away with false and holds nothing.
     */
    fun beforeSpeech(speak: (overLink: Boolean) -> Unit) {
        if (appContext == null || !anyDevice()) {
            speak(false)
            return
        }
        hold(LinkHolder.SPEECH)
        whenSettled { speak(linkUp) }
    }

    fun speechEnded() = drop(LinkHolder.SPEECH)

    /** Whether the link is up right now. */
    val linkUp: Boolean
        get() = synchronized(lock) { plan.state == LinkState.UP }

    /**
     * Plays a start or end sound over the link when a hands-free device is connected (after the
     * link is up, so it is heard in the car), and returns true; false when there is none, and the
     * caller plays it as always.
     */
    fun playEarcon(context: Context, resid: Int, fallback: AudioAttributes): Boolean {
        if (appContext == null || !anyDevice()) return false
        hold(LinkHolder.EARCON)
        whenSettled {
            val attributes = if (linkUp) callAttributes() else fallback
            val player = try {
                MediaPlayer.create(context, resid, attributes, 0)
            } catch (e: RuntimeException) {
                null
            }
            if (player == null) {
                drop(LinkHolder.EARCON)
            } else {
                player.setVolume(0.75f, 0.75f)
                player.setOnCompletionListener {
                    it.release()
                    drop(LinkHolder.EARCON)
                }
                player.start()
            }
        }
        return true
    }

    /**
     * The song skill listens to the music playing: for a moment no link, so the music isn't
     * paused and the phone's mic hears it. [standingDown] false again ends it.
     */
    fun standDown(down: Boolean) {
        standingDown = down
        if (down) apply(synchronized(lock) { plan.callStarted().filter { it is LinkStep.Close } })
    }

    // ---- what is connected --------------------------------------------------------------------

    /** The devices connected over the hands-free profile, with what they are. */
    fun devices(): List<HandsFreeDevice> {
        val context = appContext ?: return listOf()
        val headset = headset ?: return listOf()
        if (!hasPermission(context)) return listOf()
        return try {
            val marked = GarCarLock.markedCars
            headset.connectedDevices.map {
                HandsFreeDevice(
                    address = it.address,
                    kind = GarCarRules.kindOfClass(it.bluetoothClass?.deviceClass),
                    markedCar = it.address in marked,
                )
            }
        } catch (e: RuntimeException) {
            listOf()
        }
    }

    private fun anyDevice(): Boolean = devices().isNotEmpty()

    /** Driving mode is on: a car is connected (gar/DESIGN.md, "Driving mode"). */
    fun driving(): Boolean = GarCarRules.driving(devices())

    fun markedCarConnected(): Boolean = GarCarRules.markedCarConnected(devices())

    private fun hasPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED

    // ---- steps --------------------------------------------------------------------------------

    private fun apply(steps: List<LinkStep>) {
        val handler = handler ?: return
        for (step in steps) {
            when (step) {
                LinkStep.Open -> handler.post { open() }
                is LinkStep.ScheduleClose -> {
                    handler.removeCallbacksAndMessages(CLOSE)
                    handler.postAtTime(
                        { apply(synchronized(lock) { plan.closeDue(now()) }) },
                        CLOSE,
                        step.atMillis,
                    )
                }
                LinkStep.CancelClose -> handler.removeCallbacksAndMessages(CLOSE)
                LinkStep.Close -> handler.post { close() }
                LinkStep.StopSession -> main.post { onStopSession() }
            }
        }
    }

    private val CLOSE = Any()

    private fun open() {
        val context = appContext ?: return
        val audio = context.getSystemService(AudioManager::class.java)
        val devices = devices()
        val choice = GarCarRules.chooseLink(
            LinkFacts(
                devices = devices,
                activeAddress = null,
                inCall = GarContinuedListening.inCall(context),
                standDown = standingDown,
            )
        )
        val headset = headset
        val device = (choice as? LinkChoice.Link)?.let { link ->
            try {
                headset?.connectedDevices?.firstOrNull { it.address == link.address }
            } catch (e: RuntimeException) {
                null
            }
        }
        if (headset == null || device == null || audio == null) {
            Log.d(TAG, "Phone mic: $choice")
            settle { plan.refused() }
            return
        }
        // the plan was closed meanwhile (a call): don't open
        if (synchronized(lock) { plan.state != LinkState.OPENING }) return

        requestFocus(audio)
        linkAddress = device.address
        val voiceRecognition = try {
            headset.startVoiceRecognition(device)
        } catch (e: RuntimeException) {
            Log.w(TAG, "startVoiceRecognition failed", e)
            false
        }
        var communicationDevice = false
        var legacySco = false
        if (!voiceRecognition) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val sco = audio.availableCommunicationDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO && it.address == device.address
                }
                communicationDevice = sco != null && audio.setCommunicationDevice(sco)
            } else {
                @Suppress("DEPRECATION")
                try {
                    audio.startBluetoothSco()
                    audio.isBluetoothScoOn = true
                    legacySco = true
                } catch (e: RuntimeException) {
                    Log.w(TAG, "startBluetoothSco failed", e)
                }
            }
        }
        if (!voiceRecognition && !communicationDevice && !legacySco) {
            Log.i(TAG, "The device didn't take the link, phone mic")
            linkAddress = null
            abandonFocus(audio)
            settle { plan.refused() }
            return
        }
        opened = Opened(device, voiceRecognition, communicationDevice, legacySco)
        Log.i(TAG, "Opening the link (voice recognition $voiceRecognition)")
        val up = try {
            headset.isAudioConnected(device)
        } catch (e: RuntimeException) {
            false
        }
        if (up) {
            settle { plan.linkUp() }
        } else {
            handler?.postDelayed({ settle { plan.waitExpired(now()) } }, GarLinkPlan.WAIT_MILLIS)
        }
    }

    private fun close() {
        val context = appContext ?: return
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        val opened = opened ?: return
        this.opened = null
        linkAddress = null
        Log.i(TAG, "Closing the link")
        try {
            if (opened.voiceRecognition) headset?.stopVoiceRecognition(opened.device)
            if (opened.communicationDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audio.clearCommunicationDevice()
            }
            if (opened.legacySco) {
                @Suppress("DEPRECATION")
                audio.isBluetoothScoOn = false
                @Suppress("DEPRECATION")
                audio.stopBluetoothSco()
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Closing the link failed", e)
        }
        abandonFocus(audio)
        // a session that waited for the link isn't left waiting
        synchronized(lock) { settleLocked() }
    }

    private fun requestFocus(audio: AudioManager) {
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setOnAudioFocusChangeListener { }
            .build()
        focus = request
        audio.requestAudioFocus(request)
    }

    private fun abandonFocus(audio: AudioManager) {
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = null
    }

    /** The device's mic, for `AudioRecord.setPreferredDevice`. */
    private fun linkInput(): AudioDeviceInfo? {
        val address = linkAddress ?: return null
        val audio = appContext?.getSystemService(AudioManager::class.java) ?: return null
        return audio.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO && it.address == address
        } ?: audio.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        }
    }

    /** Speech and sounds on the call channel, which the link carries. */
    fun callAttributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    // ---- waiting ------------------------------------------------------------------------------

    /** Runs [change] on the plan, then wakes whatever waits for the link. */
    private fun settle(change: () -> Unit) {
        synchronized(lock) {
            change()
            settleLocked()
        }
    }

    /** Under [lock]: wakes the capture and runs [whenSettled] unless the link is still opening. */
    private fun settleLocked() {
        lock.notifyAll()
        if (plan.state == LinkState.OPENING) return
        val toRun = ArrayList(whenSettled)
        whenSettled.clear()
        toRun.forEach { main.post(it) }
    }

    /** Runs [action] on the main thread once the link isn't opening any more. */
    private fun whenSettled(action: () -> Unit) {
        synchronized(lock) {
            if (plan.state == LinkState.OPENING) {
                whenSettled += action
                // never wait longer than the plan does, even if no answer comes
                handler?.postDelayed({ settle { plan.waitExpired(now()) } }, GarLinkPlan.WAIT_MILLIS)
                return
            }
        }
        main.post(action)
    }

    private fun now(): Long = SystemClock.uptimeMillis()
}
