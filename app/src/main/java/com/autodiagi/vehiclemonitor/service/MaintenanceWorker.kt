package com.autodiagi.vehiclemonitor.service

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.work.*
import com.autodiagi.vehiclemonitor.analysis.*
import com.autodiagi.vehiclemonitor.data.AppDatabase
import com.autodiagi.vehiclemonitor.ui.MainActivity
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

internal fun scheduleMaintenance(context: Context, enabled: Boolean) {
    val jobs = WorkManager.getInstance(context)
    if (enabled) jobs.enqueueUniquePeriodicWork("vehicle-maintenance",ExistingPeriodicWorkPolicy.KEEP,
        PeriodicWorkRequestBuilder<MaintenanceWorker>(24,TimeUnit.HOURS).build())
    else {
        jobs.cancelUniqueWork("vehicle-maintenance")
        context.getSystemService(NotificationManager::class.java).cancel(9420)
    }
}

class MaintenanceWorker(context: Context, params: WorkerParameters): CoroutineWorker(context,params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val manager = ctx.getSystemService(NotificationManager::class.java)
        val db = AppDatabase.getDatabase(ctx)
        val car = db.vehicleDao().getSelectedProfileOnce()
        val count = car?.let { profile ->
            db.maintenanceDao().getSchedules(profile.id).first().count {
                MaintenanceDueCalculator.evaluate(it.lastServiceDateUtc,it.lastServiceOdometerKm,
                    it.lastServiceEngineHours,it.intervalDays,it.intervalDistanceKm,it.intervalEngineHours,
                    System.currentTimeMillis(),profile.odometerKm.takeIf { km -> km > 0 }?.toDouble(),null)
                    .status in setOf(MaintenanceStatus.DUE,MaintenanceStatus.OVERDUE)
            }
        } ?: 0
        if (count == 0 || !ctx.getSharedPreferences("settings",0).getBoolean("maintenance",false)) {
            manager.cancel(9420)
            return Result.success()
        }
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED) return Result.success()
        manager.createNotificationChannel(NotificationChannel("maintenance","Service reminders",NotificationManager.IMPORTANCE_DEFAULT))
        val intent = PendingIntent.getActivity(ctx,9420, Intent(ctx,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
        manager.notify(9420, Notification.Builder(ctx,"maintenance").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("AutoDiag · service due").setContentText("$count reminders in Garage")
            .setAutoCancel(true).setContentIntent(intent).build())
        return Result.success()
    }
}
