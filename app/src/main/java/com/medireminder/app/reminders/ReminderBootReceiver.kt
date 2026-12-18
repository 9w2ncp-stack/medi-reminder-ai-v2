package com.medireminder.app.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_TIME_CHANGED &&
            action != Intent.ACTION_TIMEZONE_CHANGED) return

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
                    MIGRATION_8_9
                ).build()
                db.dao().allMedicines().forEach {
                    ReminderScheduler.scheduleMedicine(context.applicationContext, it)
                }
                db.dao().allAppointments().forEach {
                    ReminderScheduler.scheduleAppointment(context.applicationContext, it)
                }
                ReminderScheduler.scheduleDailyHealthTips(context.applicationContext)
                db.close()
            } finally {
                pending.finish()
            }
        }
    }
}
