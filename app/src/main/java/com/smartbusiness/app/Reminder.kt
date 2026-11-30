package com.smartbusiness.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.TimeUnit

object Notifier {
    fun show(c: Context, id: Int, title: String, text: String) {
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = c.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("rappels", "Smart Business", NotificationManager.IMPORTANCE_DEFAULT))
        val pi = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(c, "rappels").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi).setAutoCancel(true).build()
        runCatching { nm.notify(id, n) }
    }
}

/** Rappel quotidien : dettes à recouvrer + stocks bas. */
class ReminderWorker(ctx: Context, p: WorkerParameters) : Worker(ctx, p) {
    override fun doWork(): Result {
        val c = applicationContext
        Cfg.init(c); Store.init(c)
        val debts = Store.debts.filter { it.rest > 0.001 }
        val low = Store.products.filter { Store.stockOf(it) <= it.min }
        val msgs = mutableListOf<String>()
        if (debts.isNotEmpty()) msgs += t("${debts.size} dette(s) client à recouvrer : ${money(debts.sumOf { it.rest })}", "${debts.size} customer debt(s) to collect: ${money(debts.sumOf { it.rest })}")
        if (low.isNotEmpty()) msgs += t("Stock bas : ", "Low stock: ") + low.take(4).joinToString { it.name }
        if (msgs.isNotEmpty()) Notifier.show(c, 1, "Smart Business", msgs.joinToString("\n"))
        return Result.success()
    }
}

/** Synchronisation en arrière-plan (dès que le réseau revient) + sauvegarde quotidienne à 23h GMT. */
class SyncWorker(ctx: Context, p: WorkerParameters) : Worker(ctx, p) {
    override fun doWork(): Result {
        val c = applicationContext
        Cfg.init(c); Store.init(c)
        Sync.run(c)
        return Result.success()
    }
}

object Reminders {
    private val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun schedule(c: Context) {
        WorkManager.getInstance(c).enqueueUniquePeriodicWork("smart_reminders", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS).build())
    }

    private fun delayTo23Utc(): Long {
        val c = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        val now = c.timeInMillis
        c.set(Calendar.HOUR_OF_DAY, 23); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        if (c.timeInMillis <= now) c.add(Calendar.DAY_OF_MONTH, 1)
        return c.timeInMillis - now
    }

    fun scheduleSync(c: Context) {
        val wm = WorkManager.getInstance(c)
        wm.enqueueUniquePeriodicWork("sync_daily_23h_gmt", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(24, TimeUnit.HOURS).setInitialDelay(delayTo23Utc(), TimeUnit.MILLISECONDS).setConstraints(net).build())
        wm.enqueueUniquePeriodicWork("sync_live", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).setConstraints(net).build())
    }

    fun cancelSync(c: Context) {
        val wm = WorkManager.getInstance(c)
        wm.cancelUniqueWork("sync_daily_23h_gmt"); wm.cancelUniqueWork("sync_live")
    }
}
