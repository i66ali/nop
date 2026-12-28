package com.alisadeghi.tradingpro

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.core.content.ContextCompat

/** سرویس Foreground که حتی با بسته‌بودن اپ، هر pollSeconds یک‌بار ۱۰۰ بازار برتر نوبیتکس را اسکن می‌کند. */
class AlertService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Prefs.init(applicationContext)
        val notif = SignalNotifications.let {
            SignalNotifications.ensureChannels(this)
            val builder = if (android.os.Build.VERSION.SDK_INT >= 26)
                androidx.core.app.NotificationCompat.Builder(this, "signals")
            else androidx.core.app.NotificationCompat.Builder(this, "legacy")
            builder.setSmallIcon(R.drawable.ic_stat_signal)
                .setContentTitle("پایش سیگنال فعال است")
                .setPriority(androidx.core.app.NotificationCompat.PRIORITY_LOW)
                .build()
        }
        startForeground(1001, notif)

        scope.launch {
            while (isActive) {
                if (Prefs.alertsEnabled && Prefs.serviceEnabled) {
                    runCatching {
                        AlertsEngine.scanTopMarkets(
                            applicationContext,
                            Prefs.scannerQuoteCurrency,
                            listOf("5m", "15m", "1h"),
                            Prefs.indicator
                        )
                    }
                }
                delay(Prefs.pollSeconds * 1000L)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    companion object {
        fun start(context: Context) {
            val intent = Intent(context, AlertService::class.java)
            if (android.os.Build.VERSION.SDK_INT >= 26) ContextCompat.startForegroundService(context, intent)
            else context.startService(intent)
        }
        fun stop(context: Context) {
            context.stopService(Intent(context, AlertService::class.java))
        }
    }
}
