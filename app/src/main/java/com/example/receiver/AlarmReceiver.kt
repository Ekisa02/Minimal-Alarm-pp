package com.example.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.AlarmDatabase
import com.example.service.AlarmRingService
import com.example.utils.AlarmScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class AlarmReceiver : BroadcastReceiver() {
    companion object {
        private const val TAG = "AlarmReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        Log.d(TAG, "onReceive intent action: $action")

        if (action == Intent.ACTION_BOOT_COMPLETED || 
            action == "android.intent.action.QUICKBOOT_POWERON" || 
            action == "com.htc.intent.action.QUICKBOOT_POWERON") {
            
            Log.d(TAG, "Device rebooted. Rescheduling all enabled alarms.")
            rescheduleAllAlarms(context)
            return
        }

        // Otherwise, it represents an active alarm trigger
        val alarmId = intent.getIntExtra("ALARM_ID", -1)
        val alarmLabel = intent.getStringExtra("ALARM_LABEL") ?: "Alarm"
        val ringtoneUri = intent.getStringExtra("ALARM_RINGTONE_URI") ?: "default"
        val vibrate = intent.getBooleanExtra("ALARM_VIBRATE", true)

        Log.d(TAG, "Triggered Alarm ID: $alarmId - Label: $alarmLabel")

        val serviceIntent = Intent(context, AlarmRingService::class.java).apply {
            putExtra("ALARM_ID", alarmId)
            putExtra("ALARM_LABEL", alarmLabel)
            putExtra("ALARM_RINGTONE_URI", ringtoneUri)
            putExtra("ALARM_VIBRATE", vibrate)
        }

        try {
            ContextCompat.startForegroundService(context, serviceIntent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed starting foreground alarm ring service", e)
        }
    }

    private fun rescheduleAllAlarms(context: Context) {
        val db = AlarmDatabase.getDatabase(context)
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // Fetch first snapshot of database and find enabled alarms
                val alarms = db.alarmDao().getAllAlarms().first()
                var scheduledCount = 0
                for (alarm in alarms) {
                    if (alarm.isEnabled) {
                        AlarmScheduler.schedule(context, alarm)
                        scheduledCount++
                    }
                }
                Log.d(TAG, "Rescheduled $scheduledCount verified alarms successfully after boot.")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to reschedule alarms after boot", e)
            }
        }
    }
}
