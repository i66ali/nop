package com.alisadeghi.tradingpro

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object SignalNotifications {
    private const val CH_ID = "signals"

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CH_ID, "سیگنال‌های معاملاتی", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "هشدار سیگنال‌های BUY و SELL همراه حد ورود، حدضرر و حدسود"
                enableVibration(true)
                setSound(
                    android.provider.Settings.System.DEFAULT_NOTIFICATION_URI,
                    android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                )
            }
            manager.createNotificationChannel(ch)
        }
    }

    fun notifySignal(context: Context, signal: SignalRecord) {
        ensureChannels(context)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val d = signal.symbol.digits
        val title = if (signal.side == "BUY") "▲ سیگنال خرید ${signal.symbol.name}" else "▼ سیگنال فروش ${signal.symbol.name}"
        val text = "${signal.timeframe} | ورود ${Formats.price(signal.entry, d)} | TP ${Formats.price(signal.takeProfit, d)} | SL ${Formats.price(signal.stopLoss, d)}"
        val launch = Intent(context, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_SIGNAL_ID, signal.id)
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pending = PendingIntent.getActivity(
            context, signal.id.hashCode(), launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (android.os.Build.VERSION.SDK_INT >= 26)
            NotificationCompat.Builder(context, CH_ID)
        else NotificationCompat.Builder(context, "legacy")
        val notification: Notification = builder
            .setSmallIcon(R.drawable.ic_stat_signal)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(
                "$text\nاطمینان فنی: ${signal.confidence}%\nبرای مشاهده چارت و انتخاب اجرای معامله لمس کنید."
            ))
            .setContentIntent(pending)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setVibrate(longArrayOf(0, 350, 150, 350))
            .build()
        manager.notify(signal.id.hashCode(), notification)
    }

    /** ارسال اختیاری به تلگرام */
    fun sendTelegram(token: String, chatId: String, text: String): Boolean {
        if (token.isBlank() || chatId.isBlank()) return false
        return runCatching {
            val u = URL("https://api.telegram.org/bot$token/sendMessage?chat_id=" +
                URLEncoder.encode(chatId, "UTF-8") + "&text=" + URLEncoder.encode(text, "UTF-8"))
            val conn = u.openConnection() as HttpURLConnection
            conn.connectTimeout = 8000; conn.readTimeout = 8000
            val code = conn.responseCode
            conn.disconnect()
            code in 200..299
        }.getOrElse { false }
    }
}
