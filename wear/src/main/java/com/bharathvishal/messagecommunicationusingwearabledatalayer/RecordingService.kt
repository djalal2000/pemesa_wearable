package com.bharathvishal.messagecommunicationusingwearabledatalayer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat

internal data class RecordingServiceState(val active: Boolean, val paused: Boolean,
                                          val starting: Boolean, val pending: Long) {
    val needsProtection: Boolean get() = active || starting || pending > 0
    val message: String get() = when {
        starting -> "Preparing collection"
        active && paused -> "Collection paused"
        active -> "Collection in progress"
        pending > 0 -> "Sending remaining data to InfluxDB"
        else -> "Ready for collection"
    }
}

internal enum class CollectionDisplayState { READY, STARTING, RUNNING, PAUSED, STOPPED }

internal fun collectionDisplayState(running: Boolean, paused: Boolean, starting: Boolean, completed: Boolean): CollectionDisplayState =
    when {
        running && paused -> CollectionDisplayState.PAUSED
        running -> CollectionDisplayState.RUNNING
        starting -> CollectionDisplayState.STARTING
        completed -> CollectionDisplayState.STOPPED
        else -> CollectionDisplayState.READY
    }

internal enum class QuitBlock { ACTIVE, PENDING, CONTROL, VERIFY_STOP }

internal fun quitBlock(state: RecordingServiceState, controlWork: Boolean, awaitingStop: Boolean): QuitBlock? = when {
    state.active || state.starting || state.paused -> QuitBlock.ACTIVE
    state.pending > 0L -> QuitBlock.PENDING
    controlWork -> QuitBlock.CONTROL
    awaitingStop -> QuitBlock.VERIFY_STOP
    else -> null
}

/** Owns the only acquisition manager; the Activity merely observes its display. */
class RecordingService : Service() {
    inner class LocalBinder : Binder() { val service: RecordingService get() = this@RecordingService }
    private val binder = LocalBinder()
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var manager: WearCommunicationManager
    private var foreground = false
    private var observer: ((WatchDisplay) -> Unit)? = null
    private var display = WatchDisplay("")
    private var lastNotification = ""
    private var wakeLock: PowerManager.WakeLock? = null
    private val monitor = object : Runnable {
        override fun run() {
            if (!foreground) return
            val state = manager.serviceState()
            manager.persistSessionReport()
            updateProtection(state)
            val message = WatchLanguage.notification(this@RecordingService, state.message)
            if (message != lastNotification) {
                lastNotification = message
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(message))
            }
            // Stay available for phone commands even with no bound Activity.
            // Only an explicit safe Quit (or system termination) stops the idle service.
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        display = WatchDisplay(WatchLanguage.text(this, R.string.mobile_device_is_connected))
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL, "PEMESA collection", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        manager = WearCommunicationManager(applicationContext) { text ->
            display = text
            observer?.invoke(text)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!foreground) {
            try {
                val ready = WatchLanguage.text(this, R.string.notice_ready)
                val notice = notification(ready)
                if (Build.VERSION.SDK_INT >= 34) {
                    startForeground(NOTIFICATION_ID, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH)
                } else startForeground(NOTIFICATION_ID, notice)
                foreground = true
                lastNotification = ready
                manager.registerListeners()
                handler.post(monitor)
            } catch (error: Exception) {
                Log.e("RecordingService", "Foreground service unavailable", error)
                foreground = false
                display = WatchDisplay(WatchLanguage.text(this, R.string.collection_unavailable))
                observer?.invoke(display)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onUnbind(intent: Intent?): Boolean {
        detachDisplay()
        return true
    }

    internal fun attachDisplay(listener: (WatchDisplay) -> Unit) {
        observer = listener
        if (foreground) manager.setDisplayObserved(true) else listener(display)
    }

    internal fun detachDisplay() {
        observer = null
        manager.setDisplayObserved(false)
    }

    internal fun collectionClockSnapshot(): CollectionClockSnapshot = manager.collectionClockSnapshot()

    internal fun quitBlockReason(): QuitBlock? = manager.quitBlockReason()

    /** Called on main thread; close the command gate before stopping the service. */
    internal fun quitIfIdle(): QuitBlock? {
        val blocked = manager.beginExplicitQuit()
        if (blocked != null) return blocked
        foreground = false
        handler.removeCallbacksAndMessages(null)
        releaseProtection()
        stopForeground(true)
        stopSelf()
        return null
    }

    private fun notification(message: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("PEMESA")
            .setContentText(message)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun updateProtection(state: RecordingServiceState) {
        if (state.needsProtection) {
            if (wakeLock == null) {
                val power = getSystemService(POWER_SERVICE) as PowerManager
                wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PEMESA:collection").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        } else releaseProtection()
    }

    private fun releaseProtection() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    override fun onDestroy() {
        foreground = false
        observer = null
        handler.removeCallbacksAndMessages(null)
        try {
            manager.unregisterListeners()
            manager.close()
        } catch (error: Exception) {
            Log.e("RecordingService", "Service cleanup failed", error)
        } finally {
            releaseProtection()
            stopForeground(true)
            super.onDestroy()
        }
    }

    companion object {
        private const val CHANNEL = "pemesa_collection"
        private const val NOTIFICATION_ID = 119
    }
}
