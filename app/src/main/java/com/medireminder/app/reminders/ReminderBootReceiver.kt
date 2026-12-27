package com.medireminder.app.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.medireminder.app.StepTrackingService
import androidx.room.Room
import com.medireminder.app.data.AppDatabase
import com.medireminder.app.data.MIGRATION_1_2
import com.medireminder.app.data.MIGRATION_2_3
import com.medireminder.app.data.MIGRATION_3_4
import com.medireminder.app.data.MIGRATION_4_5
import com.medireminder.app.data.MIGRATION_5_6
import com.medireminder.app.data.MIGRATION_6_7
import com.medireminder.app.data.MIGRATION_7_8
import com.medireminder.app.data.MIGRATION_8_9
import com.medireminder.app.data.MIGRATION_9_10
import com.medireminder.app.data.MIGRATION_10_11
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != Intent.ACTION_TIME_CHANGED &&
            action != Intent.ACTION_TIMEZONE_CHANGED) return

        com.medireminder.app.IbadahReminderReceiver.restore(context.applicationContext)

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "medi-reminder-v2.db"
                ).addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                    MIGRATION_7_8,
                    MIGRATION_8_9,
                    MIGRATION_9_10,
                    MIGRATION_10_11
                ).build()
                db.dao().allMedicines().forEach {
                    ReminderScheduler.scheduleMedicine(context.applicationContext, it)
                }
                db.dao().allAppointments().forEach {
                    ReminderScheduler.scheduleAppointment(context.applicationContext, it)
                }
                ReminderScheduler.scheduleDailyHealthTips(context.applicationContext)
                db.close()
                val stepPrefs = context.getSharedPreferences("medi_reminder_steps", Context.MODE_PRIVATE)
                val trackingPatientId = stepPrefs.getLong(StepTrackingService.KEY_TRACKING_PATIENT_ID, 0L)
                if (stepPrefs.getBoolean(StepTrackingService.KEY_TRACKING_ENABLED, false) && trackingPatientId > 0L) {
                    val serviceIntent = Intent(context, StepTrackingService::class.java)
                        .setAction(StepTrackingService.ACTION_START)
                        .putExtra(StepTrackingService.EXTRA_PATIENT_ID, trackingPatientId)
                    if (android.os.Build.VERSION.SDK_INT >= 26) ContextCompat.startForegroundService(context, serviceIntent)
                    else context.startService(serviceIntent)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
