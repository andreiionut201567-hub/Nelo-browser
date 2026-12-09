package com.nelo.browser

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.app.AppCompatActivity
import androidx.core.os.LocaleListCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider

class SettingsActivity : AppCompatActivity() {

    enum class Page(val title: Int, val sub: Int, val mascot: Mascot) {
        GENERAL(R.string.set_general, R.string.set_general_sub, Mascot.SETTINGS),
        LAYOUT(R.string.set_layout, R.string.set_layout_sub, Mascot.POSITION),
        FONTS(R.string.set_fonts, R.string.set_fonts_sub, Mascot.FONT),
        SEARCH(R.string.set_search, R.string.set_search_sub, Mascot.SEARCH),
        LANGUAGE(R.string.set_language, R.string.set_language_sub, Mascot.LANGUAGE),
        SECURITY(R.string.set_security, R.string.set_security_sub, Mascot.SECURITY),
        PROTECTION(R.string.set_protection, R.string.set_protection_sub, Mascot.MALWARE),
        ADBLOCK(R.string.set_adblock, R.string.set_adblock_sub, Mascot.ADBLOCK),
        KID(R.string.set_kid, R.string.set_kid_sub, Mascot.KID),
        PRIVACY(R.string.set_privacy, R.string.set_privacy_sub, Mascot.INCOGNITO),
        LOCK(R.string.set_lock, R.string.set_lock_sub, Mascot.LOCK),
        DOWNLOADS(R.string.set_downloads, R.string.set_downloads_sub, Mascot.DOWNLOAD),
        TABS(R.string.set_tabs, R.string.set_tabs_sub, Mascot.GROUPS)
    }

    companion object {
        fun launch(c: Context, p: Page? = null) {
            val i = Intent(c, SettingsActivity::class.java)
            if (p != null) i.putExtra("page", p.name)
            c.startActivity(i)
        }
    }

    private lateinit var prefs: Prefs
    private lateinit var content: LinearLayout
    private lateinit var hero: MascotView
    private var page: Page? = null

    private val exportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            try {
                contentResolver.openOutputStream(uri)?.use { it.write(Backup.export(prefs).toByteArray()) }
                toast(R.string.export_done)
            } catch (e: Exception) {
                toast(R.string.io_failed)
            }
        }
    }

    private val importLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val text = contentResolver.openInputStream(uri)?.use { String(it.readBytes(), Charsets.UTF_8) } ?: ""
                if (Backup.import(prefs, text)) {
                    toast(R.string.import_done)
                    prefs.applyTheme()
                    render()
                } else {
                    toast(R.string.import_bad)
                }
            } catch (e: Exception) {
                toast(R.string.io_failed)
            }
        }
    }

    private val bookmarksLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val text = contentResolver.openInputStream(uri)?.use { String(it.readBytes(), Charsets.UTF_8) } ?: ""
                val n = Bookmarks.importHtml(prefs, text)
                Toast.makeText(this, getString(R.string.import_bm_done, n), Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                toast(R.string.io_failed)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_page)
        prefs = Prefs(this)
        page = intent.getStringExtra("page")?.let { runCatching { Page.valueOf(it) }.getOrNull() }
        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<TextView>(R.id.pageTitle).setText(page?.title ?: R.string.menu_settings)

        val body = findViewById<LinearLayout>(R.id.pageBody)
        hero = MascotView(this).apply { tileRadius = Ui.dp(this@SettingsActivity, 32).toFloat() }
        body.addView(hero, LinearLayout.LayoutParams(Ui.dp(this, 200), Ui.dp(this, 200)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = Ui.dp(this@SettingsActivity, 16)
        })
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(content)

        // În modul copil, setările se deschid doar după amprentă / parola dispozitivului.
        if (prefs.kid && Auth.available(this)) {
            body.visibility = View.INVISIBLE
            Auth.prompt(this, getString(R.string.unlock_title),
                onOk = { body.visibility = View.VISIBLE; render() },
                onFail = { finish() })
        } else {
            render()
        }
    }

    override fun onResume() {
        super.onResume()
        hero.replay(page?.mascot ?: Mascot.SETTINGS)
    }

    override fun onPause() {
        hero.stop()
        super.onPause()
    }

    // ------------------------------------------------------------------ helpers

    private fun render() {
        content.removeAllViews()
        when (page) {
            null -> pageList()
            Page.GENERAL -> general()
            Page.LAYOUT -> layoutPage()
            Page.FONTS -> fonts()
            Page.SEARCH -> search()
            Page.LANGUAGE -> language()
            Page.SECURITY -> security()
            Page.PROTECTION -> protection()
            Page.ADBLOCK -> adblock()
            Page.KID -> kid()
            Page.PRIVACY -> privacy()
            Page.LOCK -> lock()
            Page.DOWNLOADS -> downloads()
            Page.TABS -> tabsPage()
        }
        Fonts.apply(content, prefs.uiFont)
    }

    private fun add(v: View) = content.addView(v)
    private fun section(t: Int) = add(Ui.section(this, getString(t)))
    private fun note(t: Int) = add(Ui.note(this, getString(t)))
    private fun toast(t: Int) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    private fun switchRow(title: Int, sub: Int?, checked: Boolean, onChange: (Boolean) -> Unit) {
        val sw = MaterialSwitch(this).apply { isChecked = checked; isClickable = false; isFocusable = false }
        add(Ui.row(this, getString(title), sub?.let { getString(it) }, sw) {
            val v = !sw.isChecked
            sw.isChecked = v
            onChange(v)
        })
    }

    private fun choiceRow(title: CharSequence, sub: CharSequence?, selected: Boolean, onClick: () -> Unit) {
        val mark = if (selected) Ui.icon(this, R.drawable.ic_check) else View(this).apply {
            layoutParams = LinearLayout.LayoutParams(Ui.dp(this@SettingsActivity, 24), Ui.dp(this@SettingsActivity, 24))
        }
        add(Ui.row(this, title, sub, mark, onClick))
    }

    private fun valueRow(title: Int, value: String, onClick: () -> Unit) {
        add(Ui.row(this, getString(title), null, Ui.label(this, value, getColor(R.color.blue)), onClick))
    }

    private fun actionRow(title: Int, sub: Int?, onClick: () -> Unit) {
        add(Ui.row(this, getString(title), sub?.let { getString(it) }, Ui.icon(this, R.drawable.ic_chevron), onClick))
    }

    private fun listDialog(title: Int, items: List<String>, checked: Int, onPick: (Int) -> Unit) {
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setSingleChoiceItems(items.toTypedArray(), checked) { d, i -> d.dismiss(); onPick(i) }
            .show()
    }

    private fun slider(title: Int, min: Int, max: Int, step: Int, value: Int, onChange: (Int) -> Unit) {
        val valueText = Ui.label(this, "$value%", getColor(R.color.blue))
        val s = Slider(this).apply {
            valueFrom = min.toFloat()
            valueTo = max.toFloat()
            stepSize = step.toFloat()
            this.value = value.toFloat()
        }
        s.addOnChangeListener { _, v, _ ->
            valueText.text = "${v.toInt()}%"
            onChange(v.toInt())
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(this@SettingsActivity).apply {
                text = getString(title)
                setTextColor(getColor(R.color.ink))
                textSize = 16f
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(valueText)
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_pill)
            setPadding(Ui.dp(context, 18), Ui.dp(context, 14), Ui.dp(context, 18), Ui.dp(context, 6))
            addView(head)
            addView(s)
        }
        add(card)
        (card.layoutParams as? LinearLayout.LayoutParams)?.bottomMargin = Ui.dp(this, 8)
    }

    private fun open(p: Page) = launch(this, p)

    // ------------------------------------------------------------------ pages

    private fun pageList() {
        for (p in Page.values()) {
            add(Ui.row(this, getString(p.title), getString(p.sub), Ui.icon(this, R.drawable.ic_chevron)) { open(p) })
        }
        section(R.string.sec_info)
        add(Ui.row(this, getString(R.string.menu_about), null, Ui.icon(this, R.drawable.ic_chevron)) {
            startActivity(Intent(this, AboutActivity::class.java))
        })
        add(Ui.row(this, getString(R.string.menu_policy), null, Ui.icon(this, R.drawable.ic_chevron)) {
            startActivity(Intent(this, PolicyActivity::class.java))
        })
    }

    private fun general() {
        section(R.string.sec_mascot)
        val vals = listOf(15, 25, 60, 0)
        val names = listOf("15 s", "25 s", "60 s", getString(R.string.never))
        val idx = vals.indexOf(prefs.idleSec).let { if (it < 0) 1 else it }
        valueRow(R.string.idle_delay, names[idx]) {
            listDialog(R.string.idle_delay, names, idx) { i -> prefs.idleSec = vals[i]; render() }
        }
        section(R.string.sec_appearance)
        val themeNames = listOf(getString(R.string.theme_system), getString(R.string.theme_light), getString(R.string.theme_dark))
        valueRow(R.string.theme_title, themeNames[prefs.theme.coerceIn(0, 2)]) {
            listDialog(R.string.theme_title, themeNames, prefs.theme.coerceIn(0, 2)) { i ->
                prefs.theme = i
                prefs.applyTheme()
                render()
            }
        }
        section(R.string.sec_speed)
        switchRow(R.string.menu_turbo, R.string.menu_turbo_sub, prefs.turbo) { prefs.turbo = it }
        section(R.string.sec_start)
        switchRow(R.string.w_bookmarks_set, null, prefs.wBookmarks) { prefs.wBookmarks = it }
        switchRow(R.string.w_privacy_set, null, prefs.wPrivacy) { prefs.wPrivacy = it }
        switchRow(R.string.w_downloads_set, null, prefs.wDownloads) { prefs.wDownloads = it }
        switchRow(R.string.tracker_toast, R.string.tracker_toast_sub, prefs.trackerToast) { prefs.trackerToast = it }
        section(R.string.sec_backup)
        actionRow(R.string.export_title, R.string.export_sub) { exportLauncher.launch("nelo-backup.json") }
        actionRow(R.string.import_title, R.string.import_sub) {
            importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
        }
        actionRow(R.string.import_bm_title, R.string.import_bm_sub) {
            bookmarksLauncher.launch(arrayOf("text/html", "text/plain", "application/octet-stream"))
        }
        note(R.string.import_note)
        section(R.string.sec_reset)
        actionRow(R.string.reset_all, R.string.reset_all_sub) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.reset_all)
                .setMessage(R.string.reset_confirm)
                .setPositiveButton(R.string.reset_yes) { _, _ -> prefs.resetAll(); render() }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun layoutPage() {
        section(R.string.bar_position)
        choiceRow(getString(R.string.bar_top), getString(R.string.bar_top_sub), !prefs.barBottom) { prefs.barBottom = false; render() }
        choiceRow(getString(R.string.bar_bottom), getString(R.string.bar_bottom_sub), prefs.barBottom) { prefs.barBottom = true; render() }
        section(R.string.sec_colors)
        switchRow(R.string.adaptive, R.string.adaptive_sub, prefs.adaptive) { prefs.adaptive = it }
    }

    private fun fonts() {
        section(R.string.font_ui)
        val keys = Fonts.uiKeys
        val names = listOf(getString(R.string.font_default), "Serif", "Monospace", "Casual", "Condensed")
        val ui = keys.indexOf(prefs.uiFont).coerceAtLeast(0)
        valueRow(R.string.font_ui, names[ui]) {
            listDialog(R.string.font_ui, names, ui) { i ->
                prefs.uiFont = keys[i]
                Fonts.apply(window.decorView, prefs.uiFont)
                render()
            }
        }
        section(R.string.font_web)
        val webKeys = listOf("", "serif", "mono")
        val webNames = listOf(getString(R.string.font_default), "Serif", "Monospace")
        val wi = webKeys.indexOf(prefs.webFont).coerceAtLeast(0)
        valueRow(R.string.font_web, webNames[wi]) {
            listDialog(R.string.font_web, webNames, wi) { i -> prefs.webFont = webKeys[i]; render() }
        }
        slider(R.string.text_size, 70, 200, 5, prefs.textZoom) { prefs.textZoom = it }
        note(R.string.font_note)
    }

    private fun search() {
        section(R.string.search_engine)
        for (e in Engine.values()) {
            choiceRow(e.label, if (e.safe != null) getString(R.string.safe_supported) else null, prefs.engine == e.key) {
                prefs.engine = e.key
                render()
            }
        }
        note(R.string.search_note)
    }

    private fun language() {
        section(R.string.lang_app)
        val tags = listOf("", "en", "ro")
        val names = listOf(getString(R.string.lang_system), "English", "Română")
        val cur = AppCompatDelegate.getApplicationLocales().toLanguageTags()
        val idx = tags.indexOfFirst { it.isNotEmpty() && cur.startsWith(it) }.let { if (it < 0) 0 else it }
        valueRow(R.string.lang_app, names[idx]) {
            listDialog(R.string.lang_app, names, idx) { i ->
                AppCompatDelegate.setApplicationLocales(
                    if (tags[i].isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tags[i])
                )
            }
        }
        section(R.string.lang_translate)
        val tl = prefs.translateLang
        val items = listOf(getString(R.string.lang_auto)) + Langs.list.map { it.second }
        val ti = if (tl.isEmpty()) 0 else (Langs.list.indexOfFirst { it.first == tl } + 1).coerceAtLeast(0)
        valueRow(R.string.lang_translate, items[ti]) {
            listDialog(R.string.lang_translate, items, ti) { i ->
                prefs.translateLang = if (i == 0) "" else Langs.list[i - 1].first
                render()
            }
        }
        note(R.string.translate_note)
    }

    private fun security() {
        section(R.string.sec_level)
        val levels = listOf(
            Triple(1, R.string.level_std, R.string.level_std_sub),
            Triple(2, R.string.level_enh, R.string.level_enh_sub),
            Triple(3, R.string.level_strict, R.string.level_strict_sub),
            Triple(4, R.string.level_max, R.string.level_max_sub)
        )
        for ((l, t, s) in levels) {
            choiceRow(getString(t), getString(s), prefs.level == l) { prefs.applyLevel(l); render() }
        }
        if (prefs.level == 0) note(R.string.level_custom_note)
        section(R.string.sec_advanced)
        switchRow(R.string.https_first, R.string.https_first_sub, prefs.httpsFirst) { prefs.httpsFirst = it; prefs.level = 0; render() }
        switchRow(R.string.https_only, R.string.https_only_sub, prefs.httpsOnly) { prefs.httpsOnly = it; prefs.level = 0; render() }
        switchRow(R.string.block_tp, R.string.block_tp_sub, prefs.blockTpCookies) { prefs.blockTpCookies = it; prefs.level = 0; render() }
        switchRow(R.string.dnt, R.string.dnt_sub, prefs.dnt) { prefs.dnt = it; prefs.level = 0; render() }
        switchRow(R.string.js_on, R.string.js_on_sub, prefs.js) { prefs.js = it; prefs.level = 0; render() }
        switchRow(R.string.clear_exit, R.string.clear_exit_sub, prefs.clearOnExit) { prefs.clearOnExit = it; prefs.level = 0; render() }
    }

    private fun protection() {
        note(R.string.protect_intro)
        section(R.string.sec_warnings)
        switchRow(R.string.risk_warn, R.string.risk_warn_sub, prefs.riskWarn) { prefs.riskWarn = it }
        switchRow(R.string.dl_https_only, R.string.dl_https_only_sub, prefs.dlHttpsOnly) { prefs.dlHttpsOnly = it }
        note(R.string.protect_note)
    }

    private fun adblock() {
        switchRow(R.string.adblock_on, R.string.adblock_on_sub, prefs.adblock) { prefs.adblock = it; prefs.level = 0 }
        add(Ui.note(this, getString(R.string.adblock_count, AdBlock.session.get())))
        note(R.string.adblock_note)
    }

    private fun kid() {
        switchRow(R.string.kid_mode, R.string.kid_mode_sub, prefs.kid) { on ->
            if (on) {
                if (!Auth.available(this)) toast(R.string.kid_need_lock)
                else { prefs.kid = true; prefs.adblock = true }
            } else {
                prefs.kid = false
            }
            render()
        }
        note(R.string.kid_note)
        section(R.string.sec_adult)
        switchRow(R.string.adult_warn, R.string.adult_warn_sub, prefs.adultWarn) { prefs.adultWarn = it }
    }

    private fun privacy() {
        actionRow(R.string.new_incognito, R.string.incognito_sub) {
            startActivity(Intent(this, MainActivity::class.java).putExtra("incognito", true))
            finish()
        }
        section(R.string.sec_data)
        switchRow(R.string.clean_links, R.string.clean_links_sub, prefs.cleanLinks) { prefs.cleanLinks = it }
        switchRow(R.string.clear_exit, R.string.clear_exit_sub, prefs.clearOnExit) { prefs.clearOnExit = it; prefs.level = 0 }
        actionRow(R.string.menu_clear, R.string.clear_now_sub) {
            startActivity(Intent(this, MainActivity::class.java).putExtra("wipe", true))
            finish()
        }
        note(R.string.incognito_note)
    }

    private fun lock() {
        switchRow(R.string.app_lock, R.string.app_lock_sub, prefs.appLock) { on ->
            if (on && !Auth.available(this)) toast(R.string.lock_need_setup) else prefs.appLock = on
            render()
        }
        val vals = listOf(0, 30, 120, 600)
        val names = listOf(getString(R.string.immediately), "30 s", "2 min", "10 min")
        val idx = vals.indexOf(prefs.lockDelay).let { if (it < 0) 1 else it }
        valueRow(R.string.lock_after, names[idx]) {
            listDialog(R.string.lock_after, names, idx) { i -> prefs.lockDelay = vals[i]; render() }
        }
        note(R.string.lock_note)
    }

    private fun downloads() {
        switchRow(R.string.dl_wifi, R.string.dl_wifi_sub, prefs.dlWifiOnly) { prefs.dlWifiOnly = it }
        switchRow(R.string.dl_ask, R.string.dl_ask_sub, prefs.dlAsk) { prefs.dlAsk = it }
        actionRow(R.string.menu_downloads, null) { startActivity(Intent(this, DownloadsActivity::class.java)) }
    }

    private fun tabsPage() {
        switchRow(R.string.restore_tabs, R.string.restore_tabs_sub, prefs.restoreTabs) {
            prefs.restoreTabs = it
            if (!it) prefs.session = ""
        }
        section(R.string.sec_memory)
        switchRow(R.string.hibernate, R.string.hibernate_sub, prefs.hibernate) { prefs.hibernate = it }
        val mv = listOf(5, 10, 30, 60)
        val mn = mv.map { getString(R.string.minutes_fmt, it) }
        val mi = mv.indexOf(prefs.hibernateMin).let { if (it < 0) 1 else it }
        valueRow(R.string.hibernate_after, mn[mi]) {
            listDialog(R.string.hibernate_after, mn, mi) { i -> prefs.hibernateMin = mv[i]; render() }
        }
        note(R.string.groups_note)
    }
}
