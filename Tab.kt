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
}

class Group(val id: Int, var name: String, val color: Int)
