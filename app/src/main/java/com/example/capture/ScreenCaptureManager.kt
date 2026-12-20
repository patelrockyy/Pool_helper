package com.example.capture

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.util.DisplayMetrics
import android.view.WindowManager
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Holds temporary MediaProjection consent result across Activity -> Service transition.
 */
object MediaProjectionPermissionHolder {
    var resultCode: Int? = null
    var resultData: Intent? = null

    fun hasGrant(): Boolean = resultCode != null && resultData != null

    fun clear() {
        resultCode = null
        resultData = null
    }
}

/**
 * Manages MediaProjection + VirtualDisplay + ImageReader to capture local screenshots
 * of Plato Pool without uploading any frames externally.
 */
class ScreenCaptureManager(private val context: Context) {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null

    var realWidthPx: Int = 1080
        private set
    var realHeightPx: Int = 1920
        private set

    private var captureWidth = 540
    private var captureHeight = 960

    fun start(resultCode: Int, data: Intent): Boolean {
        stop()
        val projectionMgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = projectionMgr.getMediaProjection(resultCode, data) ?: return false

        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)

        realWidthPx = metrics.widthPixels.coerceAtLeast(360)
        realHeightPx = metrics.heightPixels.coerceAtLeast(360)
        // Downscale by 2x for fast on-device CV while preserving full-screen mapping via scaleToScreen()
        captureWidth = (realWidthPx / 2).coerceAtLeast(360)
        captureHeight = (realHeightPx / 2).coerceAtLeast(360)
        val densityDpi = metrics.densityDpi

        val thread = HandlerThread("PlatoCaptureThread").apply { start() }
        val handler = Handler(thread.looper)

        val reader = ImageReader.newInstance(captureWidth, captureHeight, PixelFormat.RGBA_8888, 2)
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stop()
            }
        }, handler)

        val display = projection.createVirtualDisplay(
            "PlatoPoolCapture",
            captureWidth,
            captureHeight,
            densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler
        )

        mediaProjection = projection
        virtualDisplay = display
        imageReader = reader
        captureThread = thread
        captureHandler = handler
        return true
    }

    /**
     * Captures the most recent frame as a software ARGB_8888 Bitmap scaled to screen coordinates.
     */
    suspend fun captureLatestBitmap(): Bitmap? = suspendCancellableCoroutine { cont ->
        val reader = imageReader
        if (reader == null) {
            cont.resume(null)
            return@suspendCancellableCoroutine
        }
        val handler = captureHandler
        if (handler == null) {
            cont.resume(null)
            return@suspendCancellableCoroutine
        }
        handler.post {
            val image = try {
                reader.acquireLatestImage()
            } catch (_: Exception) {
                null
            }
            if (image == null) {
                if (cont.isActive) cont.resume(null)
                return@post
            }
            try {
                val plane = image.planes[0]
                val buffer = plane.buffer
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * image.width
                val rawBitmap = Bitmap.createBitmap(
                    image.width + rowPadding / pixelStride,
                    image.height,
                    Bitmap.Config.ARGB_8888
                )
                rawBitmap.copyPixelsFromBuffer(buffer)
                val cropped = if (rawBitmap.width != image.width) {
                    Bitmap.createBitmap(rawBitmap, 0, 0, image.width, image.height).also {
                        rawBitmap.recycle()
                    }
                } else {
                    rawBitmap
                }
                if (cont.isActive) cont.resume(cropped)
            } catch (_: Exception) {
                if (cont.isActive) cont.resume(null)
            } finally {
                image.close()
            }
        }
    }

    fun stop() {
        try {
            virtualDisplay?.release()
        } catch (_: Exception) {
        }
        try {
            imageReader?.close()
        } catch (_: Exception) {
        }
        try {
            mediaProjection?.stop()
        } catch (_: Exception) {
        }
        try {
            captureThread?.quitSafely()
        } catch (_: Exception) {
        }
        virtualDisplay = null
        imageReader = null
        mediaProjection = null
        captureThread = null
        captureHandler = null
    }
}
