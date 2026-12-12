package org.alraqib

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.UserManager

class AdminReceiver : DeviceAdminReceiver() {
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        val prefs = adminLog(context)
        prefs.edit().putInt("requests", (prefs.getInt("requests", 0) + 1).coerceAtLeast(1))
            .putLong("last", System.currentTimeMillis()).apply()
        // Return a warning to Settings; never cover the OS confirmation or stop the owner from leaving.
        return context.getString(R.string.admin_disable_warning, context.getString(R.string.verse))
    }
}

internal fun adminLog(context: Context) = context.getSharedPreferences("admin_local_events", Context.MODE_PRIVATE)

internal class Owner(private val context: Context) {
    private val admin = ComponentName(context, AdminReceiver::class.java)
    private val dpm = context.getSystemService(DevicePolicyManager::class.java)
    private val pkg = context.packageName
    val isOwner get() = dpm.isDeviceOwnerApp(pkg)
    val managed get() = isOwner && (dpm.getAlwaysOnVpnPackage(admin) == pkg ||
        pkg in dpm.getUserControlDisabledPackages(admin) || dpm.isUninstallBlocked(admin, pkg) ||
        dpm.getUserRestrictions(admin).getBoolean(UserManager.DISALLOW_CONFIG_VPN) || dpm.isLockTaskPermitted(pkg))

    fun enable() {
        check(isOwner)
        check(dpm.getAlwaysOnVpnPackage(admin).let { it == null || it == pkg })
        val already = managed
        try {
            dpm.setAlwaysOnVpnPackage(admin, pkg, false) // A split-route DNS filter cannot serve lockdown traffic.
            dpm.setUninstallBlocked(admin, pkg, true)
            dpm.setUserControlDisabledPackages(admin, listOf(pkg))
            dpm.addUserRestriction(admin, UserManager.DISALLOW_CONFIG_VPN)
            dpm.setLockTaskPackages(admin, arrayOf(pkg))
            dpm.setLockTaskFeatures(admin, DevicePolicyManager.LOCK_TASK_FEATURE_NONE)
        } catch (failure: Exception) {
            if (!already) runCatching { disable() }
            throw failure
        }
    }

    fun disable() {
        check(isOwner)
        Tamper.setArmed(context, false)
        // Attempt each independent cleanup even if another fails.
        val operations: List<() -> Unit> = listOf(
            { dpm.setLockTaskPackages(admin, emptyArray()) },
            { dpm.clearUserRestriction(admin, UserManager.DISALLOW_CONFIG_VPN) },
            { if (dpm.getAlwaysOnVpnPackage(admin) == pkg) dpm.setAlwaysOnVpnPackage(admin, null, false) },
            { dpm.setUserControlDisabledPackages(admin, emptyList()) },
            { dpm.setUninstallBlocked(admin, pkg, false) }
        )
        var error: Exception? = null
        for (operation in operations) try { operation() } catch (e: Exception) { if (error == null) error = e }
        error?.let { throw it }
    }

    fun canUseLockTask(): Boolean = isOwner && dpm.isLockTaskPermitted(pkg)
}
