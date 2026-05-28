package com.example.utils

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

data class CustomRingtone(
    val name: String,
    val uriString: String, // String representation of File path: e.g. "file:///data/.../files/ringtones/morning.mp3"
    val file: File
)

object RingtoneStorageManager {
    private const val TAG = "RingtoneStorageManager"
    private const val RINGTONE_DIR = "ringtones"

    // Gets the directory where uploaded ringtones are stored in internal memory
    private fun getRingtoneDirectory(context: Context): File {
        val dir = File(context.filesDir, RINGTONE_DIR)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    // Helper to get name of file from URI
    fun getFileName(context: Context, uri: Uri): String {
        var result: String? = null
        if (uri.scheme == "content") {
            try {
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (index != -1) {
                            result = cursor.getString(index)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error getting file name from content resolver", e)
            }
        }
        if (result == null) {
            result = uri.path
            val cut = result?.lastIndexOf('/') ?: -1
            if (cut != -1) {
                result = result?.substring(cut + 1)
            }
        }
        return result ?: "uploaded_sound_${System.currentTimeMillis()}"
    }

    // Saves an external URI sound to internal app ringtones storage
    fun saveCustomRingtone(context: Context, uri: Uri): CustomRingtone? {
        val fileName = getFileName(context, uri)
        val targetDir = getRingtoneDirectory(context)
        // Clean file name to prevent directory traversal attacks and replace spaces
        val safeFileName = fileName.replace(Regex("[^a-zA-Z0-9.-]"), "_")
        val targetFile = File(targetDir, safeFileName)

        return try {
            val inputStream: InputStream? = context.contentResolver.openInputStream(uri)
            if (inputStream != null) {
                FileOutputStream(targetFile).use { outputStream ->
                    val buffer = ByteArray(4 * 1024) // 4k buffer
                    var read: Int
                    while (inputStream.read(buffer).also { read = it } != -1) {
                        outputStream.write(buffer, 0, read)
                    }
                    outputStream.flush()
                }
                inputStream.close()
                Log.d(TAG, "Successfully saved custom ringtone to: ${targetFile.absolutePath}")
                CustomRingtone(
                    name = fileName,
                    uriString = targetFile.absolutePath,
                    file = targetFile
                )
            } else {
                null
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save custom ringtone", e)
            null
        }
    }

    // Fetches all custom ringtones uploaded by user
    fun getCustomRingtones(context: Context): List<CustomRingtone> {
        val dir = getRingtoneDirectory(context)
        val files = dir.listFiles() ?: return emptyList()
        return files.filter { it.isFile && isAudioFile(it) }.map { file ->
            // Reconstruct friendly display name: replace underscores back to spaces or use original
            val displayName = file.name.replace("_", " ")
            CustomRingtone(
                name = displayName,
                uriString = file.absolutePath,
                file = file
            )
        }
    }

    // Deletes an uploaded ringtone from the file system
    fun deleteCustomRingtone(file: File): Boolean {
        return try {
            if (file.exists()) {
                file.delete()
            } else {
                false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete ringtone", e)
            false
        }
    }

    private fun isAudioFile(file: File): Boolean {
        val extension = file.extension.lowercase()
        return listOf("mp3", "wav", "ogg", "m4a", "aac", "amr", "flac").contains(extension)
    }
}
