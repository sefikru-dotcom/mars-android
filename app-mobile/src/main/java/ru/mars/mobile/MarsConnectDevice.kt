package ru.mars.mobile

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.core.content.edit
import ru.mars.network.repository.MusicRepository
import java.util.UUID

/**
 * Stable per-device Mars Connect identity for the mobile client (W3).
 *
 * The device id must survive app reinstalls only as far as the OS allows: the Android
 * Settings.Secure.ANDROID_ID is stable per app-signing/user on modern Android, so it is
 * the primary source; when it is unavailable (`null`/blank, e.g. restricted profiles) a
 * random UUID is generated once and persisted in private prefs. Either way the id is
 * generated exactly once and never changes afterwards — other devices key their
 * "playing on <device>" chip and CONTROL_CMD targeting off it.
 *
 * The human-readable name is the phone model ([Build.MODEL]) so the device list on the
 * laptop shows «Pixel 8» instead of «Android».
 */
object MarsConnectDevice {

    private const val PREFS = "mars-connect-device"
    private const val KEY_DEVICE_ID = "device_id"

    /** Stable device id for REGISTER frames; created lazily on first call. */
    fun deviceId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(KEY_DEVICE_ID, null)?.takeIf { it.isNotBlank() }?.let { return it }
        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull()?.takeIf { it.isNotBlank() && it != "null" }
        val id = androidId ?: "android-" + UUID.randomUUID().toString()
        prefs.edit { putString(KEY_DEVICE_ID, id) }
        return id
    }

    /** Device name shown in other clients' device lists. */
    fun deviceName(): String = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android"

    /** Repository wired with this device's stable Mars Connect identity. */
    fun createRepository(context: Context): MusicRepository = MusicRepository(
        deviceId = deviceId(context),
        deviceName = deviceName(),
    )
}
