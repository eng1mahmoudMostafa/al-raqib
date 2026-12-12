package org.alraqib

import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import android.provider.Settings

internal fun accessibilityEnabled(context: Context): Boolean {
    val target = ComponentName(context, ObserverService::class.java)
    return Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        .orEmpty().split(':').mapNotNull { ComponentName.unflattenFromString(it) }.contains(target)
}

internal object Tamper {
    private const val WINDOW = 10 * 60 * 1000L
    private const val DEDUP = 15_000L
    private var last = -WINDOW
    private fun prefs(context: Context) = context.getSharedPreferences("managed_options", Context.MODE_PRIVATE)
    fun armed(context: Context) = prefs(context).getBoolean("tamper_armed", false)
    @Synchronized fun setArmed(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("tamper_armed", value).apply()
        last = -WINDOW
    }

    @Synchronized fun observedRemoval(context: Context) {
        val owner = Owner(context)
        if (!armed(context) || !owner.isOwner || !runCatching { owner.managed }.getOrDefault(false)) return
        if (context.getSystemService(KeyguardManager::class.java).isKeyguardLocked) return
        val now = SystemClock.elapsedRealtime()
        if (now - last < DEDUP) return
        val repeat = now - last < WINDOW
        last = now
        val dpm = context.getSystemService(DevicePolicyManager::class.java)
        if (repeat) {
            val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
            // Never infer a reboot succeeded or retry when its result is unknown. Disarm before calling it.
            val store = prefs(context)
            if (boot >= 0 && store.getInt("last_reboot_boot", -1) != boot &&
                store.edit().putInt("last_reboot_boot", boot).putBoolean("tamper_armed", false).commit()) {
                if (runCatching { dpm.reboot(ComponentName(context, AdminReceiver::class.java)) }.isSuccess) return
            }
        }
        runCatching { dpm.lockNow() }
    }
}
