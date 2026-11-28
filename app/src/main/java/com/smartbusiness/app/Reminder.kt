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
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Rappel quotidien : dettes à recouvrer + stocks bas / ruptures. */
class ReminderWorker(ctx: Context, p: WorkerParameters) : Worker(ctx, p) {
    override fun doWork(): Result {
        val c = applicationContext
        Store.init(c)
        val debts = Store.debts.filter { it.rest > 0.001 }
        val low = Store.products.filter { it.stock <= it.min }
        val msgs = mutableListOf<String>()
        if (debts.isNotEmpty()) msgs += "${debts.size} dette(s) client à recouvrer : ${money(debts.sumOf { it.rest })}"
        if (low.isNotEmpty()) msgs += "Stock bas : " + low.take(4).joinToString { it.name }
        if (msgs.isEmpty()) return Result.success()
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return Result.success()
        val nm = c.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("rappels", "Rappels", NotificationManager.IMPORTANCE_DEFAULT))
        val pi = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(c, "rappels")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Smart Business")
            .setContentText(msgs.joinToString(" · "))
            .setStyle(NotificationCompat.BigTextStyle().bigText(msgs.joinToString("\n")))
            .setContentIntent(pi).setAutoCancel(true).build()
        runCatching { nm.notify(1, n) }
        return Result.success()
    }
}

object Reminders {
    fun schedule(c: Context) {
        WorkManager.getInstance(c).enqueueUniquePeriodicWork(
            "smart_reminders", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS).build()
        )
    }
}
