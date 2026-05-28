package com.example.service

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.data.AlarmDatabase
import com.example.utils.AlarmScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

class AlarmRingService : Service() {
    private var mediaPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null

    companion object {
        private const val TAG = "AlarmRingService"
        const val CHANNEL_ID = "ALARM_RING_CHANNEL"
        const val NOTIFICATION_ID = 888

        const val ACTION_RING = "com.example.action.RING"
        const val ACTION_DISMISS = "com.example.action.DISMISS"
        const val ACTION_SNOOZE = "com.example.action.SNOOZE"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_RING
        val alarmId = intent?.getIntExtra("ALARM_ID", -1) ?: -1
        val label = intent?.getStringExtra("ALARM_LABEL") ?: "Alarm"
        val ringtoneUriStr = intent?.getStringExtra("ALARM_RINGTONE_URI") ?: "default"
        val vibrate = intent?.getBooleanExtra("ALARM_VIBRATE", true) ?: true

        Log.d(TAG, "onStartCommand Action: $action, ID: $alarmId")

        when (action) {
            ACTION_RING -> {
                startRinging(alarmId, label, ringtoneUriStr, vibrate)
            }
            ACTION_DISMISS -> {
                dismissAlarm(alarmId)
            }
            ACTION_SNOOZE -> {
                snoozeAlarm(alarmId)
            }
        }

        return START_NOT_STICKY
    }

    private fun startRinging(alarmId: Int, label: String, ringtoneUriStr: String, vibrate: Boolean) {
        // 1. Play audio
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
            
            var uri: Uri? = null
            if (ringtoneUriStr != "default") {
                val f = File(ringtoneUriStr)
                if (f.exists()) {
                    uri = Uri.fromFile(f)
                }
            }
            if (uri == null) {
                // System alarm/ringtone fallback
                uri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_RINGTONE)
            }

            mediaPlayer = MediaPlayer().apply {
                setDataSource(this@AlarmRingService, uri!!)
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                isLooping = true
                prepare()
                start()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error playing ringtone", e)
            // Fallback play built-in simple beep or system sound
            try {
                mediaPlayer = MediaPlayer.create(
                    this,
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ).apply {
                    isLooping = true
                    start()
                }
            } catch (ex: Exception) {
                Log.e(TAG, "Complete media player failure", ex)
            }
        }

        // 2. Vibrate
        if (vibrate) {
            vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vibratorManager = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vibratorManager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }

            val pattern = longArrayOf(0, 500, 500) // Vibrate 500ms, pause 500ms
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0)) // Loop from start
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(pattern, 0)
            }
        }

        // 3. Start foreground with high priority notification
        showNotificationAndStartForeground(alarmId, label)
    }

    private fun dismissAlarm(alarmId: Int) {
        stopRinging()
        
        if (alarmId != -1) {
            val db = AlarmDatabase.getDatabase(this)
            CoroutineScope(Dispatchers.IO).launch {
                val alarm = db.alarmDao().getAlarmById(alarmId)
                if (alarm != null) {
                    if (!alarm.isRepeating) {
                        // Deactivate one-time alarm
                        val updated = alarm.copy(isEnabled = false, snoozeCount = 0)
                        db.alarmDao().updateAlarm(updated)
                        Log.d(TAG, "One-time Alarm ID: ${alarm.id} marked as disabled.")
                    } else {
                        // Repeating alarm, reset snooze and schedule its next occurrence
                        val updated = alarm.copy(snoozeCount = 0)
                        db.alarmDao().updateAlarm(updated)
                        AlarmScheduler.schedule(this@AlarmRingService, updated)
                        Log.d(TAG, "Repeating Alarm ID: ${alarm.id} reset and scheduled next.")
                    }
                }
            }
        }
        stopSelf()
    }

    private fun snoozeAlarm(alarmId: Int) {
        stopRinging()

        if (alarmId != -1) {
            val db = AlarmDatabase.getDatabase(this)
            CoroutineScope(Dispatchers.IO).launch {
                val alarm = db.alarmDao().getAlarmById(alarmId)
                if (alarm != null) {
                    val nextSnoozeCount = alarm.snoozeCount + 1
                    
                    // Add 5 minutes to CURRENT time for snooze
                    val calendar = java.util.Calendar.getInstance().apply {
                        add(java.util.Calendar.MINUTE, 5)
                    }
                    val sHour = calendar.get(java.util.Calendar.HOUR_OF_DAY)
                    val sMinute = calendar.get(java.util.Calendar.MINUTE)

                    val ephemeralAlarm = alarm.copy(
                        hour = sHour,
                        minute = sMinute,
                        snoozeCount = nextSnoozeCount
                        // Keep daysOfWeek blank so it does not repeat, trigger is singular
                    )
                    
                    // We temporarily schedule the snoozed occurrence using a high unique negative ID,
                    // or schedule in the future referencing the primary alarm configuration.
                    // For the sake of simplicity and robustness, we can schedule a temporary trigger time 5 mins into the future
                    // under the same Alarm ID.
                    val snoozeTriggerTime = calendar.timeInMillis
                    
                    // Re-register via scheduler with manual adjustment
                    val intent = Intent(this@AlarmRingService, com.example.receiver.AlarmReceiver::class.java).apply {
                        putExtra("ALARM_ID", alarm.id)
                        putExtra("ALARM_HOUR", sHour)
                        putExtra("ALARM_MINUTE", sMinute)
                        putExtra("ALARM_LABEL", "${alarm.label} (Snoozed $nextSnoozeCount)")
                        putExtra("ALARM_RINGTONE_URI", alarm.ringtoneUri)
                        putExtra("ALARM_VIBRATE", alarm.isVibrate)
                    }

                    val pendingIntent = PendingIntent.getBroadcast(
                        this@AlarmRingService,
                        alarm.id,
                        intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                    )

                    val alarmManager = getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                    if (alarmManager != null) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && alarmManager.canScheduleExactAlarms()) {
                            alarmManager.setAlarmClock(
                                AlarmManager.AlarmClockInfo(snoozeTriggerTime, null),
                                pendingIntent
                            )
                        } else {
                            alarmManager.setAndAllowWhileIdle(
                                AlarmManager.RTC_WAKEUP,
                                snoozeTriggerTime,
                                pendingIntent
                            )
                        }
                        Log.d(TAG, "Snoozed Alarm ID: ${alarm.id} scheduled for ${sHour}:${sMinute}")
                    }
                }
            }
        }
        stopSelf()
    }

    private fun stopRinging() {
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
            mediaPlayer = null
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping media player", e)
        }
        vibrator?.cancel()
        vibrator = null
    }

    private fun showNotificationAndStartForeground(alarmId: Int, label: String) {
        val appIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val appPendingIntent = PendingIntent.getActivity(
            this,
            alarmId,
            appIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )

        val dismissIntent = Intent(this, AlarmRingService::class.java).apply {
            action = ACTION_DISMISS
            putExtra("ALARM_ID", alarmId)
        }
        val dismissPendingIntent = PendingIntent.getService(
            this,
            alarmId + 100000,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )

        val snoozeIntent = Intent(this, AlarmRingService::class.java).apply {
            action = ACTION_SNOOZE
            putExtra("ALARM_ID", alarmId)
        }
        val snoozePendingIntent = PendingIntent.getService(
            this,
            alarmId + 200000,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Alarm Ringing")
            .setContentText(label)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(appPendingIntent)
            .setFullScreenIntent(appPendingIntent, true) // crucial for heads-up
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Dismiss", dismissPendingIntent)
            .addAction(android.R.drawable.ic_popup_sync, "Snooze (5m)", snoozePendingIntent)
            .build()

        startForeground(NOTIFICATION_ID, notification)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Alarm Rings",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Critical channel for playing active alarms"
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                enableVibration(false) // Let standard service vibrate
                setSound(null, null) // Silence built-in system ding
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        stopRinging()
        super.onDestroy()
    }
}
