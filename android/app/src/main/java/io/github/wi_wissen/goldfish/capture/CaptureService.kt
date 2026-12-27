package io.github.wi_wissen.goldfish.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import android.view.Display
import androidx.core.content.IntentCompat
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.classroom.Frame
import io.github.wi_wissen.goldfish.graph

/** Holds the running MediaProjection. Android wants a foreground service for that. */
class CaptureService : Service() {
    private val capture by lazy { graph.capture }
    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler

    @Volatile
    private var projection: MediaProjection? = null
    private var output: VirtualDisplay? = null
    private var reader: ImageReader? = null

    private val screenChanges = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) fitToScreen()
        }
    }

    override fun onCreate() {
        super.onCreate()
        thread = HandlerThread("capture").apply { start() }
        handler = Handler(thread.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        val data = intent?.let { IntentCompat.getParcelableExtra(it, DATA, Intent::class.java) }
        if (data == null || projection != null) {
            if (projection == null) stopSelf()
            return START_NOT_STICKY
        }
        try {
            begin(intent.getIntExtra(CODE, 0), data)
            capture.onStarted()
        } catch (e: RuntimeException) {
            Log.w("Guppy", "screen capture refused: ${e.javaClass.simpleName}")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun begin(code: Int, data: Intent) {
        val started = checkNotNull(getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, data))
        projection = started
        started.registerCallback(
            object : MediaProjection.Callback() {
                override fun onStop() = stopSelf()
            },
            handler,
        )
        val (width, height) = screenSize()
        val target = newReader(width, height)
        reader = target
        output = started.createVirtualDisplay(
            DISPLAY_NAME,
            width,
            height,
            resources.configuration.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            target.surface,
            null,
            handler,
        )
        getSystemService(DisplayManager::class.java).registerDisplayListener(screenChanges, handler)
    }

    private fun newReader(width: Int, height: Int): ImageReader =
        ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3).apply {
            setOnImageAvailableListener({ source ->
                try {
                    if (ended) return@setOnImageAvailableListener
                    val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
                    pending?.close()
                    pending = image
                    // The last picture before the screen stands still must not get lost, so it waits.
                    if (!waiting) {
                        waiting = true
                        handler.postDelayed(::deliver, (next - SystemClock.uptimeMillis()).coerceAtLeast(0))
                    }
                } catch (e: IllegalStateException) {
                    Log.w("Guppy", "picture skipped: ${e.javaClass.simpleName}")
                }
            }, handler)
        }

    // Only touched on the capture thread.
    private var pending: Image? = null
    private var waiting = false
    private var ended = false
    private var next = 0L

    private fun deliver() {
        waiting = false
        val image = pending ?: return
        pending = null
        next = SystemClock.uptimeMillis() + capture.minimumMs
        val frame = try {
            image.use {
                val plane = it.planes[0]
                Frame.fromRgba(plane.buffer, it.width, it.height, plane.rowStride)
            }
        } catch (_: IllegalStateException) {
            return // the reader was closed after turning the tablet
        }
        if (projection != null) capture.deliver(frame)
    }

    /** After turning the tablet the picture needs the new size. The projection itself goes on. */
    private fun fitToScreen() {
        val (width, height) = screenSize()
        val old = reader ?: return
        if (old.width == width && old.height == height) return
        val next = newReader(width, height)
        reader = next
        output?.resize(width, height, resources.configuration.densityDpi)
        output?.surface = next.surface
        old.close()
    }

    @Suppress("DEPRECATION") // a service has no window whose metrics it could ask
    private fun screenSize(): Pair<Int, Int> {
        val size = android.graphics.Point()
        getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealSize(size)
        return size.x to size.y
    }

    private fun notification(): Notification {
        val channel = NotificationChannel(CHANNEL, getString(R.string.capture_channel), NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(getString(R.string.capture_active))
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        getSystemService(DisplayManager::class.java).unregisterDisplayListener(screenChanges)
        output?.release()
        projection?.stop()
        projection = null
        // On its own thread: that one may just be copying a picture, and closing takes the memory away beneath it.
        handler.post {
            ended = true
            pending?.close()
            pending = null
            reader?.close()
            reader = null
        }
        thread.quitSafely()
        capture.onStopped()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        /** Android lists the recording among the displays. */
        const val DISPLAY_NAME = "Guppy recording"

        private const val CHANNEL = "capture"
        private const val NOTIFICATION = 1
        private const val CODE = "code"
        private const val DATA = "data"

        fun intent(context: Context, code: Int, data: Intent): Intent =
            Intent(context, CaptureService::class.java).putExtra(CODE, code).putExtra(DATA, data)
    }
}
