package com.tccue.app

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.qlyst.shared.ListeningRule
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Hält die App beim Mithören wach. Ohne Vordergrunddienst friert Android sie kurz nach dem
 * Sperren ein: Die Verbindung stirbt und der Cue-Alarm bleibt aus.
 *
 * Ob mitgehört wird, entscheidet allein [com.qlyst.shared.ShowRuntime]; der Dienst folgt nur.
 */
class ListeningService : Service() {
    private val runtime get() = (application as QLystApplication).runtime
    private val platform get() = (application as QLystApplication).platform
    private val scope = MainScope()
    private var cpu: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> runtime.stopListening()
            ACTION_CHECK -> {
                val list = intent.getStringExtra(EXTRA_CHECKLIST)
                val item = intent.getStringExtra(EXTRA_ITEM)
                if (list != null && item != null) scope.launch { runtime.client.checkFromBanner(list, item) }
            }
            else -> showNotification()
        }
        // Nach einem Abschuss nicht von selbst wiederkommen: Gestartet wird nur vom Nutzer
        return START_NOT_STICKY
    }

    private fun showNotification() {
        val banner = platform.banner ?: return stopSelf()
        val notification = platform.notifier.build(banner)
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(Notifier.BANNER_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(Notifier.BANNER_ID, notification)
        }
        isRunning = true
        stayAwake()
    }

    private fun stayAwake() {
        if (cpu != null) return
        cpu = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "qlyst:listening")
            .apply { acquire(ListeningRule.maximum.inWholeMilliseconds + 60_000) }
        @Suppress("DEPRECATION")
        wifi = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "qlyst:listening")
            .apply { acquire() }
    }

    /** App in der Übersicht weggewischt. */
    override fun onTaskRemoved(rootIntent: Intent?) = runtime.stopListening()

    override fun onDestroy() {
        isRunning = false
        cpu?.let { if (it.isHeld) it.release() }
        wifi?.let { if (it.isHeld) it.release() }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.tccue.app.STOP"
        const val ACTION_CHECK = "com.tccue.app.CHECK"
        const val EXTRA_CHECKLIST = "checklist"
        const val EXTRA_ITEM = "item"

        var isRunning = false
            private set
    }
}
