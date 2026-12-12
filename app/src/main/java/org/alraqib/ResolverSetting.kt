package org.alraqib

import android.content.Context

internal object ResolverSetting {
    private fun settings(context: Context) = context.getSharedPreferences("dns", Context.MODE_PRIVATE)
    fun enabled(context: Context) = settings(context).getBoolean("public_resolver", false)
    fun set(context: Context, enabled: Boolean) { settings(context).edit().putBoolean("public_resolver", enabled).apply() }
}
