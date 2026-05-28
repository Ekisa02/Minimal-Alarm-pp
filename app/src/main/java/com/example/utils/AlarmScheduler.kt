package com.example.utils

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.MainActivity
import com.example.data.Alarm
import com.example.receiver.AlarmReceiver
import java.util.Calendar

object AlarmScheduler {
    private const val TAG = "AlarmScheduler"

    fun schedule(context: Context, alarm: Alarm) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        
        // Skip scheduling if alarm is disabled
        if (!alarm.isEnabled) {
            cancel(context, alarm)
            return
        }

        val triggerTime = calculateNextTriggerTime(alarm.hour, alarm.minute, alarm.daysOfWeek)

        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra("ALARM_ID", alarm.id)
            putExtra("ALARM_HOUR", alarm.hour)
            putExtra("ALARM_MINUTE", alarm.minute)
            putExtra("ALARM_LABEL", alarm.label)
            putExtra("ALARM_RINGTONE_URI", alarm.ringtoneUri)
            putExtra("ALARM_VIBRATE", alarm.isVibrate)
        }

        // PendingIntent for local broadcast to start ringing
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            alarm.id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )

        // PendingIntent to show main app if user clicks on the scheduled alarm clock
        val showAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val showAppPendingIntent = PendingIntent.getActivity(
            context,
            alarm.id,
            showAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // For modern Android (SDK 31+), check canScheduleExactAlarms
                if (alarmManager.canScheduleExactAlarms()) {
                    val alarmClockInfo = AlarmManager.AlarmClockInfo(triggerTime, showAppPendingIntent)
                    alarmManager.setAlarmClock(alarmClockInfo, pendingIntent)
                    Log.d(TAG, "Exact alarm scheduled successfully at $triggerTime for Alarm ID: ${alarm.id}")
                } else {
                    // Fallback to non-exact trigger if exact alarm permission is denied
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerTime,
                        pendingIntent
                    )
                    Log.d(TAG, "Inexact alarm scheduled (fallback) at $triggerTime for Alarm ID: ${alarm.id}")
                }
            } else {
                val alarmClockInfo = AlarmManager.AlarmClockInfo(triggerTime, showAppPendingIntent)
                alarmManager.setAlarmClock(alarmClockInfo, pendingIntent)
                Log.d(TAG, "Alarm clock scheduled at $triggerTime for Alarm ID: ${alarm.id}")
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException scheduling exact alarm. Trying fallback.", e)
            try {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerTime,
                    pendingIntent
                )
            } catch (ex: Exception) {
                Log.e(TAG, "Failed fallback scheduling completely", ex)
            }
        }
    }

    fun cancel(context: Context, alarm: Alarm) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, AlarmReceiver::class.java)
        
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            alarm.id,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_MUTABLE
        )

        if (pendingIntent != null) {
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
            Log.d(TAG, "Canceled scheduled alarm with ID: ${alarm.id}")
        }
    }

    // Helper method to compute exact upcoming trigger time in mills
    fun calculateNextTriggerTime(hour: Int, minute: Int, daysOfWeek: String): Long {
        val calendar = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        val enabledDays = daysOfWeek.split(",")
            .filter { it.isNotEmpty() }
            .map { it.toInt() }

        if (enabledDays.isEmpty()) {
            // One-time alarm: if scheduled time has already passed today, set it for tomorrow
            if (calendar.timeInMillis <= System.currentTimeMillis()) {
                calendar.add(Calendar.DAY_OF_YEAR, 1)
            }
            return calendar.timeInMillis
        } else {
            // Repeating alarm: find the closest enabled day of the week
            var daysToAdd = 0
            while (daysToAdd < 8) {
                val queryCalendar = (calendar.clone() as Calendar).apply {
                    add(Calendar.DAY_OF_YEAR, daysToAdd)
                }
                
                // Map calendar day to our Mon=1, ..., Sun=7 convention
                val queryDayOfWeek = queryCalendar.get(Calendar.DAY_OF_WEEK)
                val appDay = when (queryDayOfWeek) {
                    Calendar.MONDAY -> 1
                    Calendar.TUESDAY -> 2
                    Calendar.WEDNESDAY -> 3
                    Calendar.THURSDAY -> 4
                    Calendar.FRIDAY -> 5
                    Calendar.SATURDAY -> 6
                    Calendar.SUNDAY -> 7
                    else -> 1
                }

                if (enabledDays.contains(appDay)) {
                    // Check if targeted time on this day is in the future
                    if (daysToAdd == 0 && queryCalendar.timeInMillis <= System.currentTimeMillis()) {
                        // Already passed today, skip to look for next day
                    } else {
                        return queryCalendar.timeInMillis
                    }
                }
                daysToAdd++
            }
            return calendar.timeInMillis
        }
    }
}
