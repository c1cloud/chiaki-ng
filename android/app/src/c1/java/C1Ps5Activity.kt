package com.c1cloudstation.ps5

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.MediaCodecList
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import android.widget.FrameLayout
import com.metallic.chiaki.lib.Codec
import com.metallic.chiaki.lib.ConnectInfo
import com.metallic.chiaki.lib.ConnectVideoProfile
import com.metallic.chiaki.lib.ControllerState
import com.metallic.chiaki.lib.DiscoveryService
import com.metallic.chiaki.lib.LoginPinRequestEvent
import com.metallic.chiaki.lib.QuitEvent
import com.metallic.chiaki.lib.Session
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.UUID
import java.util.concurrent.Executors
import java.util.function.Consumer

/** Full-screen native player. Pass the lease in memory so Android never persists its keys. */
class C1Ps5Activity : Activity(), SurfaceHolder.Callback {
    private class Launch(val id: String, val host: String, val registration: ByteArray,
                         val key: ByteArray, val completion: Consumer<String?>, val language: String) {
        val token = UUID.randomUUID().toString()
        var activity: C1Ps5Activity? = null
        fun clear() { registration.fill(0); key.fill(0) }
    }

    companion object {
        private const val LAUNCH_TOKEN = "com.c1cloudstation.ps5.LAUNCH_TOKEN"
        private var pending: Launch? = null
        @JvmStatic @JvmOverloads fun open(host: Activity, id: String, address: String, registration: ByteArray,
                           key: ByteArray, completion: Consumer<String?>,
                           language: String = host.resources.configuration.locales[0].language) {
            check(pending == null)
            val launch = Launch(id, address, registration.copyOf(), key.copyOf(), completion, language)
            pending = launch
            try { host.startActivity(Intent(host, C1Ps5Activity::class.java).putExtra(LAUNCH_TOKEN, launch.token)) }
            catch (error: Exception) { pending = null; launch.clear(); throw error }
        }

        /** A hardware HEVC decoder (software ones are too slow for 60 fps on phones). */
        private fun hardwareHevc(): Boolean = try {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
                !info.isEncoder && info.supportedTypes.any { it.equals("video/hevc", true) } &&
                    (if (Build.VERSION.SDK_INT >= 29) info.isHardwareAccelerated
                     else !info.name.startsWith("OMX.google.") && !info.name.startsWith("c2.android."))
            }
        } catch (_: Exception) { false }

        /**
         * 720p60 fits a phone screen and keeps decode cheap. HEVC gives the same picture at ~70% of the
         * H.264 bitrate, so fewer packets are lost on home internet through the shop tunnel.
         * Metered or slow links get a lower bitrate rather than a stream that stalls.
         */
        internal fun profileFor(context: Context): ConnectVideoProfile {
            val hevc = hardwareHevc()
            val manager = context.getSystemService(ConnectivityManager::class.java)
            val caps = manager?.getNetworkCapabilities(manager.activeNetwork)
            val metered = manager?.isActiveNetworkMetered ?: true
            val downKbps = caps?.linkDownstreamBandwidthKbps ?: 0
            val slow = metered || (downKbps in 1 until 30000)
            val bitrate = when {
                hevc && slow -> 5000
                hevc -> 7500
                slow -> 7000
                else -> 10000
            }
            return ConnectVideoProfile(1280, 720, 60, bitrate, if (hevc) Codec.CODEC_H265 else Codec.CODEC_H264)
        }

        @JvmStatic fun stop(id: String) {
            val launch = pending?.takeIf { it.id == id } ?: return
            val activity = launch.activity
            if (activity == null) {
                pending = null
                launch.clear()
                launch.completion.accept(null)
            } else {
                activity.finishStream(null)
            }
        }
    }

    private var launch: Launch? = null
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val controller = ControllerState()
    private var touchController = ControllerState()
    private lateinit var hud: C1Ps5Hud
    private var session: Session? = null
    private var sessionStarted = false
    private var started = false
    private var hatButtons = 0U
    private var wifiLock: WifiManager.WifiLock? = null
    @Volatile private var closing = false
    @Volatile private var frameProbePending = false
    @Volatile private var framesToSurface = 0
    private var frameWatchdog: C1Ps5FrameWatchdog? = null
    private val checkFrames = object : Runnable {
        override fun run() {
            val watchdog = frameWatchdog ?: return
            if (closing) return
            if (watchdog.stalled(SystemClock.elapsedRealtime(), framesToSurface)) {
                finishStream("ps5_video_stalled")
                return
            }
            // Poll on the session worker so native pointer reads cannot race disposal.
            if (!frameProbePending) {
                frameProbePending = true
                worker.execute {
                    try {
                        if (!closing) framesToSurface = session?.framesToSurface() ?: 0
                    } finally {
                        frameProbePending = false
                    }
                }
            }
            main.postDelayed(this, 1_000)
        }
    }

    /** Keep Wi-Fi out of power save while streaming: power-save naps show up as stutter. */
    @Suppress("DEPRECATION")
    private fun holdWifi() {
        if (wifiLock != null) return
        val wifi = applicationContext.getSystemService(WifiManager::class.java) ?: return
        val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                   else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wifiLock = try {
            wifi.createWifiLock(mode, "C1:ps5").apply { setReferenceCounted(false); acquire() }
        } catch (_: Exception) { null }
    }

    private fun releaseWifi() {
        try { wifiLock?.takeIf { it.isHeld }?.release() } catch (_: Exception) {}
        wifiLock = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(null)
        val args = pending
        if (args == null || args.token != intent.getStringExtra(LAUNCH_TOKEN) || args.activity != null) {
            finish()
            return
        }
        args.activity = this
        launch = args
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_SECURE)
        // Steady clocks instead of boost-then-throttle: fewer frame-time spikes during long sessions.
        if (Build.VERSION.SDK_INT >= 24) try { window.setSustainedPerformanceMode(true) } catch (_: Exception) {}
        holdWifi()
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION)
        val content = FrameLayout(this)
        val video = SurfaceView(this)
        video.holder.addCallback(this)
        content.addView(video, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        content.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            val width = right - left
            val height = bottom - top
            if (width <= 0 || height <= 0 || (width == oldRight - oldLeft && height == oldBottom - oldTop)) return@addOnLayoutChangeListener
            val videoWidth = minOf(width, height * 16 / 9)
            val videoHeight = minOf(height, width * 9 / 16)
            video.layoutParams = FrameLayout.LayoutParams(videoWidth, videoHeight, Gravity.CENTER)
        }
        hud = C1Ps5Hud(this, args.language, { state -> touchController = state; sendInput() }) { finishStream("ps5_customer_end") }
        content.addView(hud, FrameLayout.LayoutParams(-1, -1))
        setContentView(content)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        val args = launch ?: return
        if (started || closing) return
        started = true
        val surface = holder.surface
        worker.execute {
            try {
                if (!wakeAndWait(args) || closing) return@execute
                main.post {
                    if (!closing) {
                        frameWatchdog = C1Ps5FrameWatchdog(SystemClock.elapsedRealtime())
                        main.post(checkFrames)
                    }
                }
                val profile = profileFor(this)
                val stream = Session(ConnectInfo(true, args.host, args.registration, args.key, profile), null, false)
                session = stream
                args.clear()
                stream.eventCallback = { event ->
                    if (event is QuitEvent || event is LoginPinRequestEvent) runOnUiThread { finishStream("ps5_stream_failed") }
                }
                stream.setSurface(surface)
                if (closing) return@execute
                sessionStarted = stream.start().isSuccess
                if (!sessionStarted) runOnUiThread { finishStream("ps5_stream_failed") }
            } catch (_: Exception) {
                runOnUiThread { finishStream("ps5_stream_failed") }
            } catch (_: LinkageError) {
                runOnUiThread { finishStream("ps5_stream_failed") }
            }
        }
    }

    private fun wakeAndWait(args: Launch): Boolean {
        val credential = args.registration.toString(Charsets.ISO_8859_1).take(8)
            .takeWhile { it.digitToIntOrNull(16) != null }.toULongOrNull(16)
        val query = "SRCH * HTTP/1.1\ndevice-discovery-protocol-version:00030010\n".toByteArray()
        val address = InetAddress.getByName(args.host)
        val deadline = android.os.SystemClock.elapsedRealtime() + 75000
        var lastWake = -10000L
        DatagramSocket().use { socket ->
            socket.connect(address, 9302)
            socket.soTimeout = 1000
            while (!closing && android.os.SystemClock.elapsedRealtime() < deadline) {
                val packet = DatagramPacket(ByteArray(512), 512)
                try {
                    socket.send(DatagramPacket(query, query.size))
                    socket.receive(packet)
                    if (String(packet.data, 0, packet.length, Charsets.US_ASCII).startsWith("HTTP/1.1 200")) return true
                } catch (_: java.io.IOException) {
                    // An asleep console may miss discovery while it wakes up.
                }
                val now = android.os.SystemClock.elapsedRealtime()
                if (credential != null && now - lastWake >= 8000) {
                    DiscoveryService.wakeup(null, args.host, credential, true)
                    lastWake = now
                }
                Thread.sleep(500)
            }
        }
        if (!closing) runOnUiThread { finishStream("ps5_stream_failed") }
        return false
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
    override fun surfaceDestroyed(holder: SurfaceHolder) { if (started) finishStream(null) }
    override fun onStop() { finishStream(null); super.onStop() }
    @Deprecated("Android system back")
    override fun onBackPressed() {
        if (!::hud.isInitialized || !hud.dismissEditor()) finishStream(null)
    }

    private fun finishStream(error: String?) {
        if (closing) return
        closing = true
        main.removeCallbacks(checkFrames)
        frameWatchdog = null
        releaseWifi()
        val args = launch
        launch = null
        worker.execute {
            args?.clear()
            try {
                if (sessionStarted) session?.stop()
                session?.dispose(sessionStarted)
            } catch (_: Exception) {
            } finally {
                session = null
            }
        }
        worker.shutdown()
        // Native work can wait forever on a codec. Return to the lease UI from
        // the main thread even if the old player is still cleaning up.
        if (pending === args) pending = null
        args?.completion?.accept(error)
        if (!isFinishing) finish()
    }

    private fun button(mask: UInt, pressed: Boolean) {
        controller.buttons = if (pressed) controller.buttons or mask else controller.buttons and mask.inv()
        sendInput()
    }

    private fun sendInput() {
        if (closing) return
        val state = controller.copy(buttons = controller.buttons or hatButtons) or touchController
        worker.execute { if (!closing) session?.setControllerState(state) }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val mask = when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> ControllerState.BUTTON_CROSS
            KeyEvent.KEYCODE_BUTTON_B -> ControllerState.BUTTON_MOON
            KeyEvent.KEYCODE_BUTTON_X -> ControllerState.BUTTON_BOX
            KeyEvent.KEYCODE_BUTTON_Y -> ControllerState.BUTTON_PYRAMID
            KeyEvent.KEYCODE_BUTTON_L1 -> ControllerState.BUTTON_L1
            KeyEvent.KEYCODE_BUTTON_R1 -> ControllerState.BUTTON_R1
            KeyEvent.KEYCODE_BUTTON_THUMBL -> ControllerState.BUTTON_L3
            KeyEvent.KEYCODE_BUTTON_THUMBR -> ControllerState.BUTTON_R3
            KeyEvent.KEYCODE_BUTTON_START -> ControllerState.BUTTON_OPTIONS
            KeyEvent.KEYCODE_BUTTON_SELECT -> ControllerState.BUTTON_SHARE
            KeyEvent.KEYCODE_BUTTON_MODE -> ControllerState.BUTTON_PS
            KeyEvent.KEYCODE_DPAD_LEFT -> ControllerState.BUTTON_DPAD_LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> ControllerState.BUTTON_DPAD_RIGHT
            KeyEvent.KEYCODE_DPAD_UP -> ControllerState.BUTTON_DPAD_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> ControllerState.BUTTON_DPAD_DOWN
            else -> return super.dispatchKeyEvent(event)
        }
        button(mask, event.action == KeyEvent.ACTION_DOWN)
        return true
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (!event.isFromSource(InputDevice.SOURCE_JOYSTICK)) return super.onGenericMotionEvent(event)
        fun stick(axis: Int) = (event.getAxisValue(axis).coerceIn(-1f, 1f) * 32767).toInt().toShort()
        fun trigger(axis: Int) = (event.getAxisValue(axis).coerceIn(0f, 1f) * 255).toInt().toUByte()
        val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        hatButtons = when {
            hatX < -.5f -> ControllerState.BUTTON_DPAD_LEFT
            hatX > .5f -> ControllerState.BUTTON_DPAD_RIGHT
            else -> 0U
        } or when {
            hatY < -.5f -> ControllerState.BUTTON_DPAD_UP
            hatY > .5f -> ControllerState.BUTTON_DPAD_DOWN
            else -> 0U
        }
        controller.leftX = stick(MotionEvent.AXIS_X)
        controller.leftY = stick(MotionEvent.AXIS_Y)
        controller.rightX = stick(MotionEvent.AXIS_Z)
        controller.rightY = stick(MotionEvent.AXIS_RZ)
        controller.l2State = maxOf(trigger(MotionEvent.AXIS_LTRIGGER), trigger(MotionEvent.AXIS_BRAKE))
        controller.r2State = maxOf(trigger(MotionEvent.AXIS_RTRIGGER), trigger(MotionEvent.AXIS_GAS))
        sendInput()
        return true
    }
}
