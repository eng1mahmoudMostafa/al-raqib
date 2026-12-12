package org.alraqib

import android.accessibilityservice.AccessibilityService
import android.os.SystemClock
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.net.URI

class ObserverService : AccessibilityService() {
    companion object {
        private var connected: ObserverService? = null // Read and assigned on the main thread.
        internal fun isConnected() = connected != null
        internal fun offerReminder(): Boolean = connected?.reminderOverlay?.show() == true
    }
    private val reminderOverlay by lazy { ReminderOverlay(this) }
    private fun disconnectOverlay() {
        if (connected === this) connected = null
        reminderOverlay.close(false)
    }
    private val addressIds = mapOf(
        "com.android.chrome" to listOf("url_bar"),
        "org.mozilla.firefox" to listOf("mozac_browser_toolbar_url_view", "url_bar"),
        "org.mozilla.fenix" to listOf("mozac_browser_toolbar_url_view", "url_bar")
    )
    private val main = Handler(Looper.getMainLooper())
    private var lastBack = -2_000L
    @Volatile private var ready = false

    override fun onServiceConnected() {
        connected = this
        // VPN normally initializes first; don't query Room or block the accessibility main thread.
        Thread({ ready = runCatching { Hosts.init(this) }.isSuccess }, "observer-hosts").start()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !ready || Strikes.showing) return
        val pkg = event.packageName?.toString() ?: return
        val ids = addressIds[pkg] ?: return
        val now = SystemClock.elapsedRealtime()
        if (now - lastBack < 1_500L) return
        val active = rootInActiveWindow ?: return
        try {
            if (active.packageName?.toString() != pkg) return
            for (id in ids) {
                val nodes = active.findAccessibilityNodeInfosByViewId("$pkg:id/$id")
                val blocked = inspect(nodes)
                if (blocked != null) {
                    lastBack = now
                    if (Strikes.record(this, blocked) >= 2) performGlobalAction(GLOBAL_ACTION_HOME)
                    else backIfStillBlocked(pkg, blocked, 3)
                    return
                }
            }
        } finally { recycle(active) }
    }

    private fun backIfStillBlocked(pkg: String, matched: String, remaining: Int) {
        if (!ready || Strikes.showing || remaining <= 0) return
        val active = rootInActiveWindow ?: return
        val stillBlocked = try {
            active.packageName?.toString() == pkg && addressIds.getValue(pkg).any { id ->
                inspect(active.findAccessibilityNodeInfosByViewId("$pkg:id/$id")) == matched
            }
        } finally { recycle(active) }
        if (stillBlocked && performGlobalAction(GLOBAL_ACTION_BACK) && remaining > 1) {
            main.postDelayed({ backIfStillBlocked(pkg, matched, remaining - 1) }, 300)
        }
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        ready = false
        disconnectOverlay()
        main.removeCallbacksAndMessages(null)
        if (!accessibilityEnabled(this)) Tamper.observedRemoval(this)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnectOverlay()
        super.onDestroy()
    }

    private fun inspect(nodes: List<AccessibilityNodeInfo>): String? {
        try {
            for (node in nodes) {
                // No on-type events, passwords, focused editable fields, or search-query capture.
                if (!node.isVisibleToUser || node.isPassword || (node.isEditable && node.isFocused)) continue
                val value = node.text?.toString()?.trim() ?: continue
                if (value.isEmpty() || value.length > 2048 || value.any(Char::isWhitespace)) continue
                val candidate = if (value.contains("://")) value else "https://$value"
                val uri = runCatching { URI(candidate) }.getOrNull() ?: continue
                if (uri.scheme !in listOf("http", "https") || uri.rawUserInfo != null) continue
                val blocked = uri.host?.let(Hosts::match)
                if (blocked != null) return blocked
            }
            return null
        } finally { nodes.forEach(::recycle) }
    }

    @Suppress("DEPRECATION")
    private fun recycle(node: AccessibilityNodeInfo) { node.recycle() }
    override fun onInterrupt() = Unit
}
