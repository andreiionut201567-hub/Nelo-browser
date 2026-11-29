package com.nelo.browser

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.snackbar.Snackbar
import com.nelo.browser.databinding.ActivityMainBinding

/** O filă = un WebView + starea lui. */
class Tab(val web: WebView) {
    var title = ""
    var url = ""
    var hasPage = false      // false = se vede ecranul de start
    var loading = false
    var painted = false      // pagina a afișat deja conținut
    var progress = 0
    var error: String? = null
    var offline = false
    var upgraded: String? = null   // adresa http originală, dacă am forțat HTTPS
    var clearHistoryOnBlank = false
}

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private lateinit var prefs: Prefs
    private lateinit var cm: ConnectivityManager
    private val tabs = mutableListOf<Tab>()
    private var current: Tab? = null
    private val handler = Handler(Looper.getMainLooper())
    private var sleeping = false
    private var customView: View? = null
    private var customCb: WebChromeClient.CustomViewCallback? = null
    private var fileCb: ValueCallback<Array<Uri>>? = null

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
        if (b.homeLayer.visibility == View.VISIBLE) {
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
        cm = getSystemService(ConnectivityManager::class.java)
        cm.registerDefaultNetworkCallback(netCb)
        setupUi()
        newTab(intent?.dataString)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goBack()
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.dataString?.let { newTab(it) }
    }

    override fun onResume() {
        super.onResume()
        current?.web?.onResume()
        if (b.homeLayer.visibility == View.VISIBLE) {
            b.homeMascot.play(if (sleeping) Mascot.IDLE else Mascot.WELCOME)
            scheduleIdle()
        }
        if (b.offlineLayer.visibility == View.VISIBLE) b.offlineMascot.play(Mascot.OFFLINE)
        if (b.loadingLayer.visibility == View.VISIBLE) b.loadingMascot.play(Mascot.SEARCHING)
    }

    override fun onPause() {
        handler.removeCallbacks(idleRun)
        current?.web?.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        runCatching { cm.unregisterNetworkCallback(netCb) }
        handler.removeCallbacksAndMessages(null)
        tabs.forEach { it.web.destroy() }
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
        handler.postDelayed(idleRun, 25_000)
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
        b.btnBack.setOnClickListener { current?.web?.let { if (it.canGoBack()) it.goBack() } }
        b.btnForward.setOnClickListener { current?.web?.let { if (it.canGoForward()) it.goForward() } }
        b.btnHome.setOnClickListener { current?.let { resetToHome(it) } }
        b.btnTabs.setOnClickListener { showTabs() }
        b.btnMenu.setOnClickListener { showMenu() }
        b.btnShield.setOnClickListener { showShieldInfo() }
        b.btnRetry.setOnClickListener { current?.let { retry(it) } }
        b.btnReload.setOnClickListener {
            current?.let { t ->
                if (t.loading) { t.web.stopLoading(); t.loading = false; refreshUi() }
                else if (t.hasPage) t.web.reload()
            }
        }
    }

    private fun focusAddress() {
        b.address.requestFocus()
        getSystemService(InputMethodManager::class.java).showSoftInput(b.address, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(b.address.windowToken, 0)
    }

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
            layer.visibility = View.VISIBLE
            mascot.play(kind)
        } else if (!show && visible) {
            layer.visibility = View.GONE
            mascot.stop()
        }
    }

    private fun display(t: Tab) =
        if (!t.hasPage) "" else t.url.removePrefix("https://").removePrefix("http://").removeSuffix("/")

    private fun refreshUi() {
        val t = current ?: return
        val wasHome = b.homeLayer.visibility == View.VISIBLE
        val home = !t.hasPage && t.error == null
        showLayer(b.homeLayer, b.homeMascot, Mascot.WELCOME, home)
        showLayer(b.offlineLayer, b.offlineMascot, Mascot.OFFLINE, t.error != null)
        showLayer(b.loadingLayer, b.loadingMascot, Mascot.SEARCHING,
            t.error == null && t.hasPage && t.loading && !t.painted)
        if (home && !wasHome) { sleeping = false; scheduleIdle() }
        if (!home) handler.removeCallbacks(idleRun)

        if (t.error != null) {
            b.offlineTitle.setText(if (t.offline) R.string.offline_title else R.string.error_title)
            b.offlineText.text = if (t.offline) getString(R.string.offline_text) else t.error
        }
        if (!b.address.hasFocus()) b.address.setText(display(t))
        b.progress.visibility = if (t.loading) View.VISIBLE else View.INVISIBLE
        b.progress.setProgressCompat(t.progress, true)
        b.btnReload.visibility = if (t.hasPage) View.VISIBLE else View.INVISIBLE
        b.btnReload.setImageResource(if (t.loading) R.drawable.ic_close else R.drawable.ic_refresh)
        b.btnBack.alpha = if (t.web.canGoBack() && t.hasPage) 1f else 0.35f
        b.btnForward.alpha = if (t.web.canGoForward()) 1f else 0.35f
        b.tabCount.text = tabs.size.toString()
        b.btnShield.imageTintList =
            ColorStateList.valueOf(getColor(if (prefs.shield) R.color.blue else R.color.muted))
    }

    private fun changed(t: Tab) { if (t === current) refreshUi() }

    // ---------------------------------------------------------------- tabs

    private fun newTab(url: String?): Tab {
        val tab = Tab(WebView(this))
        configure(tab)
        tabs.add(tab)
        select(tab)
        if (url != null) load(tab, url)
        return tab
    }

    private fun select(tab: Tab) {
        current?.takeIf { it !== tab }?.web?.onPause()
        current = tab
        b.webContainer.removeAllViews()
        (tab.web.parent as? ViewGroup)?.removeView(tab.web)
        b.webContainer.addView(tab.web, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        tab.web.onResume()
        refreshUi()
    }

    private fun closeTab(t: Tab) {
        val i = tabs.indexOf(t)
        if (i < 0) return
        tabs.removeAt(i)
        (t.web.parent as? ViewGroup)?.removeView(t.web)
        t.web.destroy()
        when {
            tabs.isEmpty() -> newTab(null)
            current === t -> select(tabs[minOf(i, tabs.size - 1)])
            else -> refreshUi()
        }
    }

    private fun privacyHeaders(): Map<String, String> =
        if (prefs.shield) mapOf("DNT" to "1", "Sec-GPC" to "1") else emptyMap()

    private fun load(t: Tab, input: String) {
        var target = SearchUtil.resolve(input)
        t.upgraded = null
        if (prefs.shield && target.startsWith("http://")) {
            t.upgraded = target
            target = "https://" + target.removePrefix("http://")
        }
        t.error = null
        t.hasPage = true
        t.loading = true
        t.url = target
        t.web.loadUrl(target, privacyHeaders())
        changed(t)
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
        t.error = null; t.title = ""; t.url = ""; t.upgraded = null
        t.clearHistoryOnBlank = true
        t.web.loadUrl("about:blank")
        changed(t)
    }

    private fun goBack() {
        if (customView != null) { hideCustom(); return }
        val t = current ?: return
        when {
            b.address.hasFocus() -> { b.address.clearFocus(); b.main.requestFocus(); hideKeyboard() }
            t.hasPage && t.web.canGoBack() -> t.web.goBack()
            tabs.size > 1 -> closeTab(t)
            else -> finish()
        }
    }

    // ---------------------------------------------------------------- WebView

    @SuppressLint("SetJavaScriptEnabled")
    private fun configure(tab: Tab) {
        val web = tab.web
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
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
            userAgentString = userAgentString.replace("; wv", "")
        }
        applyPrefs(web)

        web.setDownloadListener { url, userAgent, disposition, mime, _ ->
            try {
                require(url.startsWith("http"))
                val name = URLUtil.guessFileName(url, disposition, mime)
                val req = DownloadManager.Request(Uri.parse(url))
                    .setMimeType(mime)
                    .addRequestHeader("User-Agent", userAgent)
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                CookieManager.getInstance().getCookie(url)?.let { req.addRequestHeader("Cookie", it) }
                getSystemService(DownloadManager::class.java).enqueue(req)
                Snackbar.make(b.root, getString(R.string.download_started, name), Snackbar.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Snackbar.make(b.root, R.string.download_failed, Snackbar.LENGTH_SHORT).show()
            }
        }

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                val u = r.url
                when (u.scheme) {
                    "http" -> {
                        if (prefs.shield && r.isForMainFrame) {
                            tab.upgraded = u.toString()
                            v.loadUrl(u.buildUpon().scheme("https").build().toString(), privacyHeaders())
                            return true
                        }
                        return false
                    }
                    "https" -> return false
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
            }

            override fun doUpdateVisitedHistory(v: WebView, url: String, isReload: Boolean) {
                if (tab.hasPage && url != "about:blank") { tab.url = url; changed(tab) }
            }

            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                if (!r.isForMainFrame) return
                val fallback = tab.upgraded
                if (fallback != null && r.url.scheme == "https") {
                    tab.upgraded = null   // site fără HTTPS: încearcă adresa http originală
                    v.loadUrl(fallback)
                    return
                }
                tab.error = e.description.toString()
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
                val popup = newTab(null)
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

    private fun applyPrefs(web: WebView) {
        web.settings.blockNetworkImage = prefs.turbo
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, !prefs.shield)
    }

    private fun applyPrefsToAll() {
        tabs.forEach { applyPrefs(it.web) }
        refreshUi()
    }

    private fun isOnline(): Boolean {
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun clearData() {
        tabs.forEach { it.web.clearCache(true); it.web.clearHistory() }
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
        showMascot(Mascot.PRIVACY, R.string.cleared_title, R.string.cleared_text)
    }

    // ---------------------------------------------------------------- sheets

    private fun BottomSheetDialog.open(content: View) {
        setContentView(content)
        behavior.skipCollapsed = true
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
        show()
    }

    private fun showMascot(kind: Mascot, title: Int, text: Int) {
        val d = BottomSheetDialog(this)
        val v = layoutInflater.inflate(R.layout.sheet_mascot, null)
        val m = v.findViewById<MascotView>(R.id.sheetMascot)
        v.findViewById<TextView>(R.id.sheetTitle).setText(title)
        v.findViewById<TextView>(R.id.sheetText).setText(text)
        v.findViewById<View>(R.id.sheetOk).setOnClickListener { d.dismiss() }
        d.setOnDismissListener { m.stop() }
        d.open(v)
        m.play(kind)
    }

    private fun showShieldInfo() {
        if (prefs.shield) showMascot(Mascot.PRIVACY, R.string.shield_on_title, R.string.shield_on_text)
        else showMascot(Mascot.PRIVACY, R.string.shield_off_title, R.string.shield_off_text)
    }

    private fun showMenu() {
        val d = BottomSheetDialog(this)
        val v = layoutInflater.inflate(R.layout.sheet_menu, null)
        val turbo = v.findViewById<MaterialSwitch>(R.id.switchTurbo).also { it.isChecked = prefs.turbo }
        val shield = v.findViewById<MaterialSwitch>(R.id.switchShield).also { it.isChecked = prefs.shield }

        v.findViewById<View>(R.id.menuNewTab).setOnClickListener { d.dismiss(); newTab(null) }
        v.findViewById<View>(R.id.menuTurbo).setOnClickListener {
            val on = !prefs.turbo
            prefs.turbo = on
            turbo.isChecked = on
            applyPrefsToAll()
            if (on) { d.dismiss(); showMascot(Mascot.TURBO, R.string.turbo_on_title, R.string.turbo_on_text) }
        }
        v.findViewById<View>(R.id.menuShield).setOnClickListener {
            val on = !prefs.shield
            prefs.shield = on
            shield.isChecked = on
            applyPrefsToAll()
            d.dismiss()
            showShieldInfo()
        }
        v.findViewById<View>(R.id.menuClear).setOnClickListener {
            d.dismiss()
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.clear_confirm_title)
                .setMessage(R.string.clear_confirm_text)
                .setPositiveButton(R.string.clear) { _, _ -> clearData() }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
        v.findViewById<View>(R.id.menuAbout).setOnClickListener {
            d.dismiss(); startActivity(Intent(this, AboutActivity::class.java))
        }
        v.findViewById<View>(R.id.menuPolicy).setOnClickListener {
            d.dismiss(); startActivity(Intent(this, PolicyActivity::class.java))
        }
        d.open(v)
    }

    private fun showTabs() {
        val d = BottomSheetDialog(this)
        val v = layoutInflater.inflate(R.layout.sheet_tabs, null)
        val list = v.findViewById<LinearLayout>(R.id.tabList)

        fun fill() {
            list.removeAllViews()
            tabs.forEach { t ->
                val row = layoutInflater.inflate(R.layout.item_tab, list, false)
                row.findViewById<TextView>(R.id.tabTitle).text =
                    t.title.ifBlank { getString(if (t.hasPage) R.string.app_name else R.string.new_tab) }
                row.findViewById<TextView>(R.id.tabUrl).text = if (t.hasPage) display(t) else getString(R.string.home)
                row.isSelected = t === current
                row.setOnClickListener { select(t); d.dismiss() }
                row.findViewById<View>(R.id.tabClose).setOnClickListener { closeTab(t); fill() }
                list.addView(row)
            }
        }
        v.findViewById<View>(R.id.btnNewTab).setOnClickListener { d.dismiss(); newTab(null) }
        fill()
        d.open(v)
    }
}
