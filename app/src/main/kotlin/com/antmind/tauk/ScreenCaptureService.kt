package com.antmind.tauk

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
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
import android.util.DisplayMetrics
import android.view.WindowManager
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean

class ScreenCaptureService : Service() {

    companion object {
        const val ACTION_START = "com.antmind.tauk.action.START_CAPTURE"
        const val ACTION_STOP = "com.antmind.tauk.action.STOP_CAPTURE"
        const val ACTION_RESULT = "com.antmind.tauk.action.OCR_RESULT"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_TEXT = "recognized_text"
        const val EXTRA_WORKER_RATIO = "worker_ratio"
        const val EXTRA_LAYOUT = "screen_layout"
        const val EXTRA_CONTROLS = "screen_controls"
        const val EXTRA_CONTROL_PAYLOADS = "screen_control_payloads"
        const val EXTRA_BUILDING_SIGHTINGS = "building_sightings"
        const val EXTRA_UPGRADE_PANEL = "upgrade_panel"
        private const val CHANNEL_ID = "antmind_screen_capture"
        private const val NOTIFICATION_ID = 2401
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private val processing = AtomicBoolean(false)
    private var lastFrameTime = 0L
    private var captureStopped = false
    private lateinit var colonyDatabase: ColonyDatabase
    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    override fun onCreate() {
        super.onCreate()
        colonyDatabase = ColonyDatabase(applicationContext)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val command = intent ?: return START_NOT_STICKY
        when (command.action) {
            ACTION_STOP -> {
                stopCapture()
                stopSelf()
            }
            ACTION_START -> {
                val resultCode = command.getIntExtra(EXTRA_RESULT_CODE, 0)
                @Suppress("DEPRECATION")
                val resultData = command.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)
                if (resultData == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startCaptureForeground()
                beginCapture(resultCode, resultData)
            }
        }
        return START_NOT_STICKY
    }

    private fun startCaptureForeground() {
        val notification = buildNotification("Screen analysis is active. Tap Stop in ANTMIND to end capture.")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun beginCapture(resultCode: Int, resultData: Intent) {
        if (projection != null) return
        captureStopped = false
        getSharedPreferences("antmind_capture_state", Context.MODE_PRIVATE)
            .edit().putBoolean("active", true).apply()

        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = manager.getMediaProjection(resultCode, resultData)

        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        val windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)

        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val density = metrics.densityDpi

        workerThread = HandlerThread("AntmindScreenOCR").also { it.start() }
        workerHandler = Handler(workerThread!!.looper)

        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader?.setOnImageAvailableListener({ reader ->
            val now = System.currentTimeMillis()
            if (now - lastFrameTime < 1800L || !processing.compareAndSet(false, true)) {
                val skipped = reader.acquireLatestImage()
                skipped?.close()
                return@setOnImageAvailableListener
            }
            lastFrameTime = now
            val image = reader.acquireLatestImage()
            if (image == null) {
                processing.set(false)
                return@setOnImageAvailableListener
            }
            processImage(image)
        }, workerHandler)

        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stopCapture()
                stopSelf()
            }
        }, workerHandler)

        virtualDisplay = projection?.createVirtualDisplay(
            "ANTMIND-Screen",
            width,
            height,
            density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            workerHandler
        )
    }

    private fun processImage(image: Image) {
        // Screen capture is device-wide; only analyze frames while The Ants is foreground.
        if (AntmindAccessibilityService.instance?.isTheAntsForeground() != true) {
            image.close()
            processing.set(false)
            return
        }
        try {
            val bitmap = imageToBitmap(image)
            image.close()
            val input = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(input)
                .addOnSuccessListener { result ->
                    // The user may switch apps while OCR is running. Discard that frame.
                    if (AntmindAccessibilityService.instance?.isTheAntsForeground() != true) {
                        return@addOnSuccessListener
                    }
                    val recognized = result.text.trim()
                    val layout = ScreenLayoutAnalyzer.analyze(result, bitmap.width, bitmap.height)
                    val workerRatio = ScreenLayoutAnalyzer.findTopLeftWorkerRatio(result, bitmap.width, bitmap.height)
                    val buildingSightings = BuildingUpgradeScout.detect(result, bitmap.width, bitmap.height)
                    // Persist building sightings in the capture service so every OCR pass
                    // updates the inventory even when the dashboard Activity is in the background.
                    if (buildingSightings.isNotEmpty()) {
                        val buildingImages = buildingSightings.mapNotNull { candidate ->
                            val crop = BuildingUpgradeScout.cropBuildingRegion(bitmap, candidate)
                                ?: return@mapNotNull null
                            val bytes = ByteArrayOutputStream().use { output ->
                                crop.compress(Bitmap.CompressFormat.PNG, 100, output)
                                output.toByteArray()
                            }
                            crop.recycle()
                            candidate.toPayload() to bytes
                        }.toMap()
                        colonyDatabase.saveInsights(
                            buildingSightings.map { candidate ->
                                ColonyScreenAnalyzer.Insight(
                                    "BUILDING_INSTANCE",
                                    candidate.toPayload(),
                                    "OCR label + cropped visual sample; verify building association"
                                )
                            },
                            buildingImages
                        )
                    }
                    val upgradePanel = UpgradePanelAnalyzer.detect(result, bitmap.width, bitmap.height)
                    val controlCandidates = ScreenControlDetector.detect(bitmap, result)
                    val controlPayloads = ArrayList(controlCandidates.map { it.toPayload() })
                    val controls = ScreenControlDetector.format(controlCandidates)
                    getSharedPreferences("antmind_data", Context.MODE_PRIVATE)
                        .edit()
                        .putString("last_ocr_text", recognized)
                        .putLong("last_ocr_time", System.currentTimeMillis())
                        .apply()

                    sendBroadcast(Intent(ACTION_RESULT).apply {
                        setPackage(packageName)
                        putExtra(EXTRA_TEXT, recognized)
                        putExtra(EXTRA_WORKER_RATIO, workerRatio)
                        putExtra(EXTRA_LAYOUT, layout)
                        putExtra(EXTRA_CONTROLS, controls)
                        putStringArrayListExtra(EXTRA_CONTROL_PAYLOADS, controlPayloads)
                        putStringArrayListExtra(EXTRA_BUILDING_SIGHTINGS, ArrayList(buildingSightings.map { it.toPayload() }))
                        putExtra(EXTRA_UPGRADE_PANEL, upgradePanel?.toPayload())
                    })
                }
                .addOnFailureListener {
                    sendBroadcast(Intent(ACTION_RESULT).apply {
                        setPackage(packageName)
                        putExtra(EXTRA_TEXT, "Text recognition failed: ${it.localizedMessage ?: "unknown error"}")
                    })
                }
                .addOnCompleteListener {
                    bitmap.recycle()
                    processing.set(false)
                }
        } catch (error: Exception) {
            try {
                image.close()
            } catch (_: Exception) {
            }
            processing.set(false)
        }
    }

    private fun imageToBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width
        val paddedWidth = image.width + rowPadding / pixelStride
        val padded = Bitmap.createBitmap(
            paddedWidth,
            image.height,
            Bitmap.Config.ARGB_8888
        )
        padded.copyPixelsFromBuffer(buffer)
        val cropped = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
        padded.recycle()
        return cropped
    }

    private fun stopCapture() {
        if (captureStopped) return
        captureStopped = true
        getSharedPreferences("antmind_capture_state", Context.MODE_PRIVATE)
            .edit().putBoolean("active", false).apply()
        try {
            virtualDisplay?.release()
            virtualDisplay = null
            imageReader?.setOnImageAvailableListener(null, null)
            imageReader?.close()
            imageReader = null
            val activeProjection = projection
            projection = null
            activeProjection?.stop()
            workerThread?.quitSafely()
            workerThread = null
            workerHandler = null
        } catch (_: Exception) {
        }
        processing.set(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "ANTMIND screen analysis",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(message: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("ANTMIND screen recognition")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        stopCapture()
        recognizer.close()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}