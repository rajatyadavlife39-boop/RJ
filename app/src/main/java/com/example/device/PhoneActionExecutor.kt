package com.example.device

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.ContactOption

private const val TAG = "PhoneActionExecutor"

data class ActionExecutionResult(
    val success: Boolean,
    val summary: String,
    val launchedExternal: Boolean = false
)

class PhoneActionExecutor(private val context: Context) {

    private val appContext = context.applicationContext
    private val cameraManager: CameraManager? =
        appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
    private val audioManager: AudioManager? =
        appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val knownPackages = mapOf(
        "youtube" to "com.google.android.youtube",
        "yt" to "com.google.android.youtube",
        "whatsapp" to "com.whatsapp",
        "chrome" to "com.android.chrome",
        "browser" to "com.android.chrome",
        "maps" to "com.google.android.apps.maps",
        "google maps" to "com.google.android.apps.maps",
        "gmail" to "com.google.android.gm",
        "email" to "com.google.android.gm",
        "mail" to "com.google.android.gm",
        "spotify" to "com.spotify.music",
        "instagram" to "com.instagram.android",
        "insta" to "com.instagram.android",
        "calculator" to "com.google.android.calculator",
        "calc" to "com.google.android.calculator",
        "calendar" to "com.google.android.calendar",
        "clock" to "com.google.android.deskclock",
        "alarm" to "com.google.android.deskclock",
        "phonepe" to "com.phonepe.app",
        "gpay" to "com.google.android.apps.nbu.paisa.user",
        "google pay" to "com.google.android.apps.nbu.paisa.user",
        "paytm" to "net.one97.paytm"
    )

    private var torchState: Boolean = false

    fun isTorchOn(): Boolean = torchState

    fun getMediaVolumePercent(): Int {
        val am = audioManager ?: return 0
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        return ((cur * 100f) / max).toInt().coerceIn(0, 100)
    }

    fun setMediaVolumePercent(percent: Int): ActionExecutionResult {
        val am = audioManager ?: return ActionExecutionResult(false, "Volume control available nahi hai.")
        val clamped = percent.coerceIn(0, 100)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val target = ((clamped / 100f) * max).toInt().coerceIn(0, max)
        return try {
            am.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
            ActionExecutionResult(true, "Media volume $clamped% par set kar diya.")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to set volume", e)
            ActionExecutionResult(false, "Volume badalne mein dikkat aayi.")
        }
    }

    fun adjustVolume(direction: String?): ActionExecutionResult {
        val am = audioManager ?: return ActionExecutionResult(false, "Volume control available nahi hai.")
        val dir = direction?.lowercase().orEmpty()
        return try {
            when {
                dir.contains("mute") || dir.contains("band") || dir.contains("silent") -> {
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, AudioManager.FLAG_SHOW_UI)
                    ActionExecutionResult(true, "Media volume mute kar diya.")
                }
                dir.contains("max") || dir.contains("full") -> {
                    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, max, AudioManager.FLAG_SHOW_UI)
                    ActionExecutionResult(true, "Media volume full kar diya.")
                }
                dir.contains("down") || dir.contains("kam") || dir.contains("low") -> {
                    am.adjustStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_LOWER,
                        AudioManager.FLAG_SHOW_UI
                    )
                    ActionExecutionResult(true, "Volume thoda kam kar diya (${getMediaVolumePercent()}%).")
                }
                else -> {
                    am.adjustStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_RAISE,
                        AudioManager.FLAG_SHOW_UI
                    )
                    ActionExecutionResult(true, "Volume thoda badha diya (${getMediaVolumePercent()}%).")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to adjust volume", e)
            ActionExecutionResult(false, "Volume adjust nahi ho paya.")
        }
    }

    fun toggleTorch(enable: Boolean? = null): ActionExecutionResult {
        val cm = cameraManager ?: return ActionExecutionResult(false, "Is phone par flashlight control nahi mila.")
        return try {
            val target = enable ?: !torchState
            val cameraId = cm.cameraIdList.firstOrNull { id ->
                val chars = cm.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                hasFlash && facing == CameraCharacteristics.LENS_FACING_BACK
            } ?: cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }

            if (cameraId == null) {
                ActionExecutionResult(false, "Is device mein flash LED available nahi hai.")
            } else {
                cm.setTorchMode(cameraId, target)
                torchState = target
                val msg = if (target) "Torch chalu kar di." else "Torch band kar di."
                ActionExecutionResult(true, msg)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Torch toggle failed", e)
            ActionExecutionResult(false, "Torch abhi toggle nahi ho payi — camera kisi aur app mein use ho sakta hai.")
        }
    }

    fun openWifiPanel(): ActionExecutionResult {
        return try {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
            } else {
                Intent(Settings.ACTION_WIFI_SETTINGS)
            }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(intent)
            ActionExecutionResult(true, "Wi-Fi aur internet panel khol diya.", launchedExternal = true)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open Wi-Fi panel", e)
            ActionExecutionResult(false, "Wi-Fi settings nahi khul payi.")
        }
    }

    fun openBluetoothSettings(): ActionExecutionResult {
        return try {
            val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(intent)
            ActionExecutionResult(true, "Bluetooth settings khol di.", launchedExternal = true)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open Bluetooth settings", e)
            ActionExecutionResult(false, "Bluetooth settings nahi khul payi.")
        }
    }

    fun openApp(rawAppName: String): ActionExecutionResult {
        val cleaned = rawAppName.trim().lowercase()
        if (cleaned.isBlank()) {
            return ActionExecutionResult(false, "App ka naam samajh nahi aaya.")
        }

        if (cleaned.contains("setting")) {
            return try {
                val intent = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                appContext.startActivity(intent)
                ActionExecutionResult(true, "Settings khol di.", launchedExternal = true)
            } catch (e: Exception) {
                ActionExecutionResult(false, "Settings nahi khul payi.")
            }
        }

        if (cleaned.contains("camera") || cleaned.contains("कैमरा")) {
            return try {
                val intent = Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                appContext.startActivity(intent)
                ActionExecutionResult(true, "Camera khol diya.", launchedExternal = true)
            } catch (e: Exception) {
                ActionExecutionResult(false, "Camera app nahi khul paya.")
            }
        }

        val pm = appContext.packageManager
        val directPkg = knownPackages.entries.firstOrNull { (k, _) ->
            cleaned.contains(k) || k.contains(cleaned)
        }?.value

        if (directPkg != null) {
            val launch = pm.getLaunchIntentForPackage(directPkg)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                appContext.startActivity(launch)
                return ActionExecutionResult(true, "${rawAppName.trim()} khol diya.", launchedExternal = true)
            }
        }

        // Fallback: search installed launcher apps by label
        return try {
            val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = pm.queryIntentActivities(mainIntent, 0)
            val match = resolved.firstOrNull { info ->
                val label = info.loadLabel(pm).toString().lowercase()
                label.contains(cleaned) || cleaned.contains(label)
            }
            if (match != null) {
                val launch = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    appContext.startActivity(launch)
                    return ActionExecutionResult(
                        true,
                        "${match.loadLabel(pm)} khol diya.",
                        launchedExternal = true
                    )
                }
            }
            ActionExecutionResult(
                false,
                "${rawAppName.trim()} phone mein nahi mila. Aap app drawer se khol sakte hain."
            )
        } catch (e: Exception) {
            Log.e(TAG, "App launch search failed", e)
            ActionExecutionResult(false, "${rawAppName.trim()} abhi nahi khul paya.")
        }
    }

    fun setAlarm(hour: Int, minute: Int, message: String?): ActionExecutionResult {
        val h = hour.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, h)
                putExtra(AlarmClock.EXTRA_MINUTES, m)
                putExtra(AlarmClock.EXTRA_MESSAGE, message?.take(80) ?: "RJ Assistant Alarm")
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
            val formatted = String.format("%02d:%02d", h, m)
            ActionExecutionResult(true, "$formatted ka alarm Clock app mein set karne ke liye khol diya.", launchedExternal = true)
        } catch (e: Exception) {
            Log.e(TAG, "Alarm intent failed", e)
            ActionExecutionResult(false, "Alarm app nahi khul paya. Clock app se alarm laga sakte hain.")
        }
    }

    fun setTimer(seconds: Int, message: String?): ActionExecutionResult {
        val length = seconds.coerceIn(1, 86400)
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, length)
                putExtra(AlarmClock.EXTRA_MESSAGE, message?.take(80) ?: "RJ Timer")
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
            val mins = length / 60
            val label = if (mins > 0) "$mins minute" else "$length second"
            ActionExecutionResult(true, "$label ka timer chalu karne ke liye khol diya.", launchedExternal = true)
        } catch (e: Exception) {
            Log.e(TAG, "Timer intent failed", e)
            ActionExecutionResult(false, "Timer app nahi khul paya.")
        }
    }

    fun hasContactsPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED

    fun findContactsByName(nameQuery: String): List<ContactOption> {
        if (!hasContactsPermission()) return emptyList()
        val query = nameQuery.trim()
        if (query.isBlank()) return emptyList()

        val results = mutableListOf<ContactOption>()
        val seen = mutableSetOf<String>()
        return try {
            val cursor = appContext.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
                arrayOf("%$query%"),
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )
            cursor?.use { c ->
                val nameIdx = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (c.moveToNext() && results.size < 6) {
                    val name = c.getString(nameIdx)?.trim().orEmpty()
                    val num = c.getString(numIdx)?.trim().orEmpty()
                    val key = "${name.lowercase()}|${num.filter { it.isDigit() }}"
                    if (name.isNotBlank() && num.isNotBlank() && seen.add(key)) {
                        results.add(ContactOption(name = name, phoneNumber = num))
                    }
                }
            }
            results
        } catch (e: Exception) {
            Log.e(TAG, "Contact lookup failed", e)
            emptyList()
        }
    }

    fun openDialer(phoneNumber: String?, displayName: String?): ActionExecutionResult {
        return try {
            val uri = if (!phoneNumber.isNullOrBlank()) {
                Uri.parse("tel:${Uri.encode(phoneNumber)}")
            } else {
                Uri.parse("tel:")
            }
            val intent = Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(intent)
            val label = displayName?.takeIf { it.isNotBlank() } ?: phoneNumber.orEmpty()
            ActionExecutionResult(true, "$label ka dialer khol diya — tap karke call karein.", launchedExternal = true)
        } catch (e: Exception) {
            Log.e(TAG, "Dialer intent failed", e)
            ActionExecutionResult(false, "Phone dialer nahi khul paya.")
        }
    }

    fun openSmsComposer(phoneNumber: String?, messageBody: String?, displayName: String?): ActionExecutionResult {
        return try {
            val uri = if (!phoneNumber.isNullOrBlank()) {
                Uri.parse("smsto:${Uri.encode(phoneNumber)}")
            } else {
                Uri.parse("smsto:")
            }
            val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
                if (!messageBody.isNullOrBlank()) {
                    putExtra("sms_body", messageBody)
                }
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
            val label = displayName?.takeIf { it.isNotBlank() } ?: phoneNumber ?: "message"
            ActionExecutionResult(true, "$label ke liye message app mein draft taiyaar hai.", launchedExternal = true)
        } catch (e: Exception) {
            Log.e(TAG, "SMS intent failed", e)
            ActionExecutionResult(false, "Messages app nahi khul paya.")
        }
    }

    fun openShareSheet(text: String): ActionExecutionResult {
        return try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }
            val chooser = Intent.createChooser(intent, "Share karein")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(chooser)
            ActionExecutionResult(true, "Share sheet khol di.", launchedExternal = true)
        } catch (e: Exception) {
            Log.e(TAG, "Share sheet failed", e)
            ActionExecutionResult(false, "Share sheet nahi khul payi.")
        }
    }
}
