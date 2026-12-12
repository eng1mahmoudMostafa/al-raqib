package org.alraqib

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class GuideActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        val scroll = ScrollView(this).apply { addView(body); layoutDirection = View.LAYOUT_DIRECTION_RTL }
        setContentView(scroll)
        inset(scroll, dp(16))
        scroll.setBackgroundColor(RaqibUi.navy)
        fun text(id: Int, size: Float, container: LinearLayout = body, strong: Boolean = false) = TextView(this).apply {
            RaqibUi.text(this, size, strong, if (strong) RaqibUi.ink else RaqibUi.muted)
            text = RaqibUi.rtl(getString(id)); setPadding(0, dp(4), 0, dp(8)); container.addView(this)
        }
        fun section(title: Int, description: Int) {
            val card = RaqibUi.section(body)
            text(title, 19f, card, true)
            text(description, 15f, card)
        }
        text(R.string.guide_open, 27f, strong = true)
        section(R.string.guide_install_title, R.string.guide_install)
        section(R.string.guide_access_title, R.string.guide_access)
        section(R.string.guide_admin_title, R.string.guide_admin)
        section(R.string.guide_dns_title, R.string.guide_dns)
        section(R.string.guide_clip_title, R.string.guide_clip)
        section(R.string.guide_counts_title, R.string.guide_counts)
        section(R.string.guide_limits_title, R.string.guide_limits)
        section(R.string.guide_adb_title, R.string.guide_adb)
        val commands = listOf(
            "adb devices -l", "adb install -t app/build/outputs/apk/debug/app-debug.apk",
            "adb shell dpm set-device-owner org.alraqib/.AdminReceiver", "adb shell dpm list-owners"
        )
        commands.forEach { command(body, it) }
        text(R.string.guide_recovery, 16f)
        listOf("adb shell dpm remove-active-admin org.alraqib/.AdminReceiver",
            "adb shell dpm list-owners", "adb uninstall org.alraqib").forEach { command(body, it) }
    }

    private fun command(body: LinearLayout, value: String) {
        val card = RaqibUi.section(body)
        card.addView(TextView(this).apply {
            text = value; textSize = 15f; typeface = Typeface.MONOSPACE
            textDirection = View.TEXT_DIRECTION_LTR; layoutDirection = View.LAYOUT_DIRECTION_LTR
            setTextColor(RaqibUi.accent); setTextIsSelectable(true); setPadding(dp(8), dp(8), dp(8), dp(8))
            background = RaqibUi.shape(this@GuideActivity, RaqibUi.navy, 12)
        })
        card.addView(Button(this).apply {
            RaqibUi.action(this, outline = true)
            setText(R.string.guide_copy)
            setOnClickListener {
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("ADB", value))
            }
        })
    }
}
