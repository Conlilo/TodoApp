package com.example.gamechecklist

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

object Notifier {
    const val CHANNEL = "reminders"

    fun createChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Nhắc việc game", NotificationManager.IMPORTANCE_HIGH)
            )
        }
    }

    private fun pending(ctx: Context, gameId: String): PendingIntent {
        val intent = Intent(ctx, ReminderReceiver::class.java)
            .setData(Uri.parse("gamechecklist://reminder/$gameId")) // để mỗi game một PendingIntent riêng
            .putExtra("gameId", gameId)
        return PendingIntent.getBroadcast(
            ctx, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun cancel(ctx: Context, gameId: String) {
        ctx.getSystemService(AlarmManager::class.java).cancel(pending(ctx, gameId))
    }

    /** Mỗi game một báo thức: sẽ nổ trước giờ reset; khi nổ, receiver tự đặt lần kế tiếp. */
    fun rescheduleAll(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val data = Repo.load(ctx)
        val now = System.currentTimeMillis()
        val at = nextReminderMs(now, data.settings)
        val canExact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        for (g in data.games) {
            val pi = pending(ctx, g.id)
            if (!data.settings.notify) {
                am.cancel(pi)
                continue
            }
            try {
                if (canExact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } catch (e: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            }
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    @SuppressLint("MissingPermission")
    override fun onReceive(ctx: Context, intent: Intent) {
        val gameId = intent.getStringExtra("gameId")
        val data = Repo.load(ctx)
        val game = data.games.find { it.id == gameId }

        if (game != null && data.settings.notify) {
            val n = expiringCount(data, game.id, System.currentTimeMillis())
            val nm = NotificationManagerCompat.from(ctx)
            if (n > 0 && nm.areNotificationsEnabled()) {
                Notifier.createChannel(ctx)
                val open = PendingIntent.getActivity(
                    ctx, 0, Intent(ctx, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val notif = NotificationCompat.Builder(ctx, Notifier.CHANNEL)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle(game.name)
                    .setContentText("Còn $n việc chưa làm trước khi reset")
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .build()
                nm.notify(game.id.hashCode(), notif)
            }
        }
        Notifier.rescheduleAll(ctx) // đặt lần nhắc của ngày kế tiếp
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Notifier.rescheduleAll(ctx)
    }
}
