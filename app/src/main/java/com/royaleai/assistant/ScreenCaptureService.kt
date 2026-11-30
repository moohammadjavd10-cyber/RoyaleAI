package com.royaleai.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import java.io.ByteArrayOutputStream
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager
import android.content.pm.ServiceInfo

class ScreenCaptureService : Service() {
    companion object {
        const val ACTION_STATUS = "com.royaleai.assistant.CAPTURE_STATUS"
        const val ACTION_STOP = "com.royaleai.assistant.CAPTURE_STOP"
        const val ACTION_FRAME = "com.royaleai.assistant.CAPTURE_FRAME"
        const val EXTRA_FRAME_JPEG = "frame_jpeg"
        const val EXTRA_FRAME_WIDTH = "frame_width"
        const val EXTRA_FRAME_HEIGHT = "frame_height"
        const val EXTRA_FRAME_SEQUENCE = "frame_sequence"
        const val EXTRA_FRAME_TIMESTAMP_MS = "frame_timestamp_elapsed_ms"
        const val EXTRA_RESULT_CODE = "projection_result_code"
        const val EXTRA_RESULT_DATA = "projection_result_data"
        const val EXTRA_FRAMES = "captured_frames"
        const val EXTRA_STATE = "capture_state"
        private const val CHANNEL_ID = "royale_screen_capture"
        private const val NOTIFICATION_ID = 7102
        private const val FRAME_EXPORT_INTERVAL_MS = 500L
        private const val MAX_FRAME_WIDTH = 640
        private const val FRAME_JPEG_QUALITY = 75
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var worker: HandlerThread? = null
    private var frames = 0L
    private var lastBroadcast = 0L
    private var lastFrameExport = 0L
    private var frameExports = 0L
    private var frameSequence = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCapture()
            stopSelf()
            return START_NOT_STICKY
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, android.app.Activity.RESULT_CANCELED) ?: android.app.Activity.RESULT_CANCELED
        val resultData = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultCode != android.app.Activity.RESULT_OK || resultData == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            createNotificationChannel()
            val notification = Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("RoyaleAI · دریافت صفحه")
                .setContentText("دریافت صفحه فعال است؛ تشخیص کارت‌ها هنوز فعال نیست")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setOngoing(true)
                .build()

            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }

            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, resultData)
                ?: throw IllegalStateException("MediaProjection در دسترس نیست")

            worker = HandlerThread("RoyaleAI-ScreenFrames").also { it.start() }
            val handler = Handler(worker!!.looper)

            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
            val width = metrics.widthPixels
            val height = metrics.heightPixels
            val density = metrics.densityDpi

            imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            imageReader!!.setOnImageAvailableListener({ reader ->
                val image = reader.acquireLatestImage()
                if (image != null) {
                    try {
                        frames++
                        val now = SystemClock.elapsedRealtime()
                        // Export a compact frame twice per second; processing stays off the UI thread.
                        if (now - lastFrameExport >= FRAME_EXPORT_INTERVAL_MS) {
                            lastFrameExport = now
                            val plane = image.planes[0]
                            val pixelStride = plane.pixelStride
                            val rowPadding = plane.rowStride - pixelStride * image.width
                            val paddedWidth = image.width + rowPadding / pixelStride
                            val source = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
                            source.copyPixelsFromBuffer(plane.buffer)
                            val frame = Bitmap.createBitmap(source, 0, 0, image.width, image.height)
                            source.recycle()
                            val targetWidth = minOf(MAX_FRAME_WIDTH, frame.width)
                            val targetHeight = (frame.height * targetWidth.toFloat() / frame.width).toInt().coerceAtLeast(1)
                            val scaled = Bitmap.createScaledBitmap(frame, targetWidth, targetHeight, true)
                            frame.recycle()
                            val bytes = ByteArrayOutputStream().use { output ->
                                scaled.compress(Bitmap.CompressFormat.JPEG, FRAME_JPEG_QUALITY, output)
                                output.toByteArray()
                            }
                            scaled.recycle()
                            sendBroadcast(Intent(ACTION_FRAME).setPackage(packageName).apply {
                                putExtra(EXTRA_FRAME_JPEG, bytes)
                                putExtra(EXTRA_FRAME_WIDTH, targetWidth)
                                putExtra(EXTRA_FRAME_HEIGHT, targetHeight)
                                putExtra(EXTRA_FRAME_SEQUENCE, ++frameSequence)
                                putExtra(EXTRA_FRAME_TIMESTAMP_MS, now)
                            })
                            frameExports++
                        }
                        if (now - lastBroadcast >= 1000L) {
                            lastBroadcast = now
                            publishStatus("running")
                        }
                    } catch (error: Exception) {
                        publishStatus("خطا در آماده‌سازی فریم: ${error.message}")
                    } finally {
                        image.close()
                    }
                }
            }, handler)

            projection!!.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    publishStatus("stopped")
                    stopCapture()
                    stopSelf()
                }
            }, handler)

            virtualDisplay = projection!!.createVirtualDisplay(
                "RoyaleAI-GameDisplay",
                width,
                height,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader!!.surface,
                null,
                handler
            )
            publishStatus("running")
        } catch (error: Exception) {
            publishStatus("خطا در دریافت صفحه: ${error.message}")
            stopCapture()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun publishStatus(state: String) {
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName).apply {
            putExtra(EXTRA_STATE, state)
            putExtra(EXTRA_FRAMES, frames)
            putExtra("exported_frames", frameExports)
        })
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "دریافت صفحه بازی", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun stopCapture() {
        try { virtualDisplay?.release() } catch (_: Exception) { }
        virtualDisplay = null
        try { imageReader?.setOnImageAvailableListener(null, null); imageReader?.close() } catch (_: Exception) { }
        imageReader = null
        try { projection?.stop() } catch (_: Exception) { }
        projection = null
        try { worker?.quitSafely() } catch (_: Exception) { }
        worker = null
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    override fun onDestroy() {
        stopCapture()
        super.onDestroy()
    }
}
