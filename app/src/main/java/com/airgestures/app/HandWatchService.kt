package com.airgestures.app

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.camera2.CaptureRequest
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import android.util.Size
import android.view.OrientationEventListener
import android.view.Surface
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What the service is doing right now. The hand itself changes every frame, so it is kept apart. */
data class WatchState(
    val running: Boolean = false,
    val ready: Boolean = false,
    /** Set for a moment after a gesture triggers. */
    val triggered: Gesture? = null,
    val message: String? = null,
    val error: String? = null,
)

/**
 * Watches the front camera for hand gestures while the phone is unlocked, including when other
 * apps are open. Frames are read, turned into 21 points and dropped: nothing is stored.
 */
class HandWatchService : LifecycleService() {

    private val engine = GestureEngine()
    private val store by lazy { SettingsStore.get(this) }
    private val actions by lazy { ActionRunner(this) }
    private val pill by lazy { StatusPill(this) }
    private val pointer = PointerOverlay()
    private val vibrator by lazy { getSystemService(Vibrator::class.java) }

    /** Owns the model, which is not thread-safe. */
    private lateinit var worker: ExecutorService
    private var landmarker: HandLandmarker? = null
    private var lastHandAt = 0L
    private var pointerShown = false

    /** Until when the last triggered gesture stays on the app's own screen. */
    @Volatile private var messageUntil = 0L

    private var camera: ProcessCameraProvider? = null
    private var analysis: ImageAnalysis? = null
    private var watching = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = when (intent.action) {
            Intent.ACTION_SCREEN_OFF -> pauseCamera()
            else -> resumeCamera()
        }
    }

    /** Keeps the hand upright in the frame when the phone is held sideways. */
    private val orientation by lazy {
        object : OrientationEventListener(this) {
            override fun onOrientationChanged(degrees: Int) {
                if (degrees == ORIENTATION_UNKNOWN) return
                val rotation = when (degrees) {
                    in 45..134 -> Surface.ROTATION_270
                    in 135..224 -> Surface.ROTATION_180
                    in 225..314 -> Surface.ROTATION_90
                    else -> Surface.ROTATION_0
                }
                analysis?.let { if (it.targetRotation != rotation) it.targetRotation = rotation }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!watching && enterForeground()) startWatching()
        // Android will not let a restarted service reopen the camera, so do not ask to be restarted.
        return START_NOT_STICKY
    }

    private fun enterForeground(): Boolean = try {
        val type = if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), type)
        true
    } catch (e: RuntimeException) { // Camera permission revoked, or started from the background.
        fail("Android did not allow camera access. Open the app and start again.", e)
        false
    }

    private fun startWatching() {
        watching = true
        mutableState.value = WatchState(running = true)
        worker = Executors.newSingleThreadExecutor()
        worker.execute {
            try {
                landmarker = createLandmarker()
            } catch (e: Throwable) { // Native library problems arrive as Errors, not Exceptions.
                fail("The hand model could not be loaded on this phone.", e)
            }
        }
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        val provider = ProcessCameraProvider.getInstance(this)
        provider.addListener({
            if (!watching) return@addListener
            try {
                camera = provider.get()
                resumeCamera()
            } catch (e: Exception) {
                fail("The camera could not be opened.", e)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun resumeCamera() {
        val camera = camera ?: return
        if (analysis != null || getSystemService(KeyguardManager::class.java).isKeyguardLocked) return
        val builder = ImageAnalysis.Builder()
        keepExposuresShort(camera, builder)
        val useCase = builder
            .setResolutionSelector(
                ResolutionSelector.Builder().setResolutionStrategy(
                    ResolutionStrategy(
                        Size(640, 480),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                    )
                ).build()
            )
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .setOutputImageRotationEnabled(true)
            .setTargetRotation(Surface.ROTATION_0)
            .build()
        useCase.setAnalyzer(worker, ::onFrame)
        try {
            camera.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, useCase)
        } catch (e: IllegalArgumentException) {
            fail("This phone has no front camera the app can use.", e)
            return
        }
        analysis = useCase
        orientation.enable()
    }

    /**
     * In dim light cameras slow down to collect more of it, and a moving hand becomes a smear the
     * model cannot read. A darker, noisier picture that keeps up works far better.
     */
    @Suppress("DEPRECATION") // The replacement cannot set capture options on a use case.
    @OptIn(ExperimentalCamera2Interop::class)
    private fun keepExposuresShort(camera: ProcessCameraProvider, builder: ImageAnalysis.Builder) {
        val rates = try {
            camera.getCameraInfo(CameraSelector.DEFAULT_FRONT_CAMERA).supportedFrameRateRanges
        } catch (_: IllegalArgumentException) { // No front camera. Binding reports that.
            return
        }
        val steadiest = rates.filter { it.upper in 24..30 }.maxWithOrNull(compareBy({ it.lower }, { it.upper })) ?: return
        Camera2Interop.Extender(builder)
            .setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, steadiest)
    }

    private fun pauseCamera() {
        orientation.disable()
        analysis?.let {
            it.clearAnalyzer()
            camera?.unbind(it)
        }
        analysis = null
        if (watching) worker.execute { engine.reset() }
        pill.hide()
        pointer.remove()
        mutableHand.value = null
        mutableState.update { it.copy(ready = false) }
    }

    private fun onFrame(frame: ImageProxy) = frame.use {
        val model = landmarker ?: return@use
        val now = SystemClock.elapsedRealtime()
        try {
            val hand = findHand(model, frame, now)
            if (hand != null) lastHandAt = now
            handleHand(now, hand)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Skipped a frame", e)
        }
        // CameraX converts and rotates each frame before handing it over, wanted or not. Holding on
        // to this one until the next is due makes it drop the frames in between unconverted.
        val interval = when {
            engine.phase == GestureEngine.Phase.READY && now - lastHandAt < 1_000 -> READY_INTERVAL_MS
            now - lastHandAt < 2_000 -> ACTIVE_INTERVAL_MS
            else -> RESTING_INTERVAL_MS
        }
        val spare = interval - (SystemClock.elapsedRealtime() - now)
        if (spare > 0) SystemClock.sleep(spare)
    }

    private fun findHand(model: HandLandmarker, frame: ImageProxy, now: Long): Hand? =
        BitmapImageBuilder(frame.toBitmap()).build().use { image ->
            val aspect = image.width.toFloat() / image.height
            model.detectForVideo(image, now).landmarks().firstOrNull()?.let { points ->
                Hand(FloatArray(42) { i ->
                    val point = points[i / 2]
                    if (i % 2 == 0) point.x() * aspect else point.y()
                })
            }
        }

    private fun handleHand(now: Long, hand: Hand?) {
        val settings = store.settings.value
        engine.requirePalm = settings.requirePalm
        engine.enabled = settings.enabled
        engine.keepsReady = settings.keepsReady
        // Without accessibility there is nothing to tap with, so leave the finger free to sweep.
        engine.usePointer = settings.pointer && NavigationService.instance.value != null
        engine.pointer.tapByHolding = settings.tapByHolding
        engine.pointer.speed = settings.pointerSpeed
        engine.pointer.wide = resources.displayMetrics.run { widthPixels > heightPixels }

        val event = engine.onFrame(now, hand)
        val ready = engine.phase == GestureEngine.Phase.READY
        mutableState.update {
            val clear = now > messageUntil
            it.copy(
                ready = ready && it.running, // It may have been stopped while this frame was being read.
                triggered = if (clear) null else it.triggered,
                message = if (clear) null else it.message,
            )
        }
        mutableHand.value = if (state.value.running) hand else null

        val spot = engine.pointer.state
        if (spot != null || pointerShown) {
            pointerShown = spot != null
            mainExecutor.execute { if (watching && analysis != null) pointer.show(spot) }
        }

        when (event) {
            GestureEngine.Event.Ready -> {
                Log.i(TAG, "Ready")
                buzz(25)
                mainExecutor.execute { if (watching) pill.show("Ready for a gesture", GestureEngine.READY_WINDOW_MS) }
            }
            is GestureEngine.Event.Triggered -> {
                buzz(60)
                mainExecutor.execute { if (watching) trigger(event.gesture, settings) }
            }
            is GestureEngine.Event.Tapped -> {
                buzz(20)
                mainExecutor.execute {
                    if (watching) Log.i(TAG, if (pointer.tap(event.x, event.y)) "Tapped" else "Could not tap")
                }
            }
            null -> Unit
        }
    }

    private fun trigger(gesture: Gesture, settings: Settings) {
        val message = actions.run(settings.actions.getValue(gesture))
        Log.i(TAG, "${gesture.title}: $message")
        messageUntil = SystemClock.elapsedRealtime() + MESSAGE_MS
        mutableState.update { it.copy(triggered = gesture, message = message) }
        // The label staying up means the phone is still ready for the next gesture.
        pill.show(message, if (gesture in settings.keepsReady) GestureEngine.READY_WINDOW_MS else MESSAGE_MS)
    }

    private fun createLandmarker(): HandLandmarker = HandLandmarker.createFromOptions(
        this,
        HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("hand_landmarker.task").build())
            .setRunningMode(RunningMode.VIDEO)
            .setNumHands(1)
            .build(),
    )

    private fun buzz(millis: Long) =
        vibrator.vibrate(VibrationEffect.createOneShot(millis, VibrationEffect.DEFAULT_AMPLITUDE))

    private fun fail(message: String, cause: Throwable) {
        Log.e(TAG, message, cause)
        mutableState.value = WatchState(error = message)
        stopSelf()
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Gesture watching", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, HandWatchService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_hand)
            .setContentTitle("Watching for gestures")
            .setContentText("The front camera is on")
            .setContentIntent(open)
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, "Stop", stop)
            .build()
    }

    override fun onDestroy() {
        if (watching) {
            unregisterReceiver(screenReceiver)
            pauseCamera()
            watching = false
            worker.execute { landmarker?.close(); landmarker = null }
            worker.shutdown()
        }
        // Keep an error on screen; otherwise go back to the off state.
        mutableState.update { WatchState(error = it.error) }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "HandWatch"
        private const val CHANNEL = "watching"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "stop"
        private const val MESSAGE_MS = 1_500L

        /** Time between looks: quick enough to follow a sweep, a visible hand, and an empty room. */
        private const val READY_INTERVAL_MS = 30L
        private const val ACTIVE_INTERVAL_MS = 60L
        private const val RESTING_INTERVAL_MS = 200L

        private val mutableState = MutableStateFlow(WatchState())
        val state: StateFlow<WatchState> = mutableState.asStateFlow()

        private val mutableHand = MutableStateFlow<Hand?>(null)
        /** The hand in the latest frame, if there is one. */
        val hand: StateFlow<Hand?> = mutableHand.asStateFlow()

        /**
         * Call only while the app is on screen: Android refuses background camera starts. A plain
         * start is enough there, and unlike startForegroundService it does not crash the app if
         * the switch to the foreground is refused.
         */
        fun start(context: Context) {
            context.startService(Intent(context, HandWatchService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, HandWatchService::class.java))
        }
    }
}
