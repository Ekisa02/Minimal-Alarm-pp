package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.io.Serializable

@Entity(tableName = "alarms")
data class Alarm(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val hour: Int,
    val minute: Int,
    val isEnabled: Boolean = true,
    val label: String = "",
    val daysOfWeek: String = "", // e.g., "1,2,3,4,5,6,7" (1 = Mon, 7 = Sun) or empty for non-repeating
    val ringtoneUri: String = "default", // "default" or file:// absolute path
    val ringtoneLabel: String = "Default Alert",
    val isVibrate: Boolean = true,
    val snoozeCount: Int = 0
) : Serializable {
    
    // Check if the alarm repeats on certain days
    val isRepeating: Boolean
        get() = daysOfWeek.isNotEmpty()

    // Formatted time display
    val formattedTime: String
        get() {
            val period = if (hour >= 12) "PM" else "AM"
            val displayHour = when {
                hour == 0 -> 12
                hour > 12 -> hour - 12
                else -> hour
            }
            return String.format("%02d:%02d %s", displayHour, minute, period)
        }
}
