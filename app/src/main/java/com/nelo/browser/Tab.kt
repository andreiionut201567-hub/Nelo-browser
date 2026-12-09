package com.nelo.browser

import android.webkit.WebView

/** O filă = un WebView + starea lui. */
class Tab(val web: WebView, val incognito: Boolean) {
    var title = ""
    var url = ""
    var hasPage = false          // false = se vede ecranul de start
    var loading = false
    var painted = false          // pagina a afișat deja conținut
    var progress = 0
    var error: String? = null
    var offline = false
    var upgraded: String? = null // adresa http originală, dacă am forțat HTTPS
    var clearHistoryOnBlank = false
    var group = -1               // id grup, -1 = fără grup
    var locked = false           // blocată cu amprentă / parola dispozitivului
    var unlocked = false         // deblocată în sesiunea curentă
    var desktop = false
    var pending: String? = null  // adresă de încărcat la prima afișare (file restaurate)
    var translatedFrom: String? = null
    var mobileUa = ""
    var lastActive = 0L          // ultima dată când fila a fost afișată (pentru hibernare)
    @Volatile var blocked = 0    // reclame / urmăritoare blocate pe pagina curentă
    var themeColor = 0           // culoarea paginii (meta theme-color), 0 = necunoscută
}

class Group(val id: Int, var name: String, val color: Int)
