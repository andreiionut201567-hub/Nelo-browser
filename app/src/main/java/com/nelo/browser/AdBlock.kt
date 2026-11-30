package com.nelo.browser

import java.util.concurrent.atomic.AtomicInteger

/** Blocare pe bază de domenii cunoscute de reclame și urmăritoare. Nu elimină reclamele servite de același domeniu. */
object AdBlock {
    val session = AtomicInteger(0)

    private val hosts: Set<String> = """
        doubleclick.net googlesyndication.com googleadservices.com adservice.google.com google-analytics.com
        googletagservices.com 2mdn.net adnxs.com adsrvr.org advertising.com adform.net adition.com
        amazon-adsystem.com criteo.com criteo.net casalemedia.com contextweb.com openx.net pubmatic.com
        rubiconproject.com smartadserver.com sharethrough.com taboola.com outbrain.com teads.tv yieldmo.com
        media.net mgid.com revcontent.com zedo.com 33across.com bidswitch.net indexww.com lijit.com sovrn.com
        triplelift.com gumgum.com spotx.tv spotxchat.com springserve.com tremorhub.com adcolony.com
        applovin.com inmobi.com chartboost.com vungle.com mopub.com smaato.net moatads.com adsafeprotected.com
        doubleverify.com scorecardresearch.com quantserve.com quantcount.com imrworldwide.com krxd.net
        bluekai.com demdex.net everesttech.net omtrdc.net exelator.com rlcdn.com agkn.com mathtag.com
        serving-sys.com flashtalking.com innovid.com adroll.com perfectaudience.com hotjar.com hotjar.io
        mouseflow.com crazyegg.com fullstory.com mixpanel.com segment.io amplitude.com appsflyer.com
        adjust.com kochava.com singular.net tapjoy.com fyber.com popads.net popcash.net propellerads.com
        adsterra.com exoclick.com juicyads.com trafficjunky.net clickadu.com hilltopads.net adcash.com
        richads.com revenuehits.com an.facebook.com ads-twitter.com analytics.twitter.com
        analytics.tiktok.com ads.tiktok.com ads.pinterest.com ads.linkedin.com px.ads.linkedin.com
        ads.yahoo.com gemini.yahoo.com bat.bing.com clarity.ms
    """.trim().split(Regex("\\s+")).toHashSet()

    fun isBlocked(host: String?): Boolean {
        var h = host?.lowercase() ?: return false
        while (true) {
            if (h in hosts) return true
            val i = h.indexOf('.')
            if (i < 0) return false
            h = h.substring(i + 1)
        }
    }
}
