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
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import android.util.Size
import android.view.OrientationEventListener
import android.view.Surface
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

/** What the service is doing right now, for the screen to draw. */
data class WatchState(
    val running: Boolean = false,
    /** The hand in the latest frame, if there is one. */
    val hand: Hand? = null,
    val ready: Boolean = false,
    /** Set for a moment after a gesture triggers. */
    val triggered: Pose? = null,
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
    private val vibrator by lazy { getSystemService(Vibrator::class.java) }

    /** Owns the model, which is not thread-safe. */
    private lateinit var worker: ExecutorService
    private var landmarker: HandLandmarker? = null
    private var lastFrameAt = 0L
    private var lastHandAt = 0L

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
        val useCase = ImageAnalysis.Builder()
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

    private fun pauseCamera() {
        orientation.disable()
        analysis?.let {
            it.clearAnalyzer()
            camera?.unbind(it)
        }
        analysis = null
        if (watching) worker.execute { engine.reset() }
        pill.hide()
        mutableState.update { it.copy(hand = null, ready = false) }
    }

    private fun onFrame(frame: ImageProxy) = frame.use {
        val model = landmarker ?: return@use
        val now = SystemClock.elapsedRealtime()
        // With no hand around, a few looks per second are enough and far easier on the battery.
        val interval = if (now - lastHandAt < 2_000) ACTIVE_INTERVAL_MS else RESTING_INTERVAL_MS
        if (now - lastFrameAt < interval) return@use
        lastFrameAt = now

        val hand = try {
            val image = BitmapImageBuilder(frame.toBitmap()).build()
            val aspect = image.width.toFloat() / image.height
            model.detectForVideo(image, now).landmarks().firstOrNull()?.let { points ->
                Hand(FloatArray(42) { i ->
                    val point = points[i / 2]
                    if (i % 2 == 0) point.x() * aspect else point.y()
                })
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Skipped a frame", e)
            return@use
        }
        if (hand != null) lastHandAt = now
        handleHand(now, hand)
    }

    private fun handleHand(now: Long, hand: Hand?) {
        val settings = store.settings.value
        engine.requirePalm = settings.requirePalm
        engine.enabled = settings.actions.filterValues { it != Action.Nothing }.keys

        val event = engine.onFrame(now, hand?.pose())
        val ready = engine.phase == GestureEngine.Phase.READY
        mutableState.update {
            if (!it.running) return@update it // Stopped while this frame was being read.
            val clear = engine.phase != GestureEngine.Phase.RELEASE
            it.copy(
                hand = hand,
                ready = ready,
                triggered = if (clear) null else it.triggered,
                message = if (clear) null else it.message,
            )
        }

        when (event) {
            GestureEngine.Event.Ready -> {
                Log.i(TAG, "Ready")
                buzz(25)
                mainExecutor.execute { if (watching) pill.show("Ready for a gesture", GestureEngine.READY_WINDOW_MS) }
            }
            is GestureEngine.Event.Triggered -> {
                buzz(60)
                mainExecutor.execute { if (watching) trigger(event.pose, settings.actions.getValue(event.pose)) }
            }
            null -> Unit
        }
    }

    private fun trigger(pose: Pose, action: Action) {
        val message = actions.run(action)
        Log.i(TAG, "${pose.title}: $message")
        mutableState.update { it.copy(triggered = pose, message = message) }
        pill.show(message, 1_500)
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
        private const val ACTIVE_INTERVAL_MS = 60L
        private const val RESTING_INTERVAL_MS = 200L

        private val mutableState = MutableStateFlow(WatchState())
        val state: StateFlow<WatchState> = mutableState.asStateFlow()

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
