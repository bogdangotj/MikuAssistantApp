package com.miku.assistant

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Looper
import android.os.Handler

/** Автопроверка обновлений раз в день: всплывашка в приложении или уведомление, когда приложение закрыто. */
object UpdateCheck {
    const val EXTRA_OPEN_UPDATE = "miku_open_update"
    private const val CHANNEL_ID = "miku_updates"
    private const val NOTIF_ID = 302
    private const val PERIOD_MS = 24L * 60 * 60 * 1000
    private const val MIN_GAP_MS = 23L * 60 * 60 * 1000 // запас, чтобы проверка реально была раз в сутки
    private const val REQUEST_CODE = 41

    /** Колбэк активного экрана: если он есть, обновление показываем всплывашкой, а не уведомлением. */
    @Volatile var onUpdateAvailable: ((Updater.Release) -> Unit)? = null

    private fun alarmIntent(ctx: Context): PendingIntent {
        val i = Intent(ctx, UpdateCheckReceiver::class.java).setAction("com.miku.assistant.CHECK_UPDATE")
        return PendingIntent.getBroadcast(ctx, REQUEST_CODE, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** Поставить ежедневный будильник проверки (или снять, если автопроверка выключена). */
    fun schedule(ctx: Context) {
        val pm = PrefsManager(ctx)
        try {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            if (!pm.autoUpdateCheck) {
                am.cancel(alarmIntent(ctx))
                return
            }
            val first = System.currentTimeMillis() + 60_000L
            am.setInexactRepeating(AlarmManager.RTC_WAKEUP, first, PERIOD_MS, alarmIntent(ctx))
        } catch (_: Throwable) {}
    }

    /** Проверить обновления, если с прошлой проверки прошло больше суток. Работает в фоне. */
    fun checkIfDue(ctx: Context, force: Boolean = false) {
        val pm = PrefsManager(ctx)
        if (!force && !pm.autoUpdateCheck) return
        val now = System.currentTimeMillis()
        if (!force && now - pm.lastUpdateCheck < MIN_GAP_MS) return
        pm.lastUpdateCheck = now
        val (rel, _) = Updater.fetchLatest(pm.githubToken)
        if (rel == null) return
        val cur = Updater.currentVersion(ctx)
        if (!Updater.isNewer(rel.version, cur)) return
        if (pm.updateNotifiedVersion == rel.version) return
        pm.updateNotifiedVersion = rel.version
        val cb = onUpdateAvailable
        if (cb != null) {
            Handler(Looper.getMainLooper()).post {
                val active = onUpdateAvailable
                if (active != null) active(rel) else notifyUpdate(ctx, rel)
            }
        } else {
            notifyUpdate(ctx, rel)
        }
    }

    private fun notifyUpdate(ctx: Context, rel: Updater.Release) {
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        try {
            val mgr = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            mgr.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Обновления ${Theme.agentName()}", NotificationManager.IMPORTANCE_DEFAULT))
            val i = Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(EXTRA_OPEN_UPDATE, true)
            val pi = PendingIntent.getActivity(ctx, 2, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val firstLine = rel.notes.lineSequence().firstOrNull { it.isNotBlank() }?.take(120)
            val n = Notification.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Доступно обновление ${Theme.agentName()} ${rel.version}")
                .setContentText(firstLine ?: "Нажми, чтобы установить")
                .setStyle(Notification.BigTextStyle().bigText(rel.notes.take(400).ifBlank { "Нажми, чтобы открыть и установить обновление." }))
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            mgr.notify(NOTIF_ID, n)
        } catch (_: Throwable) {}
    }
}

/** Срабатывает по ежедневному будильнику и проверяет обновления в фоне. */
class UpdateCheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        val app = context.applicationContext
        Thread {
            try { UpdateCheck.checkIfDue(app) } catch (_: Throwable) {} finally { pending.finish() }
        }.start()
    }
}
