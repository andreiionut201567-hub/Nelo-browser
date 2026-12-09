package com.nelo.browser

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.SafeBrowsingResponse
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doOnTextChanged
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.snackbar.Snackbar
import com.nelo.browser.databinding.ActivityMainBinding
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.URLEncoder
import java.util.Locale

class MainActivity : AppCompatActivity() {

    companion object {
        const val INCOGNITO_PROFILE = "nelo_incognito"
        private const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
        private val RISKY = setOf(
            "apk", "apks", "xapk", "exe", "msi", "bat", "cmd", "scr", "jar", "vbs", "ps1",
            "sh", "dmg", "pkg", "deb", "rpm", "com", "lnk"
        )
        private val GROUP_COLORS = intArrayOf(
            Color.parseColor("#005FFA"), Color.parseColor("#6366F1"), Color.parseColor("#38BDF8"),
            Color.parseColor("#F59E0B"), Color.parseColor("#16A34A"), Color.parseColor("#E11D48")
        )
    }

    private lateinit var b: ActivityMainBinding
    private lateinit var prefs: Prefs
    private lateinit var cm: ConnectivityManager
    private val tabs = mutableListOf<Tab>()
    private val groups = mutableListOf<Group>()
    private var nextGroupId = 1
    private var current: Tab? = null
    private val handler = Handler(Looper.getMainLooper())
    private var sleeping = false
    private var customView: View? = null
    private var customCb: WebChromeClient.CustomViewCallback? = null
    private var fileCb: ValueCallback<Array<Uri>>? = null
    private val confirmedHosts = mutableSetOf<String>()
    private var appLocked = false
    private var prompting = false
    private var stoppedAt = 0L
    private var appliedBottom: Boolean? = null
    private var appliedFont: String? = null
    private var splitPair: Pair<Tab, Tab>? = null
    private var splitPanes: Pair<FrameLayout, FrameLayout>? = null
    private var reactionView: View? = null
    private val hibernateRun = object : Runnable {
        override fun run() {
            hibernateTabs()
            handler.postDelayed(this, 60_000)
        }
    }

    @Volatile private var adblockActive = true
    @Volatile private var allowHosts: Set<String> = emptySet()

    private val picker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        fileCb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))
        fileCb = null
    }

    private val netCb = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            runOnUiThread { current?.let { if (it.offline && it.error != null) retry(it) } }
        }
    }

    private val idleRun = Runnable {
        val t = current
        if (b.homeLayer.visibility == View.VISIBLE && t != null && !t.incognito) {
            sleeping = true
            b.homeMascot.play(Mascot.IDLE)
        }
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        prefs = Prefs(this)
        prefs.applyTheme()
        cm = getSystemService(ConnectivityManager::class.java)
        syncFlags()
        if (savedInstanceState == null && prefs.clearOnExit) wipeData(false)
        dropIncognitoProfile()
        appLocked = prefs.appLock && Auth.available(this)
        setupUi()
        applyLayoutPrefs()
        cm.registerDefaultNetworkCallback(netCb)

        val session = savedInstanceState?.getString("session")
            ?: if (prefs.restoreTabs && !prefs.clearOnExit) prefs.session else null
        restoreSession(session)
        val start = if (savedInstanceState == null) intent?.dataString else null
        if (tabs.isEmpty() || start != null) newTab(start)
        if (savedInstanceState == null && prefs.clearOnExit) tabs.firstOrNull()?.web?.clearCache(true)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goBack()
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        when {
            intent.getBooleanExtra("incognito", false) -> openIncognito()
            intent.getBooleanExtra("wipe", false) -> wipeData(true)
            else -> intent.dataString?.let { newTab(it) }
        }
    }

    override fun onStart() {
        super.onStart()
        val away = SystemClock.elapsedRealtime() - stoppedAt
        if (stoppedAt != 0L && away >= prefs.lockDelay * 1000L) {
            if (prefs.appLock && Auth.available(this)) appLocked = true
            tabs.forEach { it.unlocked = false }
        }
    }

    override fun onResume() {
        super.onResume()
        syncFlags()
        handler.removeCallbacks(hibernateRun)
        handler.postDelayed(hibernateRun, 60_000)
        applyLayoutPrefs()
        applyPrefsToAll()
        if (prefs.kid) tabs.filter { it.incognito }.forEach { closeTab(it) }
        current?.web?.onResume()
        refreshUi()
        if (b.homeLayer.visibility == View.VISIBLE) {
            val t = current
            b.homeMascot.replay(if (t?.incognito == true) Mascot.INCOGNITO else if (sleeping) Mascot.IDLE else Mascot.WELCOME)
            scheduleIdle()
        }
        if (b.offlineLayer.visibility == View.VISIBLE) b.offlineMascot.replay(Mascot.OFFLINE)
        if (b.loadingLayer.visibility == View.VISIBLE) b.loadingMascot.replay(Mascot.SEARCHING)
        if (b.lockLayer.visibility == View.VISIBLE) {
            b.lockMascot.replay(Mascot.LOCK)
            promptUnlock()
        }
    }

    override fun onPause() {
        handler.removeCallbacks(idleRun)
        handler.removeCallbacks(hibernateRun)
        current?.web?.onPause()
        super.onPause()
    }

    override fun onStop() {
        stoppedAt = SystemClock.elapsedRealtime()
        if (prefs.restoreTabs && !prefs.clearOnExit) prefs.session = sessionJson()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("session", sessionJson())
    }

    override fun onDestroy() {
        runCatching { cm.unregisterNetworkCallback(netCb) }
        handler.removeCallbacksAndMessages(null)
        if (isFinishing && prefs.clearOnExit) wipeData(false)
        tabs.forEach { it.web.destroy() }
        if (isFinishing) dropIncognitoProfile()
        super.onDestroy()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.action == MotionEvent.ACTION_DOWN && b.homeLayer.visibility == View.VISIBLE) {
            if (sleeping) {
                sleeping = false
                b.homeMascot.play(Mascot.WELCOME)
            }
            scheduleIdle()
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun scheduleIdle() {
        handler.removeCallbacks(idleRun)
        if (prefs.idleSec > 0) handler.postDelayed(idleRun, prefs.idleSec * 1000L)
    }

    private fun syncFlags() {
        adblockActive = prefs.adblock || prefs.kid
        allowHosts = prefs.allowHosts
    }

    // ---------------------------------------------------------------- UI setup

    private fun setupUi() {
        b.address.setOnEditorActionListener { _, id, e ->
            val enter = e != null && e.keyCode == KeyEvent.KEYCODE_ENTER && e.action == KeyEvent.ACTION_DOWN
            if (id == EditorInfo.IME_ACTION_GO || enter) { submit(); true } else false
        }
        b.address.setOnFocusChangeListener { _, focused ->
            if (focused) b.address.post { b.address.selectAll() }
        }
        b.homeSearch.setOnClickListener { focusAddress() }
        b.swipe.setColorSchemeColors(getColor(R.color.blue))
        b.swipe.setOnChildScrollUpCallback { _, _ -> current?.web?.canScrollVertically(-1) == true }
        b.swipe.setOnRefreshListener {
            val t = current
            if (t != null && t.hasPage) t.web.reload() else b.swipe.isRefreshing = false
        }
        b.btnBack.setOnClickListener { current?.web?.let { if (it.canGoBack()) it.goBack() } }
        b.btnForward.setOnClickListener { current?.web?.let { if (it.canGoForward()) it.goForward() } }
        b.btnHome.setOnClickListener { current?.let { resetToHome(it) } }
        b.btnTabs.setOnClickListener { showTabs() }
        b.btnMenu.setOnClickListener { showMenu() }
        b.btnShield.setOnClickListener { showShieldInfo() }
        b.btnRetry.setOnClickListener { current?.let { retry(it) } }
        b.btnUnlock.setOnClickListener { promptUnlock() }
        b.btnLockTabs.setOnClickListener { showTabs() }
        b.btnReload.setOnClickListener {
            current?.let { t ->
                if (t.loading) { t.web.stopLoading(); t.loading = false; refreshUi() }
                else if (t.hasPage) t.web.reload()
            }
        }
    }

    /** Poziția barelor și fontul interfeței, din setări. */
    private fun applyLayoutPrefs() {
        if (appliedBottom != prefs.barBottom) {
            appliedBottom = prefs.barBottom
            val order = if (prefs.barBottom)
                listOf<View>(b.content, b.progress, b.addressBar, b.navBar)
            else
                listOf<View>(b.addressBar, b.progress, b.content, b.navBar)
            b.main.removeAllViews()
            order.forEach { b.main.addView(it) }
        }
        if (appliedFont != prefs.uiFont) {
            appliedFont = prefs.uiFont
            Fonts.apply(b.root, prefs.uiFont)
        }
    }

    private fun engine() = Engine.of(prefs.engine)

    private fun focusAddress() {
        b.address.requestFocus()
        getSystemService(InputMethodManager::class.java).showSoftInput(b.address, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(b.address.windowToken, 0)
    }

    private fun snack(res: Int) = Snackbar.make(b.root, res, Snackbar.LENGTH_SHORT).show()

    private fun submit() {
        val t = current ?: return
        val text = b.address.text.toString().trim()
        if (text.isEmpty()) return
        b.address.clearFocus()
        b.main.requestFocus()
        hideKeyboard()
        load(t, text)
    }

    private fun showLayer(layer: View, mascot: MascotView, kind: Mascot, show: Boolean) {
        val visible = layer.visibility == View.VISIBLE
        if (show && !visible) {
            layer.animate().cancel()
            layer.alpha = 0f
            layer.visibility = View.VISIBLE
            mascot.play(kind)
            layer.animate().alpha(1f).setDuration(260).start()
        } else if (!show && visible) {
            layer.animate().cancel()
            layer.animate().alpha(0f).setDuration(200).withEndAction {
                layer.visibility = View.GONE
                layer.alpha = 1f
                mascot.stop()
            }.start()
        }
    }

    private fun display(t: Tab) =
        if (!t.hasPage) "" else t.url.removePrefix("https://").removePrefix("http://").removeSuffix("/")

    private fun shieldColor(t: Tab): Int = when {
        t.hasPage && t.url.startsWith("http://") && prefs.riskWarn -> Color.parseColor("#F59E0B")
        t.incognito -> Color.parseColor("#5B9BFF")
        else -> getColor(R.color.blue)
    }

    private fun needsUnlock(t: Tab?) = appLocked || (t != null && t.locked && !t.unlocked)

    private fun refreshUi() {
        val t = current ?: return
        val locked = needsUnlock(t)
        val home = !t.hasPage && t.error == null && !locked
        val wasHome = b.homeLayer.visibility == View.VISIBLE
        val homeKind = when {
            t.incognito -> Mascot.INCOGNITO
            sleeping -> Mascot.IDLE
            else -> Mascot.WELCOME
        }
        showLayer(b.homeLayer, b.homeMascot, homeKind, home)
        if (home) b.homeMascot.play(homeKind)
        showLayer(b.offlineLayer, b.offlineMascot, Mascot.OFFLINE, !locked && t.error != null)
        showLayer(b.loadingLayer, b.loadingMascot, Mascot.SEARCHING,
            !locked && t.error == null && t.hasPage && t.loading && !t.painted)
        showLayer(b.lockLayer, b.lockMascot, Mascot.LOCK, locked)
        b.btnLockTabs.visibility = if (appLocked) View.GONE else View.VISIBLE
        if (home && !wasHome) { sleeping = false; scheduleIdle() }
        if (!home) handler.removeCallbacks(idleRun)

        val e = engine()
        b.homeTitle.setText(if (t.incognito) R.string.incognito_title else R.string.app_name)
        b.homeTag.setText(when {
            t.incognito -> R.string.incognito_tag
            prefs.kid -> R.string.kid_tag
            else -> R.string.home_tag
        })
        b.homeSearch.text = getString(R.string.home_search, e.label)
        b.address.hint = getString(R.string.hint_address, e.label)

        if (t.error != null) {
            b.offlineTitle.setText(if (t.offline) R.string.offline_title else R.string.error_title)
            b.offlineText.text = if (t.offline) getString(R.string.offline_text) else t.error
        }

        val dark = t.incognito
        val fg = if (dark) Color.WHITE else getColor(R.color.ink)
        b.addressBar.setBackgroundResource(if (dark) R.drawable.bg_pill_dark else R.drawable.bg_pill)
        b.address.setTextColor(fg)
        b.address.setHintTextColor(if (dark) Color.parseColor("#9AA4B2") else getColor(R.color.muted))
        b.btnReload.imageTintList = ColorStateList.valueOf(fg)
        b.btnShield.imageTintList = ColorStateList.valueOf(shieldColor(t))

        if (!b.address.hasFocus()) {
            val s = if (locked) "" else display(t)
            if (b.address.text.toString() != s) b.address.setText(s)
        }
        b.swipe.isEnabled = t.hasPage && t.error == null && !locked
        if (!t.loading) b.swipe.isRefreshing = false
        b.progress.visibility = if (t.loading) View.VISIBLE else View.INVISIBLE
        b.progress.setProgressCompat(t.progress, true)
        if (!t.loading) b.swipe.isRefreshing = false
        b.btnReload.visibility = if (t.hasPage) View.VISIBLE else View.INVISIBLE
        b.btnReload.setImageResource(if (t.loading) R.drawable.ic_close else R.drawable.ic_refresh)
        b.btnBack.alpha = if (t.web.canGoBack() && t.hasPage) 1f else 0.35f
        b.btnForward.alpha = if (t.web.canGoForward()) 1f else 0.35f
        b.tabCount.text = tabs.size.toString()
        applyAdaptive(t)
        refreshWidgets(t)
        updateSecure()
    }

    private fun changed(t: Tab) { if (t === current) refreshUi() }

    /** Captură de ecran blocată în file incognito, file blocate sau cu blocarea aplicației activă. */
    private fun updateSecure() {
        val secure = current?.incognito == true || prefs.appLock || current?.locked == true
        if (secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    // ---------------------------------------------------------------- lock

    private fun promptUnlock() {
        if (prompting) return
        prompting = true
        Auth.prompt(this, getString(R.string.unlock_title),
            onOk = {
                prompting = false
                appLocked = false
                current?.unlocked = true
                refreshUi()
            },
            onFail = { prompting = false })
    }

    private fun toggleTabLock(t: Tab, refresh: () -> Unit) {
        if (!t.locked) {
            if (!Auth.available(this)) { snack(R.string.lock_need_setup); return }
            t.locked = true
            t.unlocked = true
            refresh()
        } else {
            Auth.prompt(this, getString(R.string.unlock_title), onOk = { t.locked = false; refresh(); refreshUi() })
        }
    }

    // ---------------------------------------------------------------- tabs

    private fun incognitoSupported() = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

    private fun dropIncognitoProfile() {
        if (!incognitoSupported()) return
        try { ProfileStore.getInstance().deleteProfile(INCOGNITO_PROFILE) } catch (_: Exception) {}
    }

    private fun openIncognito() {
        if (prefs.kid) { showMascot(Mascot.KID, R.string.kid_block_title, R.string.kid_block_text); return }
        if (!incognitoSupported()) { showMascot(Mascot.RISK, R.string.incog_unsupported_title, R.string.incog_unsupported_text); return }
        newTab(null, true)
    }

    private fun makeTab(incognito: Boolean): Tab? {
        val web = WebView(this)
        if (incognito) {
            try { WebViewCompat.setProfile(web, INCOGNITO_PROFILE) } catch (e: Exception) { web.destroy(); return null }
        }
        val tab = Tab(web, incognito)
        configure(tab)
        tabs.add(tab)
        return tab
    }

    private fun newTab(url: String?, incognito: Boolean = false): Tab? {
        val tab = makeTab(incognito) ?: return null
        select(tab)
        if (url != null) load(tab, url)
        return tab
    }

    private fun select(tab: Tab) {
        val now = SystemClock.elapsedRealtime()
        val sp = splitPair
        if (sp != null && (tab === sp.first || tab === sp.second)) {
            current = tab
            tab.lastActive = now
            highlightSplit()
            tab.web.onResume()
            refreshUi()
            if (needsUnlock(tab)) promptUnlock()
            return
        }
        if (sp != null) clearSplitState()
        current?.takeIf { it !== tab }?.let { it.web.onPause(); it.lastActive = now }
        current = tab
        tab.lastActive = now
        b.webContainer.removeAllViews()
        (tab.web.parent as? ViewGroup)?.removeView(tab.web)
        b.webContainer.addView(tab.web, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        tab.web.onResume()
        tab.pending?.let { tab.pending = null; load(tab, it) }
        refreshUi()
        if (needsUnlock(tab)) promptUnlock()
    }

    private fun closeTab(t: Tab) {
        val i = tabs.indexOf(t)
        if (i < 0) return
        val sp = splitPair
        val wasSplit = sp != null && (t === sp.first || t === sp.second)
        if (wasSplit) clearSplitState()
        tabs.removeAt(i)
        (t.web.parent as? ViewGroup)?.removeView(t.web)
        t.web.destroy()
        when {
            tabs.isEmpty() -> newTab(null)
            current === t -> select(tabs[minOf(i, tabs.size - 1)])
            wasSplit -> { val c = current; if (c != null) select(c) else refreshUi() }
            else -> refreshUi()
        }
        if (t.incognito && tabs.none { it.incognito }) handler.postDelayed({ dropIncognitoProfile() }, 700)
    }

    private fun privacyHeaders(): Map<String, String> =
        if (prefs.dnt) mapOf("DNT" to "1", "Sec-GPC" to "1") else emptyMap()

    private fun load(t: Tab, input: String, bypass: Boolean = false) {
        if (prefs.kid && !SearchUtil.looksLikeUrl(input) && ContentFilter.textCategory(input) != ContentFilter.NONE) {
            showMascot(Mascot.KID, R.string.kid_block_title, R.string.kid_block_text)
            return
        }
        var target = SearchUtil.resolve(input, engine(), prefs.kid)
        if (prefs.cleanLinks) target = TrackingCleaner.clean(target)
        if (!bypass && guard(t, target)) return
        t.upgraded = null
        if ((prefs.httpsFirst || prefs.httpsOnly) && target.startsWith("http://")) {
            t.upgraded = target
            target = "https://" + target.removePrefix("http://")
        }
        t.error = null
        t.hasPage = true
        t.loading = true
        t.url = target
        applyJs(t, target)
        t.web.loadUrl(target, privacyHeaders())
        changed(t)
    }

    /** Verifică site-urile neadecvate. Returnează true dacă navigarea a fost oprită. */
    private fun guard(t: Tab, url: String): Boolean {
        if (ContentFilter.category(url) == ContentFilter.NONE) return false
        val host = Uri.parse(url).host ?: return false
        if (prefs.kid) {
            showMascot(Mascot.KID, R.string.kid_block_title, R.string.kid_block_text)
            return true
        }
        if (prefs.adultWarn && host !in confirmedHosts) {
            showSheet(Mascot.ADULT, getString(R.string.adult_title), getString(R.string.adult_text, host),
                getString(R.string.adult_yes), getString(R.string.adult_no),
                onOk = { confirmedHosts.add(host); load(t, url, true) })
            return true
        }
        return false
    }

    private fun retry(t: Tab) {
        t.error = null
        t.loading = true
        t.web.reload()
        changed(t)
    }

    private fun resetToHome(t: Tab) {
        t.web.stopLoading()
        t.hasPage = false; t.loading = false; t.painted = false
        t.error = null; t.title = ""; t.url = ""; t.upgraded = null; t.translatedFrom = null
        t.clearHistoryOnBlank = true
        t.web.loadUrl("about:blank")
        changed(t)
    }

    /** Închide toate filele, șterge datele și lasă o filă goală. */
    private fun panic() {
        val keep = current
        tabs.filter { it !== keep }.forEach { closeTab(it) }
        wipeData(false)
        keep?.let { resetToHome(it) }
        snack(R.string.panic_done)
    }

    private fun goBack() {
        if (customView != null) { hideCustom(); return }
        val t = current ?: return
        when {
            b.lockLayer.visibility == View.VISIBLE -> moveTaskToBack(true)
            b.address.hasFocus() -> { b.address.clearFocus(); b.main.requestFocus(); hideKeyboard() }
            t.hasPage && t.web.canGoBack() -> t.web.goBack()
            tabs.size > 1 -> closeTab(t)
            else -> finish()
        }
    }

    // ---------------------------------------------------------------- session

    private fun sessionJson(): String {
        val saved = tabs.filter { !it.incognito && it.hasPage && (it.pending != null || it.url.isNotEmpty()) }
        val ta = JSONArray()
        saved.forEach { t ->
            ta.put(JSONObject().put("u", t.pending ?: t.url).put("t", t.title).put("g", t.group).put("l", t.locked))
        }
        val ga = JSONArray()
        groups.forEach { g -> ga.put(JSONObject().put("id", g.id).put("n", g.name).put("c", g.color)) }
        return JSONObject().put("tabs", ta).put("groups", ga).put("cur", saved.indexOf(current)).toString()
    }

    private fun restoreSession(json: String?) {
        if (json.isNullOrEmpty()) return
        try {
            val o = JSONObject(json)
            val ga = o.getJSONArray("groups")
            for (i in 0 until ga.length()) {
                val g = ga.getJSONObject(i)
                groups.add(Group(g.getInt("id"), g.getString("n"), g.getInt("c")))
                nextGroupId = maxOf(nextGroupId, g.getInt("id") + 1)
            }
            val ta = o.getJSONArray("tabs")
            for (i in 0 until minOf(ta.length(), 20)) {
                val j = ta.getJSONObject(i)
                val t = makeTab(false) ?: continue
                val u = j.getString("u")
                t.pending = u
                t.url = u
                t.title = j.optString("t")
                t.hasPage = true
                t.group = j.optInt("g", -1)
                t.locked = j.optBoolean("l")
            }
            if (tabs.isNotEmpty()) select(tabs[o.optInt("cur", 0).coerceIn(0, tabs.size - 1)])
        } catch (_: Exception) {
        }
    }

    // ---------------------------------------------------------------- WebView

    private fun applyPrefs(tab: Tab) {
        val s = tab.web.settings
        s.blockNetworkImage = prefs.turbo
        val jsOn = jsAllowed(tab.url)
        s.javaScriptEnabled = jsOn
        s.domStorageEnabled = jsOn
        s.textZoom = prefs.textZoom
        s.cacheMode = if (tab.incognito) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
        Fonts.web(s, prefs.webFont)
        CookieManager.getInstance().setAcceptThirdPartyCookies(tab.web, !prefs.blockTpCookies)
    }

    private fun applyPrefsToAll() {
        tabs.forEach { applyPrefs(it) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configure(tab: Tab) {
        val web = tab.web
        web.settings.apply {
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            safeBrowsingEnabled = true
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            mediaPlaybackRequiresUserGesture = true
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
            tab.mobileUa = userAgentString.replace("; wv", "")
            userAgentString = tab.mobileUa
        }
        applyPrefs(tab)

        web.setDownloadListener { url, userAgent, disposition, mime, _ ->
            handleDownload(url, userAgent, disposition, mime)
        }

        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                if (!r.isForMainFrame && adblockActive) {
                    val host = r.url.host
                    val pageHost = Uri.parse(tab.url).host
                    val allowed = pageHost != null && pageHost in allowHosts
                    if (!allowed && host != pageHost && AdBlock.isBlocked(host)) {
                        AdBlock.session.incrementAndGet()
                        tab.blocked++
                        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    }
                }
                return null
            }

            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                val u = r.url
                when (u.scheme) {
                    "http", "https" -> {
                        if (r.isForMainFrame) {
                            val url = u.toString()
                            applyJs(tab, url)
                            if (prefs.cleanLinks) {
                                val cleaned = TrackingCleaner.clean(url)
                                if (cleaned != url) { v.loadUrl(cleaned, privacyHeaders()); return true }
                            }
                            if (guard(tab, url)) return true
                            if (u.scheme == "http" && (prefs.httpsFirst || prefs.httpsOnly)) {
                                tab.upgraded = url
                                v.loadUrl(url.replaceFirst("http://", "https://"), privacyHeaders())
                                return true
                            }
                        }
                        return false
                    }
                    "tel", "mailto", "sms", "geo" ->
                        try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) {}
                }
                return true // orice altă schemă este blocată
            }

            override fun onPageStarted(v: WebView, url: String, favicon: android.graphics.Bitmap?) {
                if (url == "about:blank") return
                tab.url = url
                tab.hasPage = true
                tab.loading = true
                tab.error = null
                tab.blocked = 0
                tab.themeColor = 0
                if (tab.translatedFrom != null && !url.contains("translate.goog") && !url.contains("translate.google")) {
                    tab.translatedFrom = null
                }
                changed(tab)
            }

            override fun onPageCommitVisible(v: WebView, url: String) {
                if (!tab.hasPage) return
                tab.painted = true
                changed(tab)
            }

            override fun onPageFinished(v: WebView, url: String) {
                if (url == "about:blank") {
                    if (tab.clearHistoryOnBlank) { v.clearHistory(); tab.clearHistoryOnBlank = false }
                    return
                }
                if (!tab.hasPage) return
                tab.loading = false
                tab.painted = true
                changed(tab)
                onPageDone(tab)
            }

            override fun doUpdateVisitedHistory(v: WebView, url: String, isReload: Boolean) {
                if (tab.hasPage && url != "about:blank") { tab.url = url; changed(tab) }
            }

            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                if (!r.isForMainFrame) return
                val fallback = tab.upgraded
                if (fallback != null && r.url.scheme == "https" && !prefs.httpsOnly) {
                    tab.upgraded = null   // site fără HTTPS: încearcă adresa http originală
                    v.loadUrl(fallback)
                    return
                }
                tab.error = if (fallback != null && prefs.httpsOnly) getString(R.string.err_https_only)
                else e.description.toString()
                tab.offline = !isOnline()
                tab.loading = false
                changed(tab)
            }

            override fun onReceivedSslError(v: WebView, h: android.webkit.SslErrorHandler, e: android.net.http.SslError) {
                h.cancel()   // niciodată nu trecem peste certificate invalide
                tab.error = getString(R.string.error_ssl)
                tab.offline = false
                tab.loading = false
                changed(tab)
            }

            override fun onSafeBrowsingHit(v: WebView, r: WebResourceRequest, threatType: Int, cb: SafeBrowsingResponse) {
                cb.backToSafety(false)
                if (!r.isForMainFrame) return
                val what = when (threatType) {
                    WebViewClient.SAFE_BROWSING_THREAT_MALWARE -> R.string.threat_malware
                    WebViewClient.SAFE_BROWSING_THREAT_PHISHING -> R.string.threat_phishing
                    WebViewClient.SAFE_BROWSING_THREAT_UNWANTED_SOFTWARE -> R.string.threat_unwanted
                    else -> R.string.threat_other
                }
                handler.postDelayed({ if (!tab.web.canGoBack()) resetToHome(tab) }, 400)
                showSheet(Mascot.RISK, getString(R.string.risk_title), getString(R.string.risk_text, getString(what)),
                    getString(R.string.back_safety))
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(v: WebView, p: Int) {
                if (!tab.hasPage) return
                tab.progress = p
                changed(tab)
            }

            override fun onReceivedTitle(v: WebView, t: String?) { tab.title = t ?: "" }

            override fun onCreateWindow(v: WebView, isDialog: Boolean, isUserGesture: Boolean, msg: android.os.Message): Boolean {
                if (!isUserGesture) return false   // blocare pop-up-uri automate
                val popup = newTab(null, tab.incognito) ?: return false
                (msg.obj as WebView.WebViewTransport).webView = popup.web
                msg.sendToTarget()
                return true
            }

            override fun onShowCustomView(view: View, cb: CustomViewCallback) {
                if (customView != null) { cb.onCustomViewHidden(); return }
                customView = view
                customCb = cb
                b.fullscreen.addView(view)
                b.fullscreen.visibility = View.VISIBLE
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(WindowInsetsCompat.Type.systemBars())
                }
            }

            override fun onHideCustomView() = hideCustom()

            override fun onShowFileChooser(v: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean {
                fileCb?.onReceiveValue(null)
                fileCb = cb
                return try { picker.launch(p.createIntent()); true } catch (e: ActivityNotFoundException) {
                    fileCb = null; cb.onReceiveValue(null); false
                }
            }
            // Camera, microfon, locație: refuzate implicit (nu suprascriem onPermissionRequest).
        }
    }

    private fun hideCustom() {
        if (customView == null) return
        b.fullscreen.removeAllViews()
        b.fullscreen.visibility = View.GONE
        customView = null
        customCb?.onCustomViewHidden()
        customCb = null
        WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
    }

    private fun isOnline(): Boolean {
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun wipeData(show: Boolean) {
        tabs.forEach { it.web.clearCache(true); it.web.clearHistory() }
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
        if (show) showMascot(Mascot.PRIVACY, R.string.cleared_title, R.string.cleared_text)
    }

    // ---------------------------------------------------------------- downloads

    private fun handleDownload(url: String, ua: String, disposition: String?, mime: String?) {
        if (!url.startsWith("http")) { snack(R.string.download_failed); return }
        val name = URLUtil.guessFileName(url, disposition, mime)
        val risky = name.substringAfterLast('.', "").lowercase() in RISKY
        if (prefs.kid && risky) { showMascot(Mascot.KID, R.string.kid_block_title, R.string.kid_block_text); return }
        if (prefs.dlHttpsOnly && url.startsWith("http://")) {
            showMascot(Mascot.RISK, R.string.dl_http_title, R.string.dl_http_text)
            return
        }
        if (risky && prefs.riskWarn) {
            showSheet(Mascot.RISK, getString(R.string.dl_risky_title), getString(R.string.dl_risky_text, name),
                getString(R.string.dl_anyway), getString(R.string.cancel),
                onOk = { startDownload(url, ua, mime, name) })
            return
        }
        if (prefs.dlAsk) {
            showSheet(Mascot.DOWNLOAD, getString(R.string.dl_ask_title), name,
                getString(R.string.download), getString(R.string.cancel),
                onOk = { startDownload(url, ua, mime, name) })
            return
        }
        startDownload(url, ua, mime, name)
    }

    private fun startDownload(url: String, ua: String, mime: String?, name: String) {
        try {
            val req = DownloadManager.Request(Uri.parse(url))
                .setMimeType(mime)
                .addRequestHeader("User-Agent", ua)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            if (prefs.dlWifiOnly) req.setAllowedNetworkTypes(DownloadManager.Request.NETWORK_WIFI)
            CookieManager.getInstance().getCookie(url)?.let { req.addRequestHeader("Cookie", it) }
            getSystemService(DownloadManager::class.java).enqueue(req)
            Snackbar.make(b.root, getString(R.string.download_started, name), Snackbar.LENGTH_SHORT).show()
        } catch (e: Exception) {
            snack(R.string.download_failed)
        }
    }

    // ---------------------------------------------------------------- translate

    private fun translateCurrent() {
        val t = current ?: return
        val original = t.translatedFrom
        if (original != null) {
            t.translatedFrom = null
            load(t, original, true)
            return
        }
        if (!t.hasPage) return
        showSheet(Mascot.TRANSLATE, getString(R.string.translate_title), getString(R.string.translate_text),
            getString(R.string.translate_choose), getString(R.string.cancel),
            onOk = { pickLanguage(t) })
    }

    private fun pickLanguage(t: Tab) {
        val names = Langs.list.map { it.second }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.translate_to)
            .setItems(names) { _, i ->
                val code = Langs.list[i].first
                prefs.translateLang = code
                doTranslate(t, code)
            }
            .show()
    }

    private fun doTranslate(t: Tab, code: String) {
        val src = t.url
        t.translatedFrom = src
        t.web.loadUrl("https://translate.google.com/translate?sl=auto&tl=$code&u=" + URLEncoder.encode(src, "UTF-8"))
    }

    // ---------------------------------------------------------------- sheets

    private fun BottomSheetDialog.open(content: View) {
        setContentView(content)
        behavior.skipCollapsed = true
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
        show()
    }

    private fun showSheet(
        kind: Mascot, title: CharSequence, text: CharSequence, ok: CharSequence,
        cancel: CharSequence? = null, onOk: (() -> Unit)? = null
    ) {
        val d = BottomSheetDialog(this)
        val v = layoutInflater.inflate(R.layout.sheet_mascot, null)
        val m = v.findViewById<MascotView>(R.id.sheetMascot)
        v.findViewById<TextView>(R.id.sheetTitle).text = title
        v.findViewById<TextView>(R.id.sheetText).text = text
        val okBtn = v.findViewById<MaterialButton>(R.id.sheetOk)
        val cancelBtn = v.findViewById<MaterialButton>(R.id.sheetCancel)
        okBtn.text = ok
        okBtn.setOnClickListener { d.dismiss(); onOk?.invoke() }
        if (cancel != null) {
            cancelBtn.text = cancel
            cancelBtn.setOnClickListener { d.dismiss() }
        } else {
            cancelBtn.visibility = View.GONE
        }
        Fonts.apply(v, prefs.uiFont)
        d.setOnDismissListener { m.stop() }
        d.open(v)
        m.play(kind)
    }

    private fun showMascot(kind: Mascot, title: Int, text: Int) =
        showSheet(kind, getString(title), getString(text), getString(R.string.ok))

    private fun levelName() = getString(when (prefs.level) {
        1 -> R.string.level_std
        2 -> R.string.level_enh
        3 -> R.string.level_strict
        4 -> R.string.level_max
        else -> R.string.level_custom
    })

    private fun showShieldInfo() {
        val t = current
        if (t != null && t.hasPage) { showSiteControls(t); return }
        if (t != null && t.hasPage && t.url.startsWith("http://") && prefs.riskWarn) {
            showMascot(Mascot.RISK, R.string.http_title, R.string.http_text)
            return
        }
        showSheet(Mascot.SECURITY, getString(R.string.shield_title, levelName()), getString(R.string.shield_text),
            getString(R.string.security_settings), getString(R.string.ok),
            onOk = { SettingsActivity.launch(this, SettingsActivity.Page.SECURITY) })
    }

    private fun showMenu() {
        val d = BottomSheetDialog(this)
        val v = layoutInflater.inflate(R.layout.sheet_menu, null)
        val t = current
        val host = t?.let { Uri.parse(it.url).host }

        fun click(id: Int, f: () -> Unit) = v.findViewById<View>(id).setOnClickListener { f() }
        fun disable(id: Int) { v.findViewById<View>(id).apply { alpha = 0.4f; isEnabled = false } }

        click(R.id.menuNewTab) { d.dismiss(); newTab(null) }
        click(R.id.menuPalette) { d.dismiss(); showPalette() }
        click(R.id.menuBookmarks) { d.dismiss(); showBookmarks() }
        v.findViewById<TextView>(R.id.menuBookmarkTitle)
            .setText(if (t != null && Bookmarks.has(prefs, t.url)) R.string.menu_unbookmark else R.string.menu_bookmark)
        click(R.id.menuBookmarkAdd) { d.dismiss(); toggleBookmark() }
        if (t == null || !t.hasPage) disable(R.id.menuBookmarkAdd)
        click(R.id.menuNotes) { d.dismiss(); showNotes() }
        click(R.id.menuScreenshot) { d.dismiss(); screenshotDialog() }
        if (t == null || !t.hasPage) disable(R.id.menuScreenshot)
        v.findViewById<TextView>(R.id.menuSplitTitle)
            .setText(if (splitPair != null) R.string.menu_split_exit else R.string.menu_split)
        click(R.id.menuSplit) { d.dismiss(); splitToggle() }
        click(R.id.menuIncognito) { d.dismiss(); openIncognito() }
        if (prefs.kid) disable(R.id.menuIncognito)
        click(R.id.menuDownloads) { d.dismiss(); startActivity(Intent(this, DownloadsActivity::class.java)) }

        v.findViewById<TextView>(R.id.menuTranslateTitle)
            .setText(if (t?.translatedFrom != null) R.string.menu_show_original else R.string.menu_translate)
        click(R.id.menuTranslate) { d.dismiss(); translateCurrent() }
        if (t == null || !t.hasPage) disable(R.id.menuTranslate)

        val desktop = v.findViewById<MaterialSwitch>(R.id.switchDesktop).also { it.isChecked = t?.desktop == true }
        click(R.id.menuDesktop) {
            d.dismiss()
            t?.let {
                it.desktop = !it.desktop
                it.web.settings.userAgentString = if (it.desktop) DESKTOP_UA else it.mobileUa
                if (it.hasPage) it.web.reload()
            }
        }
        if (t == null || !t.hasPage) disable(R.id.menuDesktop)

        val adSw = v.findViewById<MaterialSwitch>(R.id.switchAdblock)
        adSw.isChecked = adblockActive && !(host != null && host in allowHosts)
        click(R.id.menuAdblock) {
            d.dismiss()
            if (host != null) {
                val set = prefs.allowHosts.toMutableSet()
                if (host in set) set.remove(host) else set.add(host)
                prefs.allowHosts = set
                syncFlags()
                t?.web?.reload()
            }
        }
        if (!adblockActive || host == null) disable(R.id.menuAdblock)

        val turbo = v.findViewById<MaterialSwitch>(R.id.switchTurbo).also { it.isChecked = prefs.turbo }
        click(R.id.menuTurbo) {
            val on = !prefs.turbo
            prefs.turbo = on
            turbo.isChecked = on
            applyPrefsToAll()
            if (on) { d.dismiss(); showMascot(Mascot.TURBO, R.string.turbo_on_title, R.string.turbo_on_text) }
        }

        v.findViewById<TextView>(R.id.menuSecuritySub).text = levelName()
        click(R.id.menuSecurity) { d.dismiss(); SettingsActivity.launch(this, SettingsActivity.Page.SECURITY) }
        click(R.id.menuClear) {
            d.dismiss()
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.clear_confirm_title)
                .setMessage(R.string.clear_confirm_text)
                .setPositiveButton(R.string.clear) { _, _ -> wipeData(true) }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
        click(R.id.menuPanic) { d.dismiss(); confirmPanic() }
        click(R.id.menuSettings) { d.dismiss(); SettingsActivity.launch(this) }
        click(R.id.menuAbout) { d.dismiss(); startActivity(Intent(this, AboutActivity::class.java)) }
        click(R.id.menuPolicy) { d.dismiss(); startActivity(Intent(this, PolicyActivity::class.java)) }
        Fonts.apply(v, prefs.uiFont)
        d.open(v)
    }

    private fun confirmPanic() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.panic_confirm_title)
            .setMessage(R.string.panic_confirm_text)
            .setPositiveButton(R.string.clear) { _, _ -> panicWipe() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Închide toate filele, șterge datele și pornește o filă nouă. */
    private fun panicWipe() {
        splitPair = null
        splitPanes = null
        current = null
        tabs.toList().forEach { t ->
            (t.web.parent as? ViewGroup)?.removeView(t.web)
            t.web.destroy()
        }
        tabs.clear()
        groups.clear()
        prefs.session = ""
        wipeData(false)
        dropIncognitoProfile()
        b.webContainer.removeAllViews()
        newTab(null)
        snack(R.string.panic_done)
    }

    private fun showTabs() {
        val d = BottomSheetDialog(this)
        val v = layoutInflater.inflate(R.layout.sheet_tabs, null)
        val list = v.findViewById<LinearLayout>(R.id.tabList)

        fun fill() {
            list.removeAllViews()
            groups.removeAll { g -> tabs.none { it.group == g.id } }
            groups.forEach { g ->
                val members = tabs.filter { it.group == g.id }
                val h = layoutInflater.inflate(R.layout.item_group, list, false)
                h.findViewById<View>(R.id.groupDot).background =
                    GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(g.color) }
                h.findViewById<TextView>(R.id.groupName).text = "${g.name} · ${members.size}"
                h.findViewById<View>(R.id.groupClose).setOnClickListener { members.forEach { closeTab(it) }; fill() }
                list.addView(h)
                members.forEach { list.addView(tabRow(it, d) { fill() }) }
            }
            val free = tabs.filter { t -> groups.none { it.id == t.group } }
            if (groups.isNotEmpty() && free.isNotEmpty()) list.addView(Ui.section(this, getString(R.string.tabs)))
            free.forEach { list.addView(tabRow(it, d) { fill() }) }
            list.addView(Ui.note(this, getString(R.string.tabs_hint)))
            Fonts.apply(list, prefs.uiFont)
        }

        v.findViewById<View>(R.id.btnNewTab).setOnClickListener { d.dismiss(); newTab(null) }
        v.findViewById<View>(R.id.btnNewIncognito).setOnClickListener { d.dismiss(); openIncognito() }
        fill()
        Fonts.apply(v, prefs.uiFont)
        d.open(v)
    }

    private fun tabRow(t: Tab, d: BottomSheetDialog, refresh: () -> Unit): View {
        val row = layoutInflater.inflate(R.layout.item_tab, null)
        row.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 64)
        ).apply { bottomMargin = Ui.dp(this@MainActivity, 8) }
        row.findViewById<TextView>(R.id.tabTitle).text =
            t.title.ifBlank { getString(if (t.hasPage) R.string.app_name else R.string.new_tab) }
        val where0 = if (t.hasPage) display(t) else getString(R.string.home)
        val where = if (t.hasPage && t.pending != null) getString(R.string.tab_sleeping) + " · " + where0 else where0
        row.findViewById<TextView>(R.id.tabUrl).text =
            if (t.incognito) getString(R.string.incognito_label) + " · " + where else where
        row.findViewById<View>(R.id.tabLock).visibility = if (t.locked) View.VISIBLE else View.GONE
        row.isSelected = t === current
        row.setOnClickListener { select(t); d.dismiss() }
        row.setOnLongClickListener { tabOptions(t, refresh); true }
        row.findViewById<View>(R.id.tabClose).setOnClickListener { closeTab(t); refresh() }
        return row
    }

    private fun tabOptions(t: Tab, refresh: () -> Unit) {
        val items = mutableListOf<Pair<String, () -> Unit>>()
        items += getString(if (t.group >= 0) R.string.group_change else R.string.group_add) to { chooseGroup(t, refresh) }
        if (t.group >= 0) items += getString(R.string.group_remove) to { t.group = -1; refresh() }
        if (!t.incognito) items += getString(if (t.locked) R.string.tab_unlock_remove else R.string.tab_lock) to { toggleTabLock(t, refresh) }
        items += getString(R.string.close_tab) to { closeTab(t); refresh() }
        MaterialAlertDialogBuilder(this)
            .setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }
            .show()
    }

    private fun chooseGroup(t: Tab, refresh: () -> Unit) {
        val names = (groups.map { it.name } + getString(R.string.group_new)).toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.group_choose)
            .setItems(names) { _, i ->
                if (i < groups.size) { t.group = groups[i].id; refresh() } else promptNewGroup(t, refresh)
            }
            .show()
    }

    private fun promptNewGroup(t: Tab, refresh: () -> Unit) {
        val input = EditText(this).apply {
            hint = getString(R.string.group_name)
            setSingleLine(true)
        }
        val box = FrameLayout(this).apply {
            val p = Ui.dp(this@MainActivity, 24)
            setPadding(p, Ui.dp(this@MainActivity, 8), p, 0)
            addView(input)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.group_new)
            .setView(box)
            .setPositiveButton(R.string.ok) { _, _ ->
                val name = input.text.toString().trim().ifEmpty { getString(R.string.group_default, groups.size + 1) }
                val g = Group(nextGroupId++, name, GROUP_COLORS[groups.size % GROUP_COLORS.size])
                groups.add(g)
                t.group = g.id
                refresh()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // ================================================================ v1.3: funcții noi

    private fun dp(v: Int) = Ui.dp(this, v)

    // ---------------------------------------------------------------- JavaScript pe site

    private fun jsAllowed(url: String?): Boolean {
        val host = if (url.isNullOrEmpty()) null else Uri.parse(url).host
        return prefs.js && !(host != null && host in prefs.jsOffHosts)
    }

    private fun applyJs(t: Tab, url: String) {
        val on = jsAllowed(url)
        t.web.settings.javaScriptEnabled = on
        t.web.settings.domStorageEnabled = on
    }

    // ---------------------------------------------------------------- hibernare file

    /** „Adoarme” filele nefolosite: eliberează memoria, iar fila se reîncarcă la prima deschidere. */
    private fun hibernateTabs() {
        if (!prefs.hibernate) return
        val now = SystemClock.elapsedRealtime()
        val limit = prefs.hibernateMin * 60_000L
        val sp = splitPair
        for (t in tabs) {
            if (t === current) continue
            if (sp != null && (t === sp.first || t === sp.second)) continue
            if (!t.hasPage || t.pending != null || t.loading || t.url.isEmpty()) continue
            if (t.lastActive == 0L || now - t.lastActive < limit) continue
            t.pending = t.url
            t.clearHistoryOnBlank = true
            t.web.loadUrl("about:blank")
        }
    }

    // ---------------------------------------------------------------- reacții mascotă, culori adaptive

    private fun onPageDone(t: Tab) {
        if (prefs.adaptive && !t.incognito && t.themeColor == 0) {
            t.web.evaluateJavascript(
                "(function(){var m=document.querySelector('meta[name=theme-color]');return m?m.content:'';})()"
            ) { v ->
                val s = v?.trim('"') ?: ""
                if (s.isNotEmpty()) {
                    try { t.themeColor = Color.parseColor(s); changed(t) } catch (_: Exception) {}
                }
            }
        }
        val n = t.blocked
        if (prefs.trackerToast && t === current && n >= 8) {
            t.blocked = 0
            showReaction(n)
        }
    }

    private fun applyAdaptive(t: Tab) {
        if (!prefs.adaptive || t.incognito || !t.hasPage || t.themeColor == 0) return
        val c = t.themeColor
        val lum = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255.0
        val fg = if (lum > 0.6) Color.parseColor("#101828") else Color.WHITE
        val bg = GradientDrawable().apply {
            setColor(c)
            cornerRadius = dp(28).toFloat()
        }
        b.addressBar.background = bg
        b.address.setTextColor(fg)
        b.address.setHintTextColor(fg)
        b.btnReload.imageTintList = ColorStateList.valueOf(fg)
    }

    private fun showReaction(n: Int) {
        reactionView?.let { (it.parent as? ViewGroup)?.removeView(it) }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_pill)
            setPadding(dp(8), dp(6), dp(16), dp(6))
            elevation = dp(4).toFloat()
        }
        val m = MascotView(this)
        row.addView(m, LinearLayout.LayoutParams(dp(44), dp(44)))
        row.addView(TextView(this).apply {
            text = getString(R.string.tracker_reaction, n)
            setTextColor(getColor(R.color.ink))
            textSize = 14f
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginStart = dp(8)
        })
        val lp = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(16)
        }
        b.content.addView(row, lp)
        reactionView = row
        m.play(Mascot.PRIVACY)
        row.alpha = 0f
        row.animate().alpha(1f).setDuration(250).start()
        handler.postDelayed({
            row.animate().alpha(0f).setDuration(300).withEndAction {
                m.stop()
                (row.parent as? ViewGroup)?.removeView(row)
            }.start()
        }, 3500)
    }

    // ---------------------------------------------------------------- pagina de start: carduri

    private fun refreshWidgets(t: Tab) {
        if (b.homeLayer.visibility != View.VISIBLE) return
        b.homeWidgets.removeAllViews()
        if (t.incognito) return
        fun chip(label: String, onClick: () -> Unit) {
            val tv = TextView(this).apply {
                text = label
                setTextColor(getColor(R.color.ink))
                textSize = 13f
                gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.bg_card_ripple)
                setPadding(dp(8), dp(12), dp(8), dp(12))
                isClickable = true
                isFocusable = true
                setOnClickListener { onClick() }
            }
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            lp.marginStart = dp(4)
            lp.marginEnd = dp(4)
            b.homeWidgets.addView(tv, lp)
        }
        if (prefs.wBookmarks) chip(getString(R.string.w_bookmarks, Bookmarks.all(prefs).size)) { showBookmarks() }
        if (prefs.wPrivacy) chip(getString(R.string.w_blocked, AdBlock.session.get())) {
            SettingsActivity.launch(this, SettingsActivity.Page.ADBLOCK)
        }
        if (prefs.wDownloads) chip(getString(R.string.w_downloads)) {
            startActivity(Intent(this, DownloadsActivity::class.java))
        }
        Fonts.apply(b.homeWidgets, prefs.uiFont)
    }

    // ---------------------------------------------------------------- marcaje

    private fun toggleBookmark() {
        val t = current ?: return
        if (!t.hasPage || t.url.isEmpty()) return
        if (Bookmarks.has(prefs, t.url)) {
            Bookmarks.remove(prefs, t.url)
            snack(R.string.bookmark_removed)
        } else {
            Bookmarks.add(prefs, t.title.ifBlank { display(t) }, t.url)
            snack(R.string.bookmark_added)
        }
        refreshWidgets(t)
    }

    private fun showBookmarks() {
        val d = BottomSheetDialog(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(20))
        }
        box.addView(TextView(this).apply {
            setText(R.string.menu_bookmarks)
            setTextColor(getColor(R.color.ink))
            textSize = 20f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(4), 0, 0, dp(12))
        })
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(list)
        fun fill() {
            list.removeAllViews()
            val items = Bookmarks.all(prefs)
            if (items.isEmpty()) list.addView(Ui.note(this, getString(R.string.bookmarks_empty)))
            items.forEach { bm ->
                val del = android.widget.ImageButton(this).apply {
                    setImageResource(R.drawable.ic_close)
                    setBackgroundResource(android.R.color.transparent)
                    contentDescription = getString(R.string.close)
                    layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
                    setOnClickListener {
                        Bookmarks.remove(prefs, bm.url)
                        fill()
                        current?.let { refreshWidgets(it) }
                    }
                }
                list.addView(Ui.row(this, bm.title, bm.url, del) {
                    d.dismiss()
                    current?.let { load(it, bm.url) }
                })
            }
            Fonts.apply(list, prefs.uiFont)
        }
        fill()
        val sv = android.widget.ScrollView(this)
        sv.addView(box)
        d.open(sv)
    }

    // ---------------------------------------------------------------- notițe rapide

    private fun showNotes() {
        val t = current
        val host = t?.let { if (it.url.isEmpty()) null else Uri.parse(it.url).host }
        val key = if (host.isNullOrEmpty()) "general" else host
        val d = BottomSheetDialog(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        box.addView(TextView(this).apply {
            text = getString(R.string.notes_title, if (key == "general") getString(R.string.notes_general) else key)
            setTextColor(getColor(R.color.ink))
            textSize = 20f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        val input = EditText(this).apply {
            setText(Notes.get(prefs, key))
            hint = getString(R.string.notes_hint)
            minLines = 6
            gravity = Gravity.TOP or Gravity.START
            setTextColor(getColor(R.color.ink))
            setHintTextColor(getColor(R.color.muted))
            setBackgroundResource(R.drawable.bg_pill)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        box.addView(input, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(12) })
        d.setOnDismissListener { Notes.set(prefs, key, input.text.toString()) }
        Fonts.apply(box, prefs.uiFont)
        d.open(box)
    }

    // ---------------------------------------------------------------- paleta de comenzi

    private fun showPalette() {
        class Cmd(val label: String, val sub: String?, val act: () -> Unit)
        val cmds = mutableListOf<Cmd>()
        fun cmd(label: String, sub: String? = null, act: () -> Unit) { cmds.add(Cmd(label, sub, act)) }

        cmd(getString(R.string.new_tab)) { newTab(null) }
        cmd(getString(R.string.new_incognito)) { openIncognito() }
        cmd(getString(R.string.menu_downloads)) { startActivity(Intent(this, DownloadsActivity::class.java)) }
        cmd(getString(R.string.menu_bookmarks)) { showBookmarks() }
        cmd(getString(R.string.menu_notes)) { showNotes() }
        cmd(getString(R.string.menu_screenshot)) { screenshotDialog() }
        cmd(getString(R.string.menu_split)) { splitToggle() }
        cmd(getString(R.string.menu_translate)) { translateCurrent() }
        cmd(getString(R.string.menu_turbo)) { prefs.turbo = !prefs.turbo; applyPrefsToAll() }
        cmd(getString(R.string.menu_clear)) { wipeData(true) }
        cmd(getString(R.string.menu_panic)) { confirmPanic() }
        cmd(getString(R.string.menu_settings)) { SettingsActivity.launch(this) }
        for (p in SettingsActivity.Page.values()) {
            cmd(getString(p.title), getString(R.string.menu_settings)) { SettingsActivity.launch(this, p) }
        }
        tabs.forEach { t ->
            cmd(getString(R.string.palette_tab, t.title.ifBlank { display(t) }), display(t)) { select(t) }
        }
        Bookmarks.all(prefs).forEach { bm ->
            cmd(bm.title, bm.url) { current?.let { load(it, bm.url) } }
        }

        val d = BottomSheetDialog(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(20))
        }
        val input = EditText(this).apply {
            hint = getString(R.string.palette_hint)
            setSingleLine(true)
            setTextColor(getColor(R.color.ink))
            setHintTextColor(getColor(R.color.muted))
            setBackgroundResource(R.drawable.bg_pill)
            setPadding(dp(18), dp(14), dp(18), dp(14))
        }
        box.addView(input, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) })
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(list)

        fun render(q: String) {
            list.removeAllViews()
            val query = q.trim().lowercase()
            val shown = cmds.filter {
                query.isEmpty() || it.label.lowercase().contains(query) || (it.sub?.lowercase()?.contains(query) == true)
            }.take(8)
            shown.forEach { c ->
                list.addView(Ui.row(this, c.label, c.sub, null) { d.dismiss(); c.act() })
            }
            Fonts.apply(list, prefs.uiFont)
        }
        render("")
        input.doOnTextChanged { text, _, _, _ -> render(text?.toString() ?: "") }
        Fonts.apply(box, prefs.uiFont)
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        d.open(box)
        input.requestFocus()
    }

    // ---------------------------------------------------------------- capturi de ecran

    private fun screenshotDialog() {
        val t = current ?: return
        if (!t.hasPage) return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.menu_screenshot)
            .setItems(arrayOf(getString(R.string.shot_visible), getString(R.string.shot_full))) { _, i ->
                if (i == 0) visibleShot(t) else fullPageShot(t)
            }
            .show()
    }

    private fun visibleShot(t: Tab) {
        val web = t.web
        if (web.width <= 0 || web.height <= 0) { snack(R.string.shot_failed); return }
        try {
            val bmp = Bitmap.createBitmap(web.width, web.height, Bitmap.Config.ARGB_8888)
            web.draw(Canvas(bmp))
            saveBitmap(bmp)
        } catch (e: Exception) {
            snack(R.string.shot_failed)
        }
    }

    /** Derulează pagina treptat și lipește capturile (nu atinge ecranul cât durează). */
    private fun fullPageShot(t: Tab) {
        val web = t.web
        val w = web.width
        val vh = web.height
        val total = minOf((web.contentHeight * resources.displayMetrics.density).toInt(), 9000)
        if (w <= 0 || vh <= 0 || total <= 0) { snack(R.string.shot_failed); return }
        snack(R.string.shot_wait)
        val out: Bitmap = try {
            Bitmap.createBitmap(w, total, Bitmap.Config.RGB_565)
        } catch (e: Throwable) {
            snack(R.string.shot_failed)
            return
        }
        val canvas = Canvas(out)
        val startY = web.scrollY
        var y = 0
        fun step() {
            web.scrollTo(0, y)
            handler.postDelayed({
                try {
                    val actual = web.scrollY
                    val shot = Bitmap.createBitmap(w, vh, Bitmap.Config.RGB_565)
                    web.draw(Canvas(shot))
                    canvas.drawBitmap(shot, 0f, actual.toFloat(), null)
                    shot.recycle()
                    y += vh
                    if (y >= total || actual + vh >= total) {
                        web.scrollTo(0, startY)
                        saveBitmap(out)
                    } else {
                        step()
                    }
                } catch (e: Throwable) {
                    web.scrollTo(0, startY)
                    snack(R.string.shot_failed)
                }
            }, 350)
        }
        step()
    }

    private fun saveBitmap(bmp: Bitmap) {
        try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "Nelo_" + System.currentTimeMillis() + ".png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Nelo")
            }
            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri == null) { snack(R.string.shot_failed); return }
            contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            Snackbar.make(b.root, R.string.shot_saved, Snackbar.LENGTH_LONG)
                .setAction(R.string.share) {
                    val send = Intent(Intent.ACTION_SEND)
                        .setType("image/png")
                        .putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    startActivity(Intent.createChooser(send, null))
                }
                .show()
        } catch (e: Exception) {
            snack(R.string.shot_failed)
        }
    }

    // ---------------------------------------------------------------- split view

    private fun splitToggle() {
        if (splitPair != null) { exitSplit(); return }
        val a = current ?: return
        val others = tabs.filter { it !== a }
        val names = (others.map { it.title.ifBlank { display(it).ifEmpty { getString(R.string.new_tab) } } } +
            getString(R.string.new_tab)).toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.split_choose)
            .setItems(names) { _, i ->
                val other = if (i < others.size) others[i] else makeTab(a.incognito)
                if (other != null) enterSplit(a, other)
            }
            .show()
    }

    private fun clearSplitState() {
        splitPair?.let { sp ->
            sp.first.web.setOnTouchListener(null)
            sp.second.web.setOnTouchListener(null)
            (sp.first.web.parent as? ViewGroup)?.removeView(sp.first.web)
            (sp.second.web.parent as? ViewGroup)?.removeView(sp.second.web)
        }
        splitPair = null
        splitPanes = null
        b.webContainer.removeAllViews()
    }

    private fun exitSplit() {
        val keep = current ?: splitPair?.first
        clearSplitState()
        if (keep != null) select(keep)
    }

    private fun enterSplit(a: Tab, other: Tab) {
        if (a === other) return
        clearSplitState()
        (a.web.parent as? ViewGroup)?.removeView(a.web)
        (other.web.parent as? ViewGroup)?.removeView(other.web)
        b.webContainer.removeAllViews()
        val land = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val host = LinearLayout(this).apply {
            orientation = if (land) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        }
        val p1 = FrameLayout(this)
        val p2 = FrameLayout(this)
        p1.addView(a.web, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        p2.addView(other.web, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        val lp1 = LinearLayout.LayoutParams(
            if (land) 0 else LinearLayout.LayoutParams.MATCH_PARENT,
            if (land) LinearLayout.LayoutParams.MATCH_PARENT else 0, 1f
        ).apply { if (land) marginEnd = dp(3) else bottomMargin = dp(3) }
        val lp2 = LinearLayout.LayoutParams(
            if (land) 0 else LinearLayout.LayoutParams.MATCH_PARENT,
            if (land) LinearLayout.LayoutParams.MATCH_PARENT else 0, 1f
        )
        host.addView(p1, lp1)
        host.addView(p2, lp2)
        b.webContainer.addView(host, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        splitPair = Pair(a, other)
        splitPanes = Pair(p1, p2)
        for (t in listOf(a, other)) {
            t.web.setOnTouchListener { _, ev ->
                if (ev.action == MotionEvent.ACTION_DOWN && current !== t) {
                    current = t
                    highlightSplit()
                    refreshUi()
                }
                false
            }
        }
        other.pending?.let { other.pending = null; load(other, it) }
        other.web.onResume()
        current = a
        highlightSplit()
        refreshUi()
    }

    private fun highlightSplit() {
        val panes = splitPanes ?: return
        val sp = splitPair ?: return
        val firstActive = current === sp.first
        val blue = getColor(R.color.blue)
        fun style(p: FrameLayout, on: Boolean) {
            p.setBackgroundColor(if (on) blue else Color.TRANSPARENT)
            val pad = if (on) dp(2) else 0
            p.setPadding(pad, pad, pad, pad)
        }
        style(panes.first, firstActive)
        style(panes.second, !firstActive)
    }

    // ---------------------------------------------------------------- controale pe site

    private fun showSiteControls(t: Tab) {
        val host = Uri.parse(t.url).host ?: ""
        val d = BottomSheetDialog(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(20))
        }
        val m = MascotView(this)
        box.addView(m, LinearLayout.LayoutParams(dp(120), dp(120)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        box.addView(TextView(this).apply {
            text = host.ifEmpty { display(t) }
            gravity = Gravity.CENTER
            setTextColor(getColor(R.color.ink))
            textSize = 20f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val status = if (t.url.startsWith("http://")) getString(R.string.site_not_secure)
        else getString(R.string.site_secure, levelName())
        box.addView(Ui.note(this, status))

        fun sw(title: Int, sub: Int?, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
            val s = MaterialSwitch(this).apply { isChecked = checked; isClickable = false; isFocusable = false }
            val row = Ui.row(this, getString(title), sub?.let { getString(it) }, s) {
                val v = !s.isChecked
                s.isChecked = v
                onChange(v)
            }
            if (!enabled) { row.alpha = 0.4f; row.isEnabled = false; row.isClickable = false }
            box.addView(row)
        }
        sw(R.string.site_ads, R.string.site_ads_sub, adblockActive && host !in allowHosts, adblockActive && host.isNotEmpty()) { on ->
            val set = prefs.allowHosts.toMutableSet()
            if (on) set.remove(host) else set.add(host)
            prefs.allowHosts = set
            syncFlags()
            t.web.reload()
        }
        sw(R.string.site_js, R.string.site_js_sub, host !in prefs.jsOffHosts, prefs.js && host.isNotEmpty()) { on ->
            val set = prefs.jsOffHosts.toMutableSet()
            if (on) set.remove(host) else set.add(host)
            prefs.jsOffHosts = set
            applyJs(t, t.url)
            t.web.reload()
        }
        sw(R.string.menu_desktop, null, t.desktop, true) { on ->
            t.desktop = on
            t.web.settings.userAgentString = if (on) DESKTOP_UA else t.mobileUa
            t.web.reload()
        }
        box.addView(Ui.row(this, getString(R.string.security_settings), null, Ui.icon(this, R.drawable.ic_chevron)) {
            d.dismiss()
            SettingsActivity.launch(this, SettingsActivity.Page.SECURITY)
        })
        d.setOnDismissListener { m.stop() }
        Fonts.apply(box, prefs.uiFont)
        val sv = android.widget.ScrollView(this)
        sv.addView(box)
        d.open(sv)
        m.play(Mascot.SECURITY)
    }
}
