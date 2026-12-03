package com.example.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import java.util.concurrent.atomic.AtomicInteger

enum class TradingNotificationCategory {
    LIVE_TRADE,
    WITHDRAWAL,
    ALERT_TRAINING
}

/**
 * Posts real Android system notifications across dedicated high-importance channels
 * for Live AI Agent trades, withdrawal requests & profit milestones, price alerts,
 * and local Neural Network training checkpoints.
 */
class TradingNotificationManager(private val context: Context) {

    companion object {
        const val CHANNEL_LIVE_TRADES = "spikepulse_live_trades"
        const val CHANNEL_WITHDRAWALS = "spikepulse_withdrawals"
        const val CHANNEL_ALERTS_TRAINING = "spikepulse_alerts_training"
    }

    private val notificationIdSeq = AtomicInteger(1000)

    init {
        ensureChannelsCreated()
    }

    fun hasPostNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    fun ensureChannelsCreated() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return

        val tradesChannel = NotificationChannel(
            CHANNEL_LIVE_TRADES,
            context.getString(R.string.notif_channel_trades),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Live per-symbol AI agent trade entries, SL/TP exits, trailing stops, and Risk VETO alerts"
        }

        val withdrawalsChannel = NotificationChannel(
            CHANNEL_WITHDRAWALS,
            context.getString(R.string.notif_channel_withdrawals),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Profit milestone payout alerts, withdrawal drafts, confirmations, and status updates"
        }

        val alertsChannel = NotificationChannel(
            CHANNEL_ALERTS_TRAINING,
            context.getString(R.string.notif_channel_alerts),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Triggered symbol price alerts and .spm neural training completion checkpoints"
        }

        manager.createNotificationChannels(listOf(tradesChannel, withdrawalsChannel, alertsChannel))
    }

    fun postNotification(
        category: TradingNotificationCategory,
        title: String,
        body: String
    ) {
        if (!hasPostNotificationPermission()) return
        ensureChannelsCreated()

        val channelId = when (category) {
            TradingNotificationCategory.LIVE_TRADE -> CHANNEL_LIVE_TRADES
            TradingNotificationCategory.WITHDRAWAL -> CHANNEL_WITHDRAWALS
            TradingNotificationCategory.ALERT_TRAINING -> CHANNEL_ALERTS_TRAINING
        }
        val priority = when (category) {
            TradingNotificationCategory.LIVE_TRADE,
            TradingNotificationCategory.WITHDRAWAL -> NotificationCompat.PRIORITY_HIGH
            TradingNotificationCategory.ALERT_TRAINING -> NotificationCompat.PRIORITY_DEFAULT
        }

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            category.ordinal,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(priority)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)

        runCatching {
            NotificationManagerCompat.from(context)
                .notify(notificationIdSeq.getAndIncrement(), builder.build())
        }
    }
}
