package org.alraqib

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.view.WindowInsets

internal fun Activity.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
internal fun Activity.inset(content: View, base: Int = 0) {
    content.setOnApplyWindowInsetsListener { v, insets ->
        val area = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        v.setPadding(area.left + base, area.top + base, area.right + base, area.bottom + base)
        insets
    }
    content.requestApplyInsets()
}

@Suppress("DEPRECATION")
class MainActivity : Activity() {
    companion object { private var splashShown = false }
    private val uiTick = Handler(Looper.getMainLooper())
    private lateinit var owner: Owner
    private lateinit var status: TextView
    private lateinit var diagnostics: TextView
    private lateinit var protectionTitle: TextView
    private lateinit var currentListStatus: TextView
    private lateinit var currentRecentList: TextView
    private var activeTab = 0
    private lateinit var start: Button
    private lateinit var metrics: List<TextView>
    private lateinit var progressCells: List<View>
    private lateinit var setupPanel: LinearLayout
    private lateinit var setupLink: Button
    private lateinit var setupAdminStatus: TextView
    private lateinit var setupAccessStatus: TextView
    private lateinit var setupClipStatus: TextView
    private lateinit var setupReadiness: TextView
    private lateinit var setupAdmin: Button
    private lateinit var setupAccess: Button
    private lateinit var setupClip: Button
    private lateinit var setupText: Button
    private var setupExpanded = false
    private fun setupChoices() = getSharedPreferences("setup_choices", MODE_PRIVATE)
    private fun useTextOnly() {
        if (VideoSetting.copying) return
        VideoSetting.clear(applicationContext)
        setupChoices().edit().putBoolean("text_only", true).apply()
        setupExpanded = false
        showStatus()
    }
    private lateinit var extraStatus: TextView
    private lateinit var extraButton: Button
    private lateinit var adminStatus: TextView
    private lateinit var adminButton: Button
    private lateinit var seedStatus: TextView
    private lateinit var videoStatus: TextView
    private lateinit var pickClip: Button
    private lateinit var clearClip: Button
    private lateinit var keywordToggle: Button
    @Volatile private var seedFailed = false
    private lateinit var probe: Button
    private lateinit var stop: Button
    private lateinit var protect: Button
    private lateinit var reminder: Button
    private lateinit var notifications: Button
    private lateinit var tamper: Button
    private lateinit var resolver: Button

    private val refresh = object : Runnable {
        override fun run() { showStatus(); uiTick.postDelayed(this, 1_000) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        owner = Owner(this)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(content); layoutDirection = View.LAYOUT_DIRECTION_RTL }
        activeTab = savedInstanceState?.getInt("tab") ?: 0
        val frame = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(RaqibUi.navy)
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        setContentView(frame)
        inset(frame, dp(16))
        scroll.setBackgroundColor(RaqibUi.navy)
        var group = content
        val statusTab = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val listTab = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(statusTab)
        content.addView(listTab)
        fun text(res: Int, size: Float, strong: Boolean = false): TextView = TextView(this).apply {
            RaqibUi.text(this, size, strong, if (size < 16f) RaqibUi.muted else RaqibUi.ink)
            this.text = RaqibUi.rtl(getString(res)); setPadding(0, dp(3), 0, dp(7)); group.addView(this)
        }
        fun button(res: Int, primary: Boolean = false, outline: Boolean = false, action: () -> Unit): Button = Button(this).apply {
            RaqibUi.action(this, primary, outline)
            this.text = RaqibUi.rtl(getString(res))
            setOnClickListener { runCatching(action).onFailure { message(R.string.error) } }
            group.addView(this, LinearLayout.LayoutParams(if (group.orientation == LinearLayout.HORIZONTAL) 0 else -1, -2,
                if (group.orientation == LinearLayout.HORIZONTAL) 1f else 0f).apply { bottomMargin = dp(6); marginStart = dp(3); marginEnd = dp(3) })
        }
        fun row(parent: LinearLayout): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            parent.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
        text(R.string.app_name, 30f, true)
        group = RaqibUi.section(statusTab, RaqibUi.hero)
        text(R.string.design_filter_label, 13f, true)
        protectionTitle = text(R.string.design_filter_off, 18f, true).apply {
            layoutParams = LinearLayout.LayoutParams(dp(104), dp(104)).apply { gravity = android.view.Gravity.CENTER_HORIZONTAL; bottomMargin = dp(8) }
            gravity = android.view.Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER; setPadding(dp(8), 0, dp(8), 0)
        }
        text(R.string.vpn_limited, 14f)
        val hero = group
        group = row(hero)
        probe = button(R.string.probe_button, primary = true) { DnsDiagnostics.probe(); showStatus() }
        start = button(R.string.vpn_start, primary = true, action = ::requestVpn)
        stop = button(R.string.vpn_stop, action = ::stopVpn)
        group = RaqibUi.section(statusTab)
        text(R.string.design_dns_title, 19f, true)
        val counterBox = row(group)
        val labels = listOf(R.string.metric_dns, R.string.metric_blocked, R.string.metric_replies, R.string.metric_failures)
        metrics = labels.mapIndexed { i, res ->
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = android.view.Gravity.TOP
                background = RaqibUi.shape(this@MainActivity, RaqibUi.tile, 12)
                setPadding(dp(2), dp(6), dp(2), dp(6))
                counterBox.addView(this, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(2); marginEnd = dp(2) })
            }
            val value = TextView(this).apply {
                RaqibUi.text(this, 21f, true, if (i == 1) RaqibUi.accent else RaqibUi.ink)
                textDirection = View.TEXT_DIRECTION_LTR; textAlignment = View.TEXT_ALIGNMENT_CENTER; fontFeatureSettings = "tnum"; text = "0"; tile.addView(this)
            }
            tile.addView(TextView(this).apply {
                RaqibUi.text(this, 11f, color = RaqibUi.muted); textAlignment = View.TEXT_ALIGNMENT_CENTER
                minLines = 2; text = RaqibUi.rtl(getString(res))
            })
            value
        }
        diagnostics = text(R.string.probe_idle, 13f)
        group = RaqibUi.section(statusTab)
        text(R.string.design_list, 19f, true)
        currentListStatus = text(R.string.seed_loading, 19f, true)
        currentRecentList = text(R.string.extra_idle, 14f)
        button(R.string.add_domain, outline = true) { editDomain(true) }
        group = RaqibUi.section(statusTab)
        text(R.string.setup_heading, 19f, true)
        setupReadiness = text(R.string.setup_incomplete, 14f)
        button(R.string.guide_open, outline = true, action = ::openGuide)
        setupLink = button(R.string.setup_open, outline = true) { setupExpanded = !setupExpanded; showStatus() }
        setupPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; group.addView(this) }
        group = setupPanel
        text(R.string.setup_intro, 14f)
        val progress = row(group)
        progressCells = (1..3).map {
            View(this).apply { progress.addView(this, LinearLayout.LayoutParams(0, dp(4), 1f).apply {
                marginStart = dp(3); marginEnd = dp(3); bottomMargin = dp(10)
            }) }
        }
        group = RaqibUi.section(setupPanel, RaqibUi.tile)
        setupAdminStatus = text(R.string.setup_admin, 17f, true)
        setupAdmin = button(R.string.admin_on, action = ::askAdmin)
        group = RaqibUi.section(setupPanel, RaqibUi.tile)
        setupAccessStatus = text(R.string.setup_access, 17f, true)
        setupAccess = button(R.string.access_settings, primary = true, action = ::openAccessibilitySettings)
        text(R.string.setup_access_path, 14f)
        group = RaqibUi.section(setupPanel, RaqibUi.tile)
        setupClipStatus = text(R.string.setup_clip, 17f, true)
        setupClip = button(R.string.pick_video) { pick("video/*", 3) }
        setupText = button(R.string.setup_text, outline = true, action = ::useTextOnly)
        group = setupPanel
        button(R.string.guide_open, outline = true, action = ::openGuide)
        group = RaqibUi.section(statusTab)
        text(R.string.design_controls, 19f, true)
        text(R.string.doh_warning, 14f).setTextColor(RaqibUi.alert)
        status = text(R.string.app_name, 14f)
        adminStatus = text(R.string.admin_optional, 14f)
        adminButton = button(R.string.admin_on, action = ::askAdmin)
        protect = button(R.string.managed_on, action = ::toggleManagement)
        tamper = button(R.string.tamper_on, action = ::toggleTamper)
        resolver = button(R.string.resolver_public, action = ::toggleResolver)
        button(R.string.access_settings, action = ::openAccessibilitySettings)
        button(R.string.app_settings) { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
        notifications = button(R.string.notifications) { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 4) }
        group = RaqibUi.section(listTab)
        text(R.string.design_list, 25f, true)
        seedStatus = text(R.string.seed_loading, 19f, true)
        extraStatus = text(R.string.extra_idle, 14f)
        extraButton = button(R.string.extra_fetch, primary = true, action = ::askDownload)
        group = RaqibUi.section(listTab)
        text(R.string.design_controls, 19f, true)
        button(R.string.add_domain) { editDomain(true) }
        button(R.string.remove_domain) { editDomain(false) }
        keywordToggle = button(R.string.keywords_off) { Hosts.setKeywords(this, !Hosts.keywordsEnabled); showStatus() }
        button(R.string.import_hosts) { pick("*/*", 2) }
        button(R.string.remove_hosts) { replaceHosts(null) }
        group = RaqibUi.section(statusTab)
        text(R.string.design_reminder_title, 19f, true)
        text(R.string.verse, 21f)
        videoStatus = text(R.string.video_not_picked, 14f)
        pickClip = button(R.string.pick_video) { pick("video/*", 3) }
        clearClip = button(R.string.clear_video) { VideoSetting.clear(applicationContext); showStatus() }
        button(R.string.trigger_settings, action = ::selectTrigger)
        reminder = button(R.string.preview, primary = true) { startActivity(Intent(this, ReminderActivity::class.java)) }
        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = RaqibUi.shape(this@MainActivity, RaqibUi.card, 20, RaqibUi.edge)
            setPadding(dp(4), dp(4), dp(4), dp(4)); frame.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
        val labelsAndIcons = listOf(R.string.design_tab_status to R.drawable.nav_shield,
            R.string.design_tab_list to R.drawable.nav_list, R.string.design_tab_guide to R.drawable.nav_menu_book)
        val tabButtons = labelsAndIcons.map { (label, icon) -> Button(this).apply {
            setText(label); compoundDrawablePadding = dp(4); setCompoundDrawablesRelativeWithIntrinsicBounds(0, icon, 0, 0)
            tabs.addView(this, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4); marginEnd = dp(4) })
        } }
        fun showTab(choice: Int) {
            activeTab = choice
            statusTab.visibility = if (choice == 0) View.VISIBLE else View.GONE
            listTab.visibility = if (choice == 1) View.VISIBLE else View.GONE
            tabButtons.forEachIndexed { i, tab ->
                tab.isSelected = choice == i
                RaqibUi.action(tab, outline = choice == i)
            }
            scroll.scrollTo(0, 0)
        }
        tabButtons.forEachIndexed { i, tab -> tab.setOnClickListener { if (i == 2) openGuide() else showTab(i) } }
        showTab(activeTab.coerceIn(0, 1))
        if (savedInstanceState == null && !splashShown) {
            splashShown = true
            val verseSplash = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = android.view.Gravity.CENTER
                setBackgroundColor(RaqibUi.navy); setPadding(dp(24), dp(24), dp(24), dp(24))
                addView(TextView(this@MainActivity).apply {
                    RaqibUi.text(this, 26f, true); textAlignment = View.TEXT_ALIGNMENT_CENTER; setText(R.string.verse)
                }, LinearLayout.LayoutParams(-1, -2))
            }
            val surface = android.widget.FrameLayout(this).apply { setBackgroundColor(RaqibUi.navy) }
            setContentView(surface)
            surface.addView(frame, android.widget.FrameLayout.LayoutParams(-1, -1))
            // Inset the reattached frame once, below the platform's icon-only splash.
            inset(frame, dp(16))
            surface.addView(verseSplash, android.widget.FrameLayout.LayoutParams(-1, -1))
            surface.postDelayed({ surface.removeView(verseSplash) }, 750L)
        }
        Thread({ seedFailed = runCatching { Hosts.init(applicationContext) }.isFailure }, "guardian-seed").start()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("tab", activeTab)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() { super.onResume(); uiTick.post(refresh) }
    override fun onPause() { uiTick.removeCallbacks(refresh); super.onPause() }

    private fun showStatus() {
        val enabled = accessibilityEnabled(this)
        fun indicator(on: Boolean) = getString(if (on) R.string.on else R.string.off)
        val managed = runCatching { owner.managed }.getOrDefault(false)
        status.text = RaqibUi.rtl(getString(R.string.status, indicator(GuardianVpn.running), indicator(enabled),
            indicator(owner.isOwner), indicator(managed), Strikes.count(this), Strikes.threshold(this)))
        val count = Hosts.count
        seedStatus.text = RaqibUi.rtl(when {
            count != null -> getString(R.string.seed_ready, count)
            seedFailed -> getString(R.string.seed_failed)
            else -> getString(R.string.seed_loading)
        })
        currentListStatus.text = seedStatus.text
        videoStatus.setText(when {
            VideoSetting.copying -> R.string.video_copying
            VideoSetting.status != 0 -> VideoSetting.status
            VideoSetting.file(this) != null -> R.string.video_ok
            else -> R.string.video_not_picked
        })
        pickClip.isEnabled = !VideoSetting.copying
        clearClip.isEnabled = !VideoSetting.copying && VideoSetting.file(this) != null
        keywordToggle.setText(if (Hosts.keywordsEnabled) R.string.keywords_off else R.string.keywords_on)
        val localeDate = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
        val downloaded = Hosts.downloadInfo
        val date = downloaded?.let { localeDate.format(java.util.Date(it.epochSeconds.toLong() * 1000L)) }
        val previous = if (downloaded != null) getString(R.string.extra_ready, downloaded.count, date) else getString(R.string.extra_idle)
        val downloadedText = when {
            ExtraListDownload.busy -> if (ExtraListDownload.progress in 1..98)
                getString(R.string.extra_progress, ExtraListDownload.progress) else getString(R.string.extra_receiving)
            ExtraListDownload.failed -> getString(R.string.extra_failed) + "\n" + previous
            else -> previous
        }
        extraStatus.text = RaqibUi.rtl(downloadedText)
        currentRecentList.text = extraStatus.text
        extraButton.isEnabled = !ExtraListDownload.busy
        val admin = getSystemService(DevicePolicyManager::class.java)
        val active = admin.isAdminActive(ComponentName(this, AdminReceiver::class.java))
        adminButton.isEnabled = !active
        val accessBound = enabled && ObserverService.isConnected()
        val clipReady = VideoSetting.file(this) != null
        val textChosen = setupChoices().getBoolean("text_only", false)
        val requiredReady = active && accessBound
        val reminderReady = (clipReady || textChosen) && !VideoSetting.copying
        val showSetup = !accessBound || !reminderReady || setupExpanded
        setupPanel.visibility = if (showSetup) View.VISIBLE else View.GONE
        setupLink.visibility = if (accessBound && reminderReady) View.VISIBLE else View.GONE
        setupLink.setText(if (setupExpanded) R.string.setup_close else R.string.setup_open)
        setupReadiness.setText(when {
            !requiredReady -> R.string.setup_incomplete
            !GuardianVpn.running -> R.string.setup_vpn_off
            else -> R.string.setup_ready
        })
        fun tick(done: Boolean) = if (done) "✓" else "○"
        setupAdminStatus.text = getString(R.string.setup_step_status, tick(active), getString(R.string.setup_admin))
        setupAccessStatus.text = getString(R.string.setup_step_status, tick(accessBound), getString(R.string.setup_access))
        setupClipStatus.text = getString(R.string.setup_step_status, tick(reminderReady),
            getString(when {
                VideoSetting.copying -> R.string.video_copying
                VideoSetting.status == R.string.video_copy_failed -> R.string.video_copy_failed
                clipReady -> R.string.setup_clip_ready
                textChosen -> R.string.setup_text_ready
                else -> R.string.setup_clip
            }))
        setupAdminStatus.setTextColor(if (active) RaqibUi.accent else RaqibUi.alert)
        setupAccessStatus.setTextColor(if (accessBound) RaqibUi.accent else RaqibUi.alert)
        setupClipStatus.setTextColor(if (reminderReady) RaqibUi.accent else RaqibUi.alert)
        setupAdmin.isEnabled = !active
        setupAccess.isEnabled = !accessBound
        setupClip.isEnabled = !VideoSetting.copying
        setupText.isEnabled = !VideoSetting.copying
        listOf(active, accessBound, reminderReady).forEachIndexed { i, done ->
            progressCells[i].background = RaqibUi.shape(this, if (done) RaqibUi.accent else RaqibUi.alert, 6)
        }
        val events = adminLog(this)
        val last = events.getLong("last", 0L)
        val stamp = if (last > 0L) localeDate.format(java.util.Date(last)) else getString(R.string.no_event)
        adminStatus.text = RaqibUi.rtl(getString(R.string.admin_status, indicator(active), events.getInt("requests", 0), stamp))
        val d = DnsDiagnostics
        val test = if (d.probeInProgress) R.string.probe_running else d.result.takeUnless { it == 0 } ?: R.string.probe_idle
        listOf(d.accepted, d.filtered, d.forwarded, d.failed).forEachIndexed { i, metric ->
            metrics[i].text = java.text.NumberFormat.getIntegerInstance().format(metric.get())
        }
        diagnostics.text = RaqibUi.rtl(getString(R.string.design_dns_details, d.packets.get(), Strikes.count(this),
            Strikes.threshold(this), getString(test)))
        val vpn = GuardianVpn.running
        val (word, ring) = when {
            !vpn -> R.string.design_filter_off to RaqibUi.alert
            !requiredReady -> R.string.design_filter_partial to RaqibUi.alert
            else -> R.string.design_filter_on to RaqibUi.accent
        }
        protectionTitle.setText(word)
        protectionTitle.setTextColor(RaqibUi.ink)
        protectionTitle.background = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.OVAL
            setColor(RaqibUi.navy); setStroke(dp(4), ring)
        }
        probe.visibility = if (vpn) View.VISIBLE else View.GONE
        start.visibility = if (vpn) View.GONE else View.VISIBLE
        stop.visibility = if (vpn) View.VISIBLE else View.GONE
        probe.isEnabled = vpn && !d.probeInProgress
        stop.isEnabled = !managed
        tamper.isEnabled = managed
        tamper.setText(if (Tamper.armed(this)) R.string.tamper_off else R.string.tamper_on)
        resolver.setText(if (ResolverSetting.enabled(this)) R.string.resolver_network else R.string.resolver_public)
        protect.isEnabled = owner.isOwner
        protect.setText(if (managed) R.string.managed_off else R.string.managed_on)
        val canNotify = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        notifications.visibility = if (canNotify) View.GONE else View.VISIBLE
        reminder.setText(if (Strikes.pending(this)) R.string.strike_three else R.string.preview)
    }

    private fun openGuide() { startActivity(Intent(this, GuideActivity::class.java)) }

    private fun askAdmin() {
        startActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
            .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, ComponentName(this, AdminReceiver::class.java))
            .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, getString(R.string.admin_optional)))
    }

    private fun askDownload() {
        AlertDialog.Builder(this).setMessage(R.string.extra_confirm).setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.extra_fetch) { _, _ -> ExtraListDownload.start(applicationContext); showStatus() }.show()
    }

    private fun selectTrigger() {
        val items = arrayOf(getString(R.string.trigger_1), getString(R.string.trigger_2), getString(R.string.trigger_3))
        AlertDialog.Builder(this).setTitle(R.string.trigger_settings)
            .setSingleChoiceItems(items, Strikes.threshold(this) - 1) { dialog, which ->
                Strikes.setThreshold(this, which + 1)
                dialog.dismiss()
                showStatus()
            }.setNegativeButton(R.string.cancel, null).show()
    }

    private fun toggleManagement() {
        if (owner.managed) { owner.disable(); showStatus(); return }
        AlertDialog.Builder(this).setMessage(R.string.manage_confirm).setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.enable) { _, _ ->
                runCatching { owner.enable() }.onFailure { message(R.string.error) }
                showStatus()
            }.show()
    }

    private fun toggleTamper() {
        if (!owner.managed) return
        if (Tamper.armed(this)) { Tamper.setArmed(this, false); showStatus(); return }
        AlertDialog.Builder(this).setMessage(R.string.tamper_confirm).setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.enable) { _, _ -> Tamper.setArmed(this, true); showStatus() }.show()
    }

    private fun toggleResolver() {
        if (ResolverSetting.enabled(this)) { ResolverSetting.set(this, false); showStatus(); return }
        AlertDialog.Builder(this).setMessage(R.string.resolver_confirm).setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.enable) { _, _ -> ResolverSetting.set(this, true); showStatus() }.show()
    }

    private fun openAccessibilitySettings() {
        val component = ComponentName(this, ObserverService::class.java).flattenToString()
        // AOSP Settings handles this action, but it is not public SDK or guaranteed on OEM builds.
        val general = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        val settingsPackage = general.resolveActivity(packageManager)?.packageName
        if (settingsPackage != null) {
            try {
                startActivity(Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
                    .setPackage(settingsPackage)
                    .putExtra(Intent.EXTRA_COMPONENT_NAME, component))
                return
            } catch (_: ActivityNotFoundException) {
                // Fall back to the public settings screen.
            } catch (_: SecurityException) {
                // This OEM may restrict launching the details screen from third-party apps.
            }
        }
        startActivity(general)
    }

    private fun stopVpn() { stopService(Intent(this, GuardianVpn::class.java)) }

    private fun requestVpn() {
        val consent = VpnService.prepare(this)
        if (consent == null) runVpn() else startActivityForResult(consent, 1)
    }
    private fun runVpn() { startForegroundService(Intent(this, GuardianVpn::class.java)) }
    private fun pick(mime: String, request: Int) {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), request)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            1 -> runCatching { runVpn() }.onFailure { message(R.string.error) }
            2 -> data?.data?.let(::replaceHosts)
            3 -> data?.data?.let { uri ->
                if (VideoSetting.copying) return
                val granted = (data.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0 && runCatching {
                    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }.isSuccess
                VideoSetting.copying = true
                val app = applicationContext
                Thread({
                    try {
                        VideoSetting.status = if (runCatching { VideoSetting.copy(app, uri, granted) }.isSuccess)
                            R.string.video_ok else R.string.video_copy_failed
                    } finally { VideoSetting.copying = false }
                }, "guardian-video-copy").start()
                showStatus()
            }
        }
    }

    private fun editDomain(add: Boolean) {
        val input = EditText(this).apply {
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            hint = "example.org"
            textDirection = View.TEXT_DIRECTION_LTR
        }
        AlertDialog.Builder(this).setTitle(if (add) R.string.add_domain else R.string.remove_domain)
            .setMessage(R.string.domain_help).setView(input).setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save_domain) { _, _ ->
                val host = domain(input.text.toString().trim())
                if (host == null) { message(R.string.domain_invalid); return@setPositiveButton }
                Thread({
                    val ok = runCatching { Hosts.changePersonal(applicationContext, host, add) }.isSuccess
                    runOnUiThread { message(if (!ok) R.string.error else if (add) R.string.domain_added else R.string.domain_removed) }
                }, "guardian-personal-domain").start()
            }.show()
    }

    private fun replaceHosts(uri: Uri?) {
        Thread({
            val result = runCatching {
                val input = if (uri != null) requireNotNull(contentResolver.openInputStream(uri)) else null
                Hosts.replace(applicationContext, input)
            }
            runOnUiThread {
                val info = result.fold(
                    { if (uri == null) getString(R.string.removed) else getString(R.string.source_ok, it) },
                    { getString(R.string.source_error) }
                )
                Toast.makeText(applicationContext, info, Toast.LENGTH_LONG).show()
            }
        }, "import-hosts").start()
    }
    private fun message(res: Int) = Toast.makeText(this, res, Toast.LENGTH_SHORT).show()
}
