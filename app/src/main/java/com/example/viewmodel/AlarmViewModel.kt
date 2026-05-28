package com.example.viewmodel

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.Alarm
import com.example.data.AlarmDatabase
import com.example.data.AlarmRepository
import com.example.utils.AlarmScheduler
import com.example.utils.CustomRingtone
import com.example.utils.RingtoneStorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AlarmViewModel(application: Application) : AndroidViewModel(application) {
    private val TAG = "AlarmViewModel"
    private val database = AlarmDatabase.getDatabase(application)
    private val repository = AlarmRepository(database.alarmDao())

    // UI state for reactive list of alarms from Room
    val alarms = repository.allAlarms.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    // UI state for custom ringtones loaded from the app's internal file system
    private val _customRingtones = MutableStateFlow<List<CustomRingtone>>(emptyList())
    val customRingtones: StateFlow<List<CustomRingtone>> = _customRingtones.asStateFlow()

    init {
        loadCustomRingtones()
    }

    // Refresh custom ringtones list from internal directory
    fun loadCustomRingtones() {
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) {
                RingtoneStorageManager.getCustomRingtones(getApplication())
            }
            _customRingtones.value = list
            Log.d(TAG, "Loaded ${list.size} uploaded ringtones")
        }
    }

    // Insert an alarm
    fun saveAlarm(alarm: Alarm) {
        viewModelScope.launch(Dispatchers.IO) {
            val insertedId = repository.insert(alarm)
            val finalAlarm = alarm.copy(id = insertedId.toInt())
            
            withContext(Dispatchers.Main) {
                if (finalAlarm.isEnabled) {
                    AlarmScheduler.schedule(getApplication(), finalAlarm)
                } else {
                    AlarmScheduler.cancel(getApplication(), finalAlarm)
                }
            }
            Log.d(TAG, "Saved alarm ID: ${finalAlarm.id}")
        }
    }

    // Toggle alarm on/off
    fun toggleAlarm(alarm: Alarm) {
        viewModelScope.launch(Dispatchers.IO) {
            val updated = alarm.copy(isEnabled = !alarm.isEnabled)
            repository.update(updated)
            
            withContext(Dispatchers.Main) {
                if (updated.isEnabled) {
                    AlarmScheduler.schedule(getApplication(), updated)
                } else {
                    AlarmScheduler.cancel(getApplication(), updated)
                }
            }
            Log.d(TAG, "Toggled Alarm ID: ${alarm.id} to enabled=${updated.isEnabled}")
        }
    }

    // Delete an alarm
    fun deleteAlarm(alarm: Alarm) {
        viewModelScope.launch(Dispatchers.IO) {
            // Cancel pending OS intent
            withContext(Dispatchers.Main) {
                AlarmScheduler.cancel(getApplication(), alarm)
            }
            repository.delete(alarm)
            Log.d(TAG, "Deleted Alarm ID: ${alarm.id}")
        }
    }

    // Upload an MP3/Audio file picker selection
    fun uploadCustomRingtone(uri: Uri) {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                RingtoneStorageManager.saveCustomRingtone(getApplication(), uri)
            }
            if (saved != null) {
                loadCustomRingtones()
                Log.d(TAG, "Successfully uploaded sound to: ${saved.uriString}")
            }
        }
    }

    // Delete a custom ringtone file from storage and reset configured alarms pointing to it
    fun deleteCustomRingtone(customRingtone: CustomRingtone) {
        viewModelScope.launch(Dispatchers.IO) {
            val fileDeleted = RingtoneStorageManager.deleteCustomRingtone(customRingtone.file)
            if (fileDeleted) {
                loadCustomRingtones()
                
                // Keep the database consistent: update any alarm pointing to this deleted file back to 'default'
                val currentAlarms = alarms.value
                for (alarm in currentAlarms) {
                    if (alarm.ringtoneUri == customRingtone.uriString) {
                        val resetAlarm = alarm.copy(
                            ringtoneUri = "default",
                            ringtoneLabel = "Default Alert"
                        )
                        repository.update(resetAlarm)
                        
                        // Reschedule if enabled to update the intent URI safely
                        if (resetAlarm.isEnabled) {
                            withContext(Dispatchers.Main) {
                                AlarmScheduler.schedule(getApplication(), resetAlarm)
                            }
                        }
                    }
                }
                Log.d(TAG, "Ringtone file deleted. Cleaned dependent alarms.")
            }
        }
    }
}
