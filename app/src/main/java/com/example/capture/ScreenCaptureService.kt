package com.example.capture

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.util.Base64
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.content.IntentCompat
import com.example.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max

class ScreenCaptureService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var lastCaptureMs = 0L
    @Volatile
    private var currentCaptureW = 0
    @Volatile
    private var currentCaptureH = 0

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            stopCaptureInternal(fromCallback = true)
            stopForegroundCompat()
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isServiceStartingOrRunning = true
        activeInstance = this
        createNotificationChannel()
        val thread = HandlerThread("SkyPilotCapture").apply { start() }
        captureThread = thread
        captureHandler = Handler(thread.looper)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        resizeProjectionIfNeeded()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {
            _lastError.value = "Screen capture permission could not start foreground service."
            stopSelf()
            return START_NOT_STICKY
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val data = intent?.let {
            IntentCompat.getParcelableExtra(it, EXTRA_RESULT_DATA, Intent::class.java)
        }

        if (resultCode == Activity.RESULT_OK && data != null) {
            val started = startProjection(resultCode, data)
            if (!started) {
                stopForegroundCompat()
                stopSelf()
            }
        } else {
            _lastError.value = "Screen capture was cancelled."
            stopForegroundCompat()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (activeInstance === this) activeInstance = null
        isServiceStartingOrRunning = false
        stopCaptureInternal(fromCallback = false)
        captureThread?.quitSafely()
        captureThread = null
        captureHandler = null
        super.onDestroy()
    }

    private fun startProjection(resultCode: Int, data: Intent): Boolean {
        stopCaptureInternal(fromCallback = false)
        _lastError.value = null
        return try {
            val manager = getSystemService(MediaProjectionManager::class.java)
            val projection = manager?.getMediaProjection(resultCode, data) ?: run {
                _lastError.value = "Unable to obtain MediaProjection session."
                return false
            }
            mediaProjection = projection
            projection.registerCallback(projectionCallback, mainHandler)

            val (captureW, captureH, dpi) = computeCaptureDimensions()
            currentCaptureW = captureW
            currentCaptureH = captureH
            val workerHandler = captureHandler ?: mainHandler

            val reader = createConfiguredImageReader(captureW, captureH, workerHandler)
            imageReader = reader

            virtualDisplay = projection.createVirtualDisplay(
                "SkyPilotCapture",
                captureW,
                captureH,
                dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                workerHandler
            )
            _isCapturing.value = true
            true
        } catch (e: Exception) {
            _lastError.value = e.message ?: "Screen capture failed to start."
            stopCaptureInternal(fromCallback = false)
            false
        }
    }

    private fun computeCaptureDimensions(): Triple<Int, Int, Int> {
        val (rawW, rawH, dpi) = displayMetrics()
        val targetEdge = if (highResMode) HIGH_RES_MAX_EDGE else MAX_FRAME_EDGE
        val scale = targetEdge.toFloat() / max(rawW, rawH).toFloat()
        val captureW = if (scale < 1f) (rawW * scale).toInt().coerceAtLeast(160) else rawW
        val captureH = if (scale < 1f) (rawH * scale).toInt().coerceAtLeast(160) else rawH
        return Triple(captureW, captureH, dpi)
    }

    private fun createConfiguredImageReader(
        captureW: Int,
        captureH: Int,
        workerHandler: Handler
    ): ImageReader {
        return ImageReader.newInstance(captureW, captureH, PixelFormat.RGBA_8888, 2).apply {
            setOnImageAvailableListener({ r ->
                val now = System.currentTimeMillis()
                val image = try {
                    r.acquireLatestImage()
                } catch (_: Exception) {
                    null
                } ?: return@setOnImageAvailableListener
                try {
                    val throttleMs = if (isEncodingEnabled) THROTTLE_MS else IDLE_THROTTLE_MS
                    val shouldEncode = _latestFrameBase64.value == null ||
                        forceNextFrame ||
                        now - lastCaptureMs >= throttleMs
                    if (shouldEncode) {
                        lastCaptureMs = now
                        forceNextFrame = false
                        encodeFrame(image)?.let { encoded ->
                            _latestFrameBase64.value = encoded
                            frameSeq.incrementAndGet()
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    try {
                        image.close()
                    } catch (_: Exception) {
                    }
                }
            }, workerHandler)
        }
    }

    private fun resizeProjectionIfNeeded() {
        val display = virtualDisplay ?: return
        if (mediaProjection == null || !_isCapturing.value) return
        val (newW, newH, dpi) = computeCaptureDimensions()
        if (newW == currentCaptureW && newH == currentCaptureH) return
        val workerHandler = captureHandler ?: mainHandler
        workerHandler.post {
            if (virtualDisplay !== display || mediaProjection == null || !_isCapturing.value) return@post
            try {
                val oldReader = imageReader
                val newReader = createConfiguredImageReader(newW, newH, workerHandler)
                imageReader = newReader
                currentCaptureW = newW
                currentCaptureH = newH
                lastCaptureMs = 0L
                forceNextFrame = true
                display.resize(newW, newH, dpi)
                display.setSurface(newReader.surface)
                oldReader?.setOnImageAvailableListener(null, null)
                oldReader?.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun encodeFrame(image: Image): String? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        if (pixelStride <= 0 || image.width <= 0 || image.height <= 0) return null
        buffer.rewind()
        val rowPadding = (rowStride - pixelStride * image.width).coerceAtLeast(0)
        val paddedWidth = image.width + rowPadding / pixelStride
        if (pixelStride != 4) return null
        val paddedBitmap = Bitmap.createBitmap(
            paddedWidth,
            image.height,
            Bitmap.Config.ARGB_8888
        )
        val requiredBytes = paddedWidth * image.height * pixelStride
        if (buffer.remaining() >= requiredBytes) {
            paddedBitmap.copyPixelsFromBuffer(buffer)
        } else {
            val rowBytes = image.width * pixelStride
            val rowData = ByteArray(rowBytes)
            val packed = ByteArray(image.width * image.height * 4)
            for (y in 0 until image.height) {
                val pos = y * rowStride
                if (pos + rowBytes > buffer.limit()) break
                buffer.position(pos)
                buffer.get(rowData, 0, rowBytes)
                System.arraycopy(rowData, 0, packed, y * rowBytes, rowBytes)
            }
            paddedBitmap.recycle()
            val exactBitmap = Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888)
            exactBitmap.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(packed))
            val out = ByteArrayOutputStream()
            exactBitmap.compress(Bitmap.CompressFormat.JPEG, if (highResMode) HIGH_RES_JPEG_QUALITY else JPEG_QUALITY, out)
            exactBitmap.recycle()
            return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }
        val cropped = if (paddedBitmap.width != image.width) {
            Bitmap.createBitmap(paddedBitmap, 0, 0, image.width, image.height).also {
                paddedBitmap.recycle()
            }
        } else {
            paddedBitmap
        }
        val out = ByteArrayOutputStream()
        cropped.compress(Bitmap.CompressFormat.JPEG, if (highResMode) HIGH_RES_JPEG_QUALITY else JPEG_QUALITY, out)
        cropped.recycle()
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun displayMetrics(): Triple<Int, Int, Int> {
        val wm = getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            val dpi = resources.configuration.densityDpi.coerceAtLeast(1)
            Triple(bounds.width().coerceAtLeast(1), bounds.height().coerceAtLeast(1), dpi)
        } else {
            @Suppress("DEPRECATION")
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            Triple(
                metrics.widthPixels.coerceAtLeast(1),
                metrics.heightPixels.coerceAtLeast(1),
                metrics.densityDpi.coerceAtLeast(1)
            )
        }
    }

    private fun stopForegroundCompat() {
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
    }

    private fun stopCaptureInternal(fromCallback: Boolean) {
        _isCapturing.value = false
        _latestFrameBase64.value = null
        lastCaptureMs = 0L
        currentCaptureW = 0
        currentCaptureH = 0
        if (!fromCallback) {
            _lastError.value = null
        }

        val display = virtualDisplay
        virtualDisplay = null
        try {
            display?.release()
        } catch (_: Exception) {
        }

        val reader = imageReader
        imageReader = null
        try {
            reader?.setOnImageAvailableListener(null, null)
            reader?.close()
        } catch (_: Exception) {
        }

        val projection = mediaProjection
        mediaProjection = null
        if (projection != null) {
            try {
                projection.unregisterCallback(projectionCallback)
            } catch (_: Exception) {
            }
            if (!fromCallback) {
                try {
                    projection.stop()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_capture),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_capture_desc)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notification_capture_title))
            .setContentText(getString(R.string.notification_capture_body))
            .setSmallIcon(R.drawable.ic_notification_skypilot)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "skypilot_capture"
        private const val NOTIFICATION_ID = 4102
        private const val EXTRA_RESULT_CODE = "result_code"
        private const val EXTRA_RESULT_DATA = "result_data"
        private const val MAX_FRAME_EDGE = 720
        private const val JPEG_QUALITY = 78
        private const val HIGH_RES_MAX_EDGE = 1080
        private const val HIGH_RES_JPEG_QUALITY = 84
        private const val THROTTLE_MS = 1000L
        private const val IDLE_THROTTLE_MS = 5000L

        @Volatile
        private var activeInstance: ScreenCaptureService? = null

        @Volatile
        private var highResMode = false

        @Volatile
        private var isEncodingEnabled = false

        @Volatile
        private var forceNextFrame = false

        @Volatile
        private var isServiceStartingOrRunning = false

        private val frameSeq = AtomicLong(0L)

        private val _isCapturing = MutableStateFlow(false)
        val isCapturing: StateFlow<Boolean> = _isCapturing.asStateFlow()

        private val _latestFrameBase64 = MutableStateFlow<String?>(null)
        val latestFrameBase64: StateFlow<String?> = _latestFrameBase64.asStateFlow()

        private val _lastError = MutableStateFlow<String?>(null)
        val lastError: StateFlow<String?> = _lastError.asStateFlow()

        fun setHighResMode(enabled: Boolean) {
            if (highResMode == enabled) return
            highResMode = enabled
            activeInstance?.resizeProjectionIfNeeded()
        }

        fun setAgentActive(active: Boolean) {
            isEncodingEnabled = active
            if (active) {
                forceNextFrame = true
            } else {
                forceNextFrame = false
                setHighResMode(false)
            }
        }

        fun requestFreshFrame() {
            if (_isCapturing.value) {
                forceNextFrame = true
            }
        }

        fun armFreshFrame(): Long {
            val seq = frameSeq.get()
            if (_isCapturing.value) {
                forceNextFrame = true
            }
            return seq
        }

        suspend fun awaitFrameAfter(baselineSeq: Long, maxWaitMs: Long = 450L): String? {
            if (!_isCapturing.value) return null
            var waited = 0L
            while (waited < maxWaitMs && _isCapturing.value && frameSeq.get() == baselineSeq) {
                delay(25L)
                waited += 25L
            }
            return _latestFrameBase64.value
        }

        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, ScreenCaptureService::class.java).apply {
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            try {
                isServiceStartingOrRunning = true
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                isServiceStartingOrRunning = false
                _lastError.value = e.message ?: "Unable to launch screen capture service."
            }
        }

        fun stop(context: Context) {
            val shouldStop = _isCapturing.value || isServiceStartingOrRunning
            _isCapturing.value = false
            _latestFrameBase64.value = null
            isServiceStartingOrRunning = false
            if (!shouldStop) return
            val intent = Intent(context, ScreenCaptureService::class.java)
            try {
                context.stopService(intent)
            } catch (_: Exception) {
            }
        }
    }
}
