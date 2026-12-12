package org.alraqib

import android.app.Activity
import android.app.KeyguardManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.MediaController
import android.widget.VideoView

class ReminderActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var failed = false
    private var position = 0
    private var lockedByUs = false
    private var handlingStrike = false
    private var deadline = 0L
    private var done = false
    private lateinit var fallback: TextView
    private lateinit var display: VideoView
    private val release = Runnable { leave() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handlingStrike = savedInstanceState?.getBoolean("strike") ?: Strikes.pending(this)
        deadline = savedInstanceState?.getLong("deadline") ?: (SystemClock.elapsedRealtime() + 60_000)
        Strikes.showing = handlingStrike
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        setContentView(content)
        inset(content, dp(12))
        val verse = TextView(this).apply {
            RaqibUi.text(this, 23f, true); setText(R.string.verse); textAlignment = View.TEXT_ALIGNMENT_CENTER; gravity = Gravity.CENTER; setPadding(0, dp(8), 0, dp(8))
        }
        content.addView(verse)
        if (handlingStrike && !runCatching { Owner(this).canUseLockTask() }.getOrDefault(false)) {
            content.addView(TextView(this).apply { setText(R.string.kiosk_owner_required); gravity = Gravity.CENTER })
        }
        fallback = TextView(this).apply {
            setText(R.string.video_fallback); textSize = 17f; gravity = Gravity.CENTER; visibility = View.GONE
        }
        content.addView(fallback)
        display = VideoView(this).apply { keepScreenOn = true }
        val videoFrame = android.widget.FrameLayout(this)
        videoFrame.addView(display, android.widget.FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        content.addView(videoFrame, LinearLayout.LayoutParams(-1, 0, 1f))
        content.addView(Button(this).apply {
            RaqibUi.action(this, outline = true)
            setText(if (handlingStrike) R.string.emergency_exit else R.string.reminder_end)
            setOnClickListener { leave() }
        })
        val clip = VideoSetting.file(this)
        if (clip == null) useFallback(R.string.video_not_picked) else try {
            if (!handlingStrike) display.setMediaController(MediaController(this))
            display.setOnErrorListener { _, _, _ -> useFallback(R.string.video_play_error); true }
            display.setOnCompletionListener { if (handlingStrike) leave() }
            display.setOnPreparedListener { if (position > 0) display.seekTo(position) }
            display.setVideoPath(clip.absolutePath)
            display.start()
        } catch (_: RuntimeException) { useFallback(R.string.video_play_error) }
        if (handlingStrike) {
            handler.removeCallbacks(release)
            handler.postDelayed(release, (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0))
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || !handlingStrike || done || lockedByUs || SystemClock.elapsedRealtime() >= deadline) return
        if (getSystemService(KeyguardManager::class.java).isKeyguardLocked) return
        if (runCatching { Owner(this).canUseLockTask() }.getOrDefault(false)) {
            lockedByUs = runCatching { startLockTask() }.isSuccess
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("strike", handlingStrike)
        outState.putLong("deadline", deadline)
        super.onSaveInstanceState(outState)
    }

    override fun onPause() {
        if (!failed) { position = display.currentPosition; display.pause() }
        super.onPause()
    }
    override fun onResume() { super.onResume(); if (!failed) display.start() }

    private fun useFallback(reason: Int) {
        failed = true
        fallback.setText(reason)
        fallback.visibility = View.VISIBLE
        display.visibility = View.INVISIBLE
        if (handlingStrike) {
            deadline = minOf(deadline, SystemClock.elapsedRealtime() + 10_000)
            handler.removeCallbacks(release)
            handler.postDelayed(release, (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0))
        }
    }

    private fun unlock() {
        if (lockedByUs) runCatching { stopLockTask() }
        lockedByUs = false
    }

    private fun leave() {
        if (done) return
        done = true
        if (handlingStrike) Strikes.clear(this)
        unlock()
        finish()
    }

    @Deprecated("Handles legacy back dispatch for the opt-out activity.")
    override fun onBackPressed() { if (!lockedByUs) leave() }
    override fun onDestroy() {
        handler.removeCallbacks(release)
        display.stopPlayback()
        unlock()
        Strikes.showing = false
        super.onDestroy()
    }
}
