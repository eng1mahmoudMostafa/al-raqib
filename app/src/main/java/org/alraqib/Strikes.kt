package org.alraqib

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast

internal object Strikes {
    private const val WINDOW = 10 * 60 * 1000L
    private const val DUPLICATE = 12_000L
    private val main = Handler(Looper.getMainLooper())
    private val hits = LinkedHashMap<String, Long>()
    private val attempts = ArrayDeque<Long>(3)
    private var pending = false
    private fun settings(context: Context) = context.getSharedPreferences("reminder_policy", Context.MODE_PRIVATE)
    fun threshold(context: Context) = settings(context).getInt("threshold", 1).coerceIn(1, 3)
    fun setThreshold(context: Context, value: Int) {
        require(value in 1..3)
        settings(context).edit().putInt("threshold", value).apply()
        clear(context)
    }
    @Volatile var showing = false

    @Synchronized fun record(context: Context, matchedDomain: String): Int {
        val now = SystemClock.elapsedRealtime()
        expire(now, threshold(context))
        if (showing) return 0
        if (now - (hits[matchedDomain] ?: -DUPLICATE) < DUPLICATE) return attempts.size
        if (hits.size >= 64) hits.remove(hits.keys.first())
        hits[matchedDomain] = now
        if (attempts.size == 3) attempts.removeFirst()
        attempts.addLast(now)
        val count = attempts.size
        val threshold = threshold(context)
        val warning = when {
            count >= threshold -> R.string.strike_three
            count == 1 -> R.string.warning
            else -> R.string.warning_two
        }
        // Do not retain a browsing history. Only the bounded, in-memory dedup map is kept.
        val notify = count < threshold || !pending
        if (count >= threshold) pending = true
        if (notify) main.post { alert(context.applicationContext, warning) }
        return count
    }

    @Synchronized fun pending(context: Context): Boolean {
        expire(SystemClock.elapsedRealtime(), threshold(context))
        return pending
    }
    @Synchronized fun count(context: Context): Int {
        val threshold = threshold(context)
        expire(SystemClock.elapsedRealtime(), threshold)
        return attempts.size.coerceAtMost(threshold)
    }

    @Synchronized fun clear(context: Context) {
        hits.clear()
        pending = false
        attempts.clear()
        context.getSystemService(NotificationManager::class.java).cancel(90)
    }

    private fun expire(now: Long, threshold: Int) {
        while (attempts.firstOrNull()?.let { now - it >= WINDOW } == true) attempts.removeFirst()
        if (attempts.size < threshold) pending = false
        hits.entries.removeAll { now - it.value >= DUPLICATE }
    }

    private fun alert(context: Context, warning: Int) {
        if (warning == R.string.strike_three && !pending(context)) return
        if (warning != R.string.strike_three) Toast.makeText(context, warning, Toast.LENGTH_SHORT).show()
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("warnings", context.getString(R.string.alerts_channel), NotificationManager.IMPORTANCE_HIGH))
        val open = if (warning == R.string.strike_three) Intent(context, ReminderActivity::class.java) else Intent(context, MainActivity::class.java)
        val action = PendingIntent.getActivity(context, warning, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (warning == R.string.strike_three && ObserverService.offerReminder()) {
            nm.cancel(90)
            return
        }
        try {
            nm.notify(90, Notification.Builder(context, "warnings").setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle(context.getString(R.string.app_name)).setContentText(context.getString(warning))
                .setContentIntent(action).setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).build())
        } catch (_: SecurityException) { /* Notifications are optional; the dashboard shows pending state. */ }
    }
}
