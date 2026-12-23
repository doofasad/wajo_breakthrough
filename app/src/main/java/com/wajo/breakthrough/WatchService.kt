package com.wajo.breakthrough

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.telephony.PhoneStateListener
import android.telephony.TelephonyManager
import androidx.core.app.NotificationCompat

/**
 * Diagnostic foreground service, running only while focus is on. Two signals,
 * both logged as they change:
 *
 *   PHONE - the telephony call state (RINGING / OFFHOOK / IDLE), needs READ_PHONE_STATE
 *   AUDIO - the audio mode (ringing / in call), needs no permission at all
 *
 * Its purpose is to tell three failures apart when a test call seems ignored:
 *   - PHONE/AUDIO saw the ring but screening logged nothing: the screening
 *     role is missing or the OEM is not routing calls to the service.
 *   - nothing logged at all: the process was killed (check battery settings).
 *   - screening logged the call: everything works; compare decisions.
 *
 * Unlike a pure observer, a RINGING sighting also records the call time, so
 * the repeat window survives a lost screening role instead of silently
 * forgetting the first call.
 */
class WatchService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var lastMode = -1
    private var phoneListener: PhoneStateListener? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notification)
        }
        SpikeStore(this).let { it.watchRunning = true; it.logEvent("WATCH", "foreground watch service created") }
        registerPhoneListener()
        handler.postDelayed(poll, 500)
    }

    private val poll = object : Runnable {
        override fun run() {
            try {
                val am = getSystemService(AudioManager::class.java)
                val mode = am?.mode ?: -1
                if (mode != lastMode) {
                    SpikeStore(this@WatchService).logEvent("AUDIO", "mode " + modeName(mode))
                    lastMode = mode
                }
            } catch (t: Throwable) {
                SpikeStore(this@WatchService).logEvent("AUDIO", "poll failed " + t.javaClass.simpleName)
            }
            handler.postDelayed(this, POLL_MS)
        }
    }

    private fun modeName(mode: Int): String = when (mode) {
        AudioManager.MODE_NORMAL -> "normal"
        AudioManager.MODE_RINGTONE -> "RINGING"
        AudioManager.MODE_IN_CALL -> "in call"
        AudioManager.MODE_IN_COMMUNICATION -> "in communication"
        else -> "code $mode"
    }

    @Suppress("DEPRECATION")
    private fun registerPhoneListener() {
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            SpikeStore(this).logEvent("PHONE", "not registered: READ_PHONE_STATE not granted")
            return
        }
        try {
            val manager = getSystemService(TelephonyManager::class.java) ?: return
            val listener = object : PhoneStateListener() {
                override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                    try {
                        val store = SpikeStore(this@WatchService)
                        val number = phoneNumber.orEmpty()
                        val label = stateName(state)
                        store.logEvent(
                            "PHONE",
                            "state $label number " + (if (number.isEmpty()) "-" else number)
                        )
                        if (state == TelephonyManager.CALL_STATE_RINGING) {
                            val now = System.currentTimeMillis()
                            // A sighting keeps the repeat window alive even when
                            // call screening never ran for the first call.
                            store.recordCall(number, now)
                            store.appendLog(
                                LogEntry(
                                    timeMillis = now,
                                    numberDisplay = number.ifBlank { "Withheld" },
                                    source = "telephony",
                                    actionLabel = "sighting",
                                    reason = "phone saw the ring; screening may not have run for this call"
                                )
                            )
                        }
                    } catch (t: Throwable) {
                        // Diagnostics must never crash the watch.
                    }
                }
            }
            phoneListener = listener
            manager.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
            SpikeStore(this).logEvent("PHONE", "listener registered")
        } catch (t: Throwable) {
            SpikeStore(this).logEvent("PHONE", "listener failed: " + t.javaClass.simpleName)
        }
    }

    private fun stateName(state: Int): String = when (state) {
        TelephonyManager.CALL_STATE_IDLE -> "IDLE"
        TelephonyManager.CALL_STATE_RINGING -> "RINGING"
        TelephonyManager.CALL_STATE_OFFHOOK -> "OFFHOOK"
        else -> "code $state"
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        registerPhoneListener()
        return START_STICKY
    }

    override fun onDestroy() {
        SpikeStore(this).let { it.watchRunning = false; it.logEvent("WATCH", "watch service destroyed") }
        handler.removeCallbacksAndMessages(null)
        try {
            @Suppress("DEPRECATION")
            phoneListener?.let { listener ->
                getSystemService(TelephonyManager::class.java)?.listen(listener, PhoneStateListener.LISTEN_NONE)
            }
        } catch (t: Throwable) {
            // Shutting down; nothing useful to do.
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Breakthrough focus",
            NotificationManager.IMPORTANCE_LOW
        ).apply { description = "Shows while Breakthrough focus mode is watching calls." }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_call)
            .setContentTitle("Breakthrough focus is on")
            .setContentText("Watching for VIP and repeat callers. Turn focus off in the app to stop.")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

    companion object {
        private const val CHANNEL_ID = "breakthrough_focus_watch"
        private const val NOTIF_ID = 1001
        private const val POLL_MS = 1000L

        fun start(context: Context) {
            val intent = Intent(context, WatchService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WatchService::class.java))
        }
    }
}
