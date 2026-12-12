package org.alraqib

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.VideoView

internal class ReminderOverlay(private val service: ObserverService) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var panel: View? = null
    private var video: VideoView? = null
    private var listening = false
    private val timeout = Runnable { close(true) }
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { close(false) }
    }

    fun show(): Boolean {
        if (panel != null) return true
        if (Strikes.showing || service.getSystemService(KeyguardManager::class.java).isKeyguardLocked ||
            !service.getSystemService(PowerManager::class.java).isInteractive) return false
        val ctx = ContextThemeWrapper(service, R.style.RaqibTheme)
        val pad = (16 * ctx.resources.displayMetrics.density).toInt()
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(RaqibUi.navy)
            setPadding(pad, pad, pad, pad)
        }
        fun text(res: Int, size: Float) = TextView(ctx).apply {
            RaqibUi.text(this, size, true)
            setText(res); gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER; setPadding(0, 0, 0, pad / 2)
            root.addView(this)
        }
        text(R.string.overlay_title, 20f).setTextColor(RaqibUi.accent)
        text(R.string.verse, 23f)
        val error = text(R.string.video_not_picked, 16f).apply { visibility = View.GONE }
        val frame = FrameLayout(ctx).apply { background = RaqibUi.shape(ctx, RaqibUi.card, 16, RaqibUi.edge) }
        root.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))
        val player = VideoView(ctx)
        frame.addView(player, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        root.addView(Button(ctx).apply {
            RaqibUi.action(this, outline = true)
            setText(R.string.emergency_exit)
            setOnClickListener { close(true) }
        })
        // Window is touchable for our own controls, but never receives key/navigation input.
        // Do not draw across status/navigation bars or impersonate a system screen.
        val params = WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.OPAQUE).apply {
                gravity = Gravity.CENTER
                setTitle(ctx.getString(R.string.overlay_title))
            }
        try { wm.addView(root, params) }
        catch (_: RuntimeException) { return false }
        panel = root
        video = player
        Strikes.showing = true
        try {
            service.registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), Context.RECEIVER_NOT_EXPORTED)
            listening = true
        } catch (_: RuntimeException) { close(false); return false }
        fun fallback(res: Int) {
            error.setText(res); error.setTextColor(RaqibUi.alert); error.visibility = View.VISIBLE; frame.visibility = View.INVISIBLE
            main.removeCallbacks(timeout); main.postDelayed(timeout, 10_000L)
        }
        main.postDelayed(timeout, 60_000L)
        val clip = VideoSetting.file(service)
        if (clip == null) fallback(R.string.video_not_picked) else try {
            player.setOnCompletionListener { close(true) }
            player.setOnErrorListener { _, _, _ -> fallback(R.string.video_play_error); true }
            player.setVideoPath(clip.absolutePath)
            player.start()
        } catch (_: RuntimeException) { fallback(R.string.video_play_error) }
        return true
    }

    fun close(clearStrikes: Boolean) {
        val shown = panel ?: return
        panel = null
        main.removeCallbacks(timeout)
        if (listening) { runCatching { service.unregisterReceiver(screenOff) }; listening = false }
        video?.setOnErrorListener(null)
        video?.setOnCompletionListener(null)
        runCatching { video?.stopPlayback() }
        video = null
        runCatching { wm.removeViewImmediate(shown) }
        Strikes.showing = false
        if (clearStrikes) Strikes.clear(service)
    }
}
