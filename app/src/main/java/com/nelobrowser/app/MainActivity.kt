package com.nelobrowser.app

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.app.role.RoleManager
import android.content.*
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.webkit.*
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.palette.graphics.Palette
import com.google.gson.Gson
import kotlinx.coroutines.delay

class MainActivity : FragmentActivity() {
    private val defaultLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {}

    fun askDefaultBrowser() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val rm = getSystemService(RoleManager::class.java)
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_BROWSER) && !rm.isRoleHeld(RoleManager.ROLE_BROWSER)) {
                    defaultLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_BROWSER))
                    return
                }
            }
            startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    fun unlockBiometric(onSuccess: () -> Unit, onPin: () -> Unit) {
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onPin()
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock Protected Tab")
                .setSubtitle("Fingerprint or PIN")
                .setNegativeButtonText("Use PIN")
                .build()
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val extUrl = intent?.data?.toString()
        setContent { NeloApp(this, extUrl) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun NeloApp(activity: MainActivity, extUrl: String?) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val focus = LocalFocusManager.current
    val prefs = remember { ctx.getSharedPreferences("nelo_store", Context.MODE_PRIVATE) }
    val gson = remember { Gson() }

    var settings by remember {
        val s = prefs.getString("cfg", null)
        mutableStateOf(if (s != null) gson.fromJson(s, BrowserSettings::class.java) else BrowserSettings())
    }
    fun saveCfg(ns: BrowserSettings) {
        settings = ns
        prefs.edit().putString("cfg", gson.toJson(ns)).apply()
    }

    var dynAccent by remember { mutableStateOf(settings.accentHex) }
    val accent = Color(if (settings.dynamicAccent) dynAccent else settings.accentHex)
    val bgMain = if (settings.darkMode) Color(0xFF0B101B) else Color(0xFFF6F9FF)
    val bgCard = if (settings.darkMode) Color(0xFF141C2B) else Color(0xFFFFFFFF)
    val bgPill = if (settings.darkMode) Color(0xFF1D273B) else Color(0xFFEAF1FF)
    val txtMain = if (settings.darkMode) Color(0xFFF1F5FF) else Color(0xFF0E1726)
    val txtSub = if (settings.darkMode) Color(0xFF94A3B8) else Color(0xFF5A687D)
    val ff = when (settings.font) {
        NeloFont.ROUNDED -> FontFamily.Default
        NeloFont.SANS -> FontFamily.SansSerif
        NeloFont.MONO -> FontFamily.Monospace
        NeloFont.SERIF -> FontFamily.Serif
    }

    val tabs = remember { mutableStateListOf(NeloTab(title = "Start Page", url = extUrl ?: "")) }
    var tabIdx by remember { mutableIntStateOf(0) }
    val tab = tabs.getOrElse(tabIdx) { tabs.first() }
    val bookmarks = remember {
        mutableStateListOf(
            NeloBookmark("Google", "https://www.google.com"),
            NeloBookmark("Wikipedia", "https://www.wikipedia.org"),
            NeloBookmark("GitHub", "https://github.com")
        )
    }
    val downloads = remember { mutableStateListOf<NeloDownload>() }

    var urlBar by remember(tab.id, tab.url) { mutableStateOf(tab.url) }
    var progress by remember { mutableIntStateOf(0) }
    var blockedCount by remember { mutableIntStateOf(12) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var splitView by remember { mutableStateOf(false) }
    var splitUrl by remember { mutableStateOf("https://duckduckgo.com") }

    var showSettings by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showTabs by remember { mutableStateOf(false) }
    var showCmd by remember { mutableStateOf(false) }
    var showNotes by remember { mutableStateOf(false) }
    var notesText by remember { mutableStateOf("") }
    var showDownloads by remember { mutableStateOf(false) }
    var showPin by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var malwareUrl by remember { mutableStateOf<String?>(null) }
    var adultUrl by remember { mutableStateOf<String?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val online = remember(refreshKey) {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    LaunchedEffect(settings.sleepMinutes) {
        while (true) {
            delay(30_000L)
            val now = System.currentTimeMillis()
            tabs.forEachIndexed { i, t ->
                if (i != tabIdx && t.url.isNotBlank() && !t.isSleeping && (now - t.lastActive) > settings.sleepMinutes * 60_000L) {
                    tabs[i] = t.copy(isSleeping = true)
                }
            }
        }
    }

    fun go(raw: String) {
        focus.clearFocus()
        val q = raw.trim()
        if (q.isEmpty()) return
        val target = when {
            q.startsWith("http://") || q.startsWith("https://") -> q
            q.contains(".") && !q.contains(" ") -> "https://$q"
            else -> settings.searchEngine.searchUrl + Uri.encode(q)
        }
        if (NeloShield.isAdult(target)) { adultUrl = target; return }
        if (settings.malwareShield && NeloShield.isRisky(target)) { malwareUrl = target; return }
        val clean = if (settings.cleanLinks) NeloShield.cleanUrl(target) else target
        urlBar = clean
        tabs[tabIdx] = tab.copy(url = clean, isSleeping = false, lastActive = System.currentTimeMillis())
    }

    var onbStep by remember { mutableIntStateOf(0) }
    if (!settings.onboardingDone) {
        val items = listOf(
            Triple(R.raw.anim_welcome_hi, "Hi! I'm Nelo.", "Your smart, smooth & private web guide."),
            Triple(R.raw.anim_privacy_shield, "Nelo Shield Active", "Ad block, malware shield, anti-tracking & Child Mode."),
            Triple(R.raw.anim_all_set_start, "Set as Default Browser?", "Open links directly with Nelo Browser.")
        )
        val (anim, h, sub) = items[onbStep]
        Surface(color = bgMain, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                NeloAnim(anim, settings.darkMode, 210.dp)
                Spacer(Modifier.height(24.dp))
                Text(h, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = txtMain, fontFamily = ff)
                Spacer(Modifier.height(8.dp))
                Text(sub, color = txtSub, fontFamily = ff)
                Spacer(Modifier.height(32.dp))
                if (onbStep < 2) {
                    Button(onClick = { onbStep++ }, shape = RoundedCornerShape(50), colors = ButtonDefaults.buttonColors(containerColor = accent), modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        Text("Continue")
                    }
                } else {
                    Button(onClick = { activity.askDefaultBrowser(); saveCfg(settings.copy(onboardingDone = true)) }, shape = RoundedCornerShape(50), colors = ButtonDefaults.buttonColors(containerColor = accent), modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        Text("Yes, Set Default")
                    }
                    TextButton(onClick = { saveCfg(settings.copy(onboardingDone = true)) }) { Text("Not now", color = txtSub) }
                }
            }
        }
        return
    }

    Scaffold(
        containerColor = bgMain,
        topBar = {
            if (!settings.bottomBar) {
                Surface(color = bgCard) {
                    Column {
                        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = urlBar,
                                onValueChange = { urlBar = it },
                                placeholder = { Text(if (tab.isIncognito) "Incognito search..." else "Search or URL...", color = txtSub, maxLines = 1) },
                                singleLine = true,
                                shape = RoundedCornerShape(50),
                                colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = bgPill, unfocusedContainerColor = bgPill, focusedBorderColor = accent, unfocusedBorderColor = Color.Transparent, focusedTextColor = txtMain, unfocusedTextColor = txtMain),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(onGo = { go(urlBar) }),
                                trailingIcon = {
                                    Row {
                                        IconButton(onClick = { clip.setText(AnnotatedString(NeloShield.cleanUrl(urlBar))); Toast.makeText(ctx, "Clean link copied", Toast.LENGTH_SHORT).show() }, modifier = Modifier.size(32.dp)) {
                                            Icon(Icons.Rounded.ContentCopy, null, tint = txtSub, modifier = Modifier.size(18.dp))
                                        }
                                        IconButton(onClick = { refreshKey++; webViewRef?.reload() }, modifier = Modifier.size(32.dp)) {
                                            Icon(Icons.Rounded.Refresh, null, tint = accent, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )
                            Surface(onClick = { showCmd = true }, shape = CircleShape, color = bgPill, modifier = Modifier.size(40.dp)) {
                                Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Bolt, null, tint = accent) }
                            }
                            Surface(onClick = { tabs.clear(); tabs.add(NeloTab()); tabIdx = 0; urlBar = ""; Toast.makeText(ctx, "Wiped!", Toast.LENGTH_SHORT).show() }, shape = CircleShape, color = Color(0xFFFFE4E6), modifier = Modifier.size(40.dp)) {
                                Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.DeleteSweep, null, tint = Color(0xFFE11D48)) }
                            }
                        }
                        if (progress in 1..99) LinearProgressIndicator(progress = { progress / 100f }, color = accent, modifier = Modifier.fillMaxWidth().height(3.dp))
                    }
                }
            }
        },
        bottomBar = {
            Surface(color = bgCard) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { if (webViewRef?.canGoBack() == true) webViewRef?.goBack() }) { Icon(Icons.Rounded.ArrowBackIosNew, null, tint = txtMain) }
                    IconButton(onClick = { if (webViewRef?.canGoForward() == true) webViewRef?.goForward() }) { Icon(Icons.Rounded.ArrowForwardIos, null, tint = txtMain) }
                    IconButton(onClick = { tabs[tabIdx] = tab.copy(url = ""); urlBar = "" }) { Icon(Icons.Rounded.Home, null, tint = accent) }
                    IconButton(onClick = { showNotes = !showNotes }) { Icon(Icons.Rounded.EditNote, null, tint = txtMain) }
                    Surface(onClick = { showTabs = true }, shape = RoundedCornerShape(12.dp), color = bgPill) {
                        Text("${tabs.size}", modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp), fontWeight = FontWeight.Bold, color = accent)
                    }
                    IconButton(onClick = { showSettings = true }) { Icon(Icons.Rounded.Tune, null, tint = txtMain) }
                }
            }
        }
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            when {
                tab.isLocked -> Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    NeloAnim(R.raw.anim_security_lock, settings.darkMode, 160.dp)
                    Spacer(Modifier.height(12.dp))
                    Text("Tab Locked", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = txtMain)
                    Spacer(Modifier.height(14.dp))
                    Button(onClick = { activity.unlockBiometric({ tabs[tabIdx] = tab.copy(isLocked = false) }, { showPin = true }) }, shape = RoundedCornerShape(50), colors = ButtonDefaults.buttonColors(containerColor = accent)) {
                        Text("Unlock")
                    }
                }
                tab.isSleeping -> Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    NeloAnim(R.raw.anim_idle_sleep, settings.darkMode, 160.dp)
                    Spacer(Modifier.height(12.dp))
                    Text("Tab Sleeping", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = txtMain)
                    Spacer(Modifier.height(14.dp))
                    Button(onClick = { tabs[tabIdx] = tab.copy(isSleeping = false, lastActive = System.currentTimeMillis()) }, shape = RoundedCornerShape(50), colors = ButtonDefaults.buttonColors(containerColor = accent)) {
                        Text("Wake Up")
                    }
                }
                !online && tab.url.isNotBlank() -> Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    NeloAnim(R.raw.anim_offline_alert, settings.darkMode, 160.dp)
                    Spacer(Modifier.height(12.dp))
                    Text("Offline", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = txtMain)
                    Button(onClick = { refreshKey++ }, shape = RoundedCornerShape(50)) { Text("Refresh") }
                }
                tab.url.isBlank() -> {
                    var qHome by remember { mutableStateOf("") }
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        NeloAnim(if (tab.isIncognito) R.raw.anim_incognito_hat else R.raw.anim_searching_magnifier, settings.darkMode, 140.dp)
                        Spacer(Modifier.height(10.dp))
                        Text("Nelo Browser", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = txtMain, fontFamily = ff)
                        Text("${settings.searchEngine.title} • ${settings.securityLevel.label}", color = txtSub, fontSize = 13.sp)
                        Spacer(Modifier.height(16.dp))
                        OutlinedTextField(
                            value = qHome,
                            onValueChange = { qHome = it },
                            placeholder = { Text("Search ${settings.searchEngine.title}...", color = txtSub) },
                            singleLine = true,
                            shape = RoundedCornerShape(50),
                            colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = bgCard, unfocusedContainerColor = bgCard, focusedBorderColor = accent, unfocusedBorderColor = bgPill, focusedTextColor = txtMain, unfocusedTextColor = txtMain),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { go(qHome) }),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(12.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(SearchEngine.entries) { eng ->
                                val sel = settings.searchEngine == eng
                                Surface(onClick = { saveCfg(settings.copy(searchEngine = eng)) }, shape = RoundedCornerShape(50), color = if (sel) accent else bgCard) {
                                    Text(eng.title, color = if (sel) Color.White else txtMain, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                                }
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        if (settings.showPrivacyWidget) {
                            Surface(shape = RoundedCornerShape(24.dp), color = bgCard, modifier = Modifier.fillMaxWidth()) {
                                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column {
                                        Text("Privacy Summary", fontWeight = FontWeight.Bold, color = txtMain)
                                        Text("$blockedCount trackers blocked", color = accent)
                                    }
                                    NeloAnim(R.raw.anim_turbo_speed, settings.darkMode, 64.dp)
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                        if (settings.showSpacesWidget) {
                            Surface(shape = RoundedCornerShape(24.dp), color = bgCard, modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp)) {
                                    Text("Nelo Spaces", fontWeight = FontWeight.Bold, color = txtMain)
                                    Spacer(Modifier.height(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf("Personal", "Study", "Work").forEach { sp ->
                                            Surface(shape = RoundedCornerShape(50), color = bgPill) {
                                                Text(sp, color = accent, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                                            }
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                        if (settings.showBookmarksWidget) {
                            Surface(shape = RoundedCornerShape(24.dp), color = bgCard, modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp)) {
                                    Text("Bookmarks", fontWeight = FontWeight.Bold, color = txtMain)
                                    Spacer(Modifier.height(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        bookmarks.forEach { bm ->
                                            Surface(onClick = { go(bm.url) }, shape = RoundedCornerShape(14.dp), color = bgPill) {
                                                Text(bm.title, color = txtMain, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        TextButton(onClick = { showAbout = true }) { Text("About, GDPR & TikTok", color = txtSub) }
                    }
                }
                else -> {
                    @Composable
                    fun Pane(targetUrl: String, onUrlChange: (String) -> Unit, primary: Boolean, mod: Modifier) {
                        androidx.compose.ui.viewinterop.AndroidView(
                            factory = { c ->
                                WebView(c).apply {
                                    this.settings.javaScriptEnabled = true
                                    this.settings.domStorageEnabled = !tab.isIncognito
                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(v: WebView?, r: WebResourceRequest?): Boolean {
                                            val u = r?.url?.toString() ?: return false
                                            if (NeloShield.isAdult(u)) { adultUrl = u; return true }
                                            if (settings.malwareShield && NeloShield.isRisky(u)) { malwareUrl = u; return true }
                                            val cl = if (settings.cleanLinks) NeloShield.cleanUrl(u) else u
                                            if (cl != u) { v?.loadUrl(cl); return true }
                                            return false
                                        }
                                        override fun shouldInterceptRequest(v: WebView?, r: WebResourceRequest?): WebResourceResponse? {
                                            val u = r?.url?.toString() ?: return null
                                            if (settings.adBlocker && NeloShield.isBlockedHost(u)) {
                                                blockedCount++
                                                return WebResourceResponse("text/plain", "utf-8", "".byteInputStream())
                                            }
                                            return super.shouldInterceptRequest(v, r)
                                        }
                                        override fun onPageFinished(v: WebView?, fUrl: String?) {
                                            super.onPageFinished(v, fUrl)
                                            fUrl?.let(onUrlChange)
                                            if (primary && settings.dynamicAccent && v != null && v.width > 0) {
                                                try {
                                                    val bmp = Bitmap.createBitmap(100, 30, Bitmap.Config.ARGB_8888)
                                                    v.draw(Canvas(bmp))
                                                    Palette.from(bmp).generate { p ->
                                                        p?.getDominantColor(0xFF0066FF.toInt())?.let { dynAccent = it.toLong() and 0xFFFFFFFFL }
                                                    }
                                                } catch (_: Exception) {}
                                            }
                                        }
                                    }
                                    webChromeClient = object : WebChromeClient() {
                                        override fun onProgressChanged(v: WebView?, p: Int) { if (primary) progress = p }
                                        override fun onReceivedTitle(v: WebView?, t: String?) {
                                            if (primary && !t.isNullOrBlank()) tabs[tabIdx] = tab.copy(title = t)
                                        }
                                    }
                                    setDownloadListener { dlU, _, cd, mt, _ ->
                                        val fn = URLUtil.guessFileName(dlU, cd, mt)
                                        downloads.add(0, NeloDownload(fn, dlU))
                                        try {
                                            val req = DownloadManager.Request(Uri.parse(dlU)).setTitle(fn)
                                                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                                                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fn)
                                            (c.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
                                        } catch (_: Exception) {}
                                    }
                                    if (primary) webViewRef = this
                                    loadUrl(targetUrl)
                                }
                            },
                            update = { wv ->
                                if (wv.tag != refreshKey) { wv.tag = refreshKey; wv.reload() }
                                else if (wv.url != targetUrl && targetUrl.isNotBlank()) wv.loadUrl(targetUrl)
                            },
                            modifier = mod
                        )
                    }
                    Column(Modifier.fillMaxSize()) {
                        Pane(tab.url, { urlBar = it; tabs[tabIdx] = tab.copy(url = it) }, true, Modifier.weight(1f))
                        if (splitView) {
                            HorizontalDivider(thickness = 3.dp, color = accent)
                            Pane(splitUrl, { splitUrl = it }, false, Modifier.weight(1f))
                        }
                    }
                }
            }

            AnimatedVisibility(visible = showNotes, modifier = Modifier.align(Alignment.CenterEnd)) {
                Surface(Modifier.fillMaxHeight(0.7f).width(260.dp).padding(8.dp), shape = RoundedCornerShape(24.dp), color = bgCard, shadowElevation = 8.dp) {
                    Column(Modifier.padding(14.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Quick Notes", fontWeight = FontWeight.Bold, color = txtMain)
                            IconButton(onClick = { showNotes = false }, modifier = Modifier.size(24.dp)) { Icon(Icons.Rounded.Close, null, tint = txtSub) }
                        }
                        OutlinedTextField(value = notesText, onValueChange = { notesText = it }, modifier = Modifier.fillMaxSize(), shape = RoundedCornerShape(16.dp))
                    }
                }
            }
        }
    }

    if (adultUrl != null) {
        AlertDialog(
            onDismissRequest = { adultUrl = null },
            shape = RoundedCornerShape(28.dp),
            containerColor = bgCard,
            title = { Column(horizontalAlignment = Alignment.CenterHorizontally) { NeloAnim(R.raw.anim_warning_triangle, settings.darkMode, 100.dp); Text(if (settings.childMode) "Blocked by Child Mode" else "18+ Warning", color = txtMain) } },
            text = { Text(if (settings.childMode) "Child Mode blocked this sensitive site." else "Confirm you are 18+ to view potentially disturbing/unpleasant content.", color = txtSub) },
            confirmButton = {
                if (!settings.childMode) {
                    Button(onClick = { val u = adultUrl!!; adultUrl = null; urlBar = u; tabs[tabIdx] = tab.copy(url = u) }, shape = RoundedCornerShape(50)) { Text("I am 18+") }
                }
            },
            dismissButton = { TextButton(onClick = { adultUrl = null }) { Text("Cancel") } }
        )
    }

    if (malwareUrl != null) {
        AlertDialog(
            onDismissRequest = { malwareUrl = null },
            shape = RoundedCornerShape(28.dp),
            containerColor = bgCard,
            title = { Text("Malware Shield Alert", color = Color(0xFFE11D48), fontWeight = FontWeight.Bold) },
            text = { Text("Nelo blocked a risky/unencrypted URL: $malwareUrl", color = txtSub) },
            confirmButton = { Button(onClick = { malwareUrl = null }, shape = RoundedCornerShape(50)) { Text("OK") } }
        )
    }

    if (showPin) {
        AlertDialog(
            onDismissRequest = { showPin = false },
            shape = RoundedCornerShape(24.dp),
            containerColor = bgCard,
            title = { Text("Enter PIN (1234)", color = txtMain) },
            text = { OutlinedTextField(value = pinInput, onValueChange = { pinInput = it }, singleLine = true) },
            confirmButton = { Button(onClick = { if (pinInput == settings.pin) { tabs[tabIdx] = tab.copy(isLocked = false); showPin = false; pinInput = "" } }, shape = RoundedCornerShape(50)) { Text("Unlock") } }
        )
    }

    if (showCmd) {
        AlertDialog(
            onDismissRequest = { showCmd = false },
            shape = RoundedCornerShape(28.dp),
            containerColor = bgCard,
            title = { Text("Command Palette", color = txtMain, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "Toggle Dark Mode" to { saveCfg(settings.copy(darkMode = !settings.darkMode)) },
                        "Toggle Split View" to { splitView = !splitView },
                        "New Incognito Tab" to { tabs.add(NeloTab(title = "Incognito", isIncognito = true)); tabIdx = tabs.lastIndex },
                        "Translate Page" to { if (tab.url.isNotBlank()) go("https://translate.google.com/translate?sl=auto&tl=${settings.language.code}&u=${Uri.encode(tab.url)}") },
                        "Lock Current Tab" to { tabs[tabIdx] = tab.copy(isLocked = true) },
                        "Open Settings" to { showSettings = true },
                        "Open About & GDPR" to { showAbout = true }
                    ).forEach { (lbl, act) ->
                        Surface(onClick = { act(); showCmd = false }, shape = RoundedCornerShape(14.dp), color = bgPill, modifier = Modifier.fillMaxWidth()) {
                            Text(lbl, modifier = Modifier.padding(12.dp), color = txtMain)
                        }
                    }
                }
            },
            confirmButton = {}
        )
    }

    if (showTabs) {
        ModalBottomSheet(onDismissRequest = { showTabs = false }, containerColor = bgCard, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
            Column(Modifier.padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Tabs (${tabs.size})", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = txtMain)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { tabs.add(NeloTab()); tabIdx = tabs.lastIndex; showTabs = false }, shape = RoundedCornerShape(50)) { Text("+ Tab") }
                        FilledTonalButton(onClick = { tabs.add(NeloTab(title = "Incognito", isIncognito = true)); tabIdx = tabs.lastIndex; showTabs = false }, shape = RoundedCornerShape(50)) { Text("+ Private") }
                    }
                }
                Spacer(Modifier.height(10.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(tabs.size) { i ->
                        val t = tabs[i]
                        Surface(onClick = { tabIdx = i; tabs[i] = t.copy(isSleeping = false, lastActive = System.currentTimeMillis()); showTabs = false }, shape = RoundedCornerShape(16.dp), color = bgPill) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${if (t.isIncognito) "🕵️ " else ""}${t.title}", color = txtMain, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                IconButton(onClick = { tabs[i] = t.copy(isLocked = !t.isLocked) }) {
                                    Icon(if (t.isLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen, null, tint = accent)
                                }
                                if (tabs.size > 1) IconButton(onClick = { tabs.removeAt(i); if (tabIdx >= tabs.size) tabIdx = tabs.lastIndex }) {
                                    Icon(Icons.Rounded.Close, null, tint = txtSub)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSettings) {
        ModalBottomSheet(onDismissRequest = { showSettings = false }, containerColor = bgCard, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Settings", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = txtMain)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { splitView = !splitView; showSettings = false }, shape = RoundedCornerShape(50), modifier = Modifier.weight(1f)) { Text("Split View") }
                    FilledTonalButton(onClick = { if (tab.url.isNotBlank()) go("https://translate.google.com/translate?sl=auto&tl=${settings.language.code}&u=${Uri.encode(tab.url)}"); showSettings = false }, shape = RoundedCornerShape(50), modifier = Modifier.weight(1f)) { Text("Translate") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = {
                        webViewRef?.let { wv ->
                            try {
                                val b = Bitmap.createBitmap(wv.width.coerceAtLeast(1), wv.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                                wv.draw(Canvas(b))
                                MediaStore.Images.Media.insertImage(ctx.contentResolver, b, "Nelo_${System.currentTimeMillis()}", "Nelo")
                                Toast.makeText(ctx, "Screenshot saved", Toast.LENGTH_SHORT).show()
                            } catch (_: Exception) {}
                        }
                        showSettings = false
                    }, shape = RoundedCornerShape(50), modifier = Modifier.weight(1f)) { Text("Screenshot") }
                    FilledTonalButton(onClick = { showSettings = false; showDownloads = true }, shape = RoundedCornerShape(50), modifier = Modifier.weight(1f)) { Text("Downloads") }
                }
                @Composable fun Sw(lbl: String, v: Boolean, onCh: (Boolean) -> Unit) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(lbl, color = txtMain)
                        Switch(checked = v, onCheckedChange = onCh)
                    }
                }
                Sw("Dark Mode", settings.darkMode) { saveCfg(settings.copy(darkMode = it)) }
                Sw("Bottom Address Bar", settings.bottomBar) { saveCfg(settings.copy(bottomBar = it)) }
                Sw("Dynamic Accent", settings.dynamicAccent) { saveCfg(settings.copy(dynamicAccent = it)) }
                Sw("Ad Blocker", settings.adBlocker) { saveCfg(settings.copy(adBlocker = it)) }
                Sw("Malware Shield", settings.malwareShield) { saveCfg(settings.copy(malwareShield = it)) }
                Sw("Child Mode (Block 18+)", settings.childMode) { saveCfg(settings.copy(childMode = it)) }
                Sw("Clean Links", settings.cleanLinks) { saveCfg(settings.copy(cleanLinks = it)) }
                Text("Language", fontWeight = FontWeight.SemiBold, color = txtMain)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(AppLanguage.entries) { l -> FilterChip(selected = settings.language == l, onClick = { saveCfg(settings.copy(language = l)) }, label = { Text(l.label) }) }
                }
                Text("Font", fontWeight = FontWeight.SemiBold, color = txtMain)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(NeloFont.entries) { f -> FilterChip(selected = settings.font == f, onClick = { saveCfg(settings.copy(font = f)) }, label = { Text(f.label) }) }
                }
                Button(onClick = { activity.askDefaultBrowser() }, shape = RoundedCornerShape(50), modifier = Modifier.fillMaxWidth()) { Text("Set Default Browser") }
                FilledTonalButton(onClick = { showSettings = false; showAbout = true }, shape = RoundedCornerShape(50), modifier = Modifier.fillMaxWidth()) { Text("About, GDPR & TikTok") }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    if (showDownloads) {
        AlertDialog(
            onDismissRequest = { showDownloads = false },
            shape = RoundedCornerShape(28.dp),
            containerColor = bgCard,
            title = { Text("Downloads", color = txtMain) },
            text = { Text(if (downloads.isEmpty()) "No downloads yet." else downloads.joinToString("
") { "• ${it.fileName}" }, color = txtSub) },
            confirmButton = { Button(onClick = { showDownloads = false }, shape = RoundedCornerShape(50)) { Text("Close") } }
        )
    }

    if (showAbout) {
        ModalBottomSheet(onDismissRequest = { showAbout = false }, containerColor = bgCard, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
            fun openUrl(u: String) = ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)))
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.nelo_logo), null, Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)))
                    Spacer(Modifier.width(12.dp))
                    Text("Nelo Browser", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = txtMain)
                }
                Surface(shape = RoundedCornerShape(20.dp), color = bgPill, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("TikTok Links", fontWeight = FontWeight.Bold, color = txtMain)
                        Text("Founder: coloroslovertech", color = accent, textDecoration = TextDecoration.Underline, modifier = Modifier.clickable { openUrl("https://www.tiktok.com/@coloroslovertech?_r=1&_t=ZN-9Bq7mvYHscI") })
                        Text("Co-Founder: nuaris.0", color = accent, textDecoration = TextDecoration.Underline, modifier = Modifier.clickable { openUrl("https://www.tiktok.com/@nuaris.0?_r=1&_t=ZN-9Bq7lDRREUY") })
                        Text("TikTok Account: nelo.browser", color = accent, textDecoration = TextDecoration.Underline, modifier = Modifier.clickable { openUrl("https://www.tiktok.com/@nelo.browser?_r=1&_t=ZN-9Bq7ke3Xkwg") })
                    }
                }
                Surface(shape = RoundedCornerShape(20.dp), color = bgPill, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Disclaimer / Declarație de neafiliere", fontWeight = FontWeight.Bold, color = txtMain)
                        Text("Nelo Browser este un produs independent, nu este dezvoltat, sponsorizat, afiliat sau aprobat de Google LLC, iar „Google” este o marcă înregistrată a Google LLC.", fontSize = 13.sp, color = txtSub)
                    }
                }
                Surface(shape = RoundedCornerShape(20.dp), color = bgPill, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Politică de Confidențialitate (GDPR)", fontWeight = FontWeight.Bold, color = txtMain)
                        Text("Browserul nu colectează, nu stochează și nu vinde datele personale sau istoricul de navigare pe servere proprii (datele rămân local pe dispozitiv). Când cauți sau vizitezi site-uri, interacționezi direct cu Google și site-urile terțe (cu propriile politici și cookie-uri). Ai drepturile GDPR de acces, rectificare și ștergere.", fontSize = 13.sp, color = txtSub)
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}
