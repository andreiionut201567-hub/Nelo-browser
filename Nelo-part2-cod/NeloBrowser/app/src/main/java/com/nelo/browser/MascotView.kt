package com.nelo.browser

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.media.MediaPlayer
import android.net.Uri
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import android.widget.VideoView
import androidx.core.content.ContextCompat

private val CLIP_BG = Color.parseColor("#F6FAFC")   // fundalul clipurilor cu mascota (setări)
private val ICON_BG = Color.parseColor("#EEF4F8")   // fundalul clipurilor cu iconițe
private val ONB_BG = Color.parseColor("#F6F9FB")    // fundalul slide-urilor de onboarding

/** clip = numele fișierului din res/raw. Varianta întunecată are sufixul _d. */
enum class Mascot(val clip: String, val light: Int = Color.WHITE) {
    WELCOME("nelo_welcome"),
    SEARCHING("nelo_searching"),
    TURBO("nelo_turbo"),
    PRIVACY("nelo_privacy"),
    OFFLINE("nelo_offline"),
    IDLE("nelo_idle"),
    SETTINGS("nelo_set_settings", CLIP_BG),
    LANGUAGE("nelo_set_language", CLIP_BG),
    SEARCH("nelo_set_search", CLIP_BG),
    SECURITY("nelo_set_security", CLIP_BG),
    ADBLOCK("nelo_set_adblock", CLIP_BG),
    KID("nelo_set_kid", CLIP_BG),
    ADULT("nelo_set_adult", CLIP_BG),
    FONT("nelo_ic_font", ICON_BG),
    INCOGNITO("nelo_ic_incognito", ICON_BG),
    LOCK("nelo_ic_lock", ICON_BG),
    RISK("nelo_ic_risk", ICON_BG),
    MALWARE("nelo_ic_malware", ICON_BG),
    GROUPS("nelo_ic_groups", ICON_BG),
    DOWNLOAD("nelo_ic_download", ICON_BG),
    TRANSLATE("nelo_ic_translate", ICON_BG),
    POSITION("nelo_ic_position", ICON_BG),
    ONB1("nelo_onb1", ONB_BG),
    ONB2("nelo_onb2", ONB_BG),
    ONB3("nelo_onb3", ONB_BG),
    ONB4("nelo_onb4", ONB_BG),
    ONB5("nelo_onb5", ONB_BG)
}

/**
 * Redă animațiile mascotei, în buclă. În modul întunecat se folosesc variantele _d,
 * iar fundalul clipului devine culoarea paginii, deci nu se mai vede niciun pătrat alb.
 */
class MascotView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    FrameLayout(context, attrs) {

    private class Mask(context: Context) : View(context) {
        var radius = 0f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(context, R.color.bg) }
        private val path = Path()
        override fun onDraw(canvas: Canvas) {
            path.reset()
            path.fillType = Path.FillType.INVERSE_EVEN_ODD
            path.addRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), radius, radius, Path.Direction.CW)
            canvas.drawPath(path, paint)
        }
    }

    private val video = VideoView(context)
    private val cover = View(context)
    private val mask = Mask(context)
    private var current: Mascot? = null

    var tileRadius: Float = 0f
        set(v) { field = v; mask.radius = v; mask.invalidate() }

    init {
        attrs?.let {
            val a = context.obtainStyledAttributes(it, R.styleable.MascotView)
            tileRadius = a.getDimension(R.styleable.MascotView_mascotRadius, 0f)
            a.recycle()
        }
        addView(video, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(cover, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(mask, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        cover.setBackgroundColor(Color.WHITE)
    }

    private fun isNight(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun clipRes(m: Mascot): Int {
        val pkg = context.packageName
        if (isNight()) {
            val dark = resources.getIdentifier(m.clip + "_d", "raw", pkg)
            if (dark != 0) return dark
        }
        return resources.getIdentifier(m.clip, "raw", pkg)
    }

    fun play(m: Mascot) {
        if (m == current) return
        current = m
        val night = isNight()
        val bg = if (night) ContextCompat.getColor(context, R.color.bg) else m.light
        setBackgroundColor(bg)
        cover.animate().cancel()
        cover.alpha = 1f
        cover.setBackgroundColor(bg)
        cover.visibility = View.VISIBLE
        mask.visibility = if (!night && m.light != Color.WHITE && tileRadius > 0f) View.VISIBLE else View.GONE
        video.setOnPreparedListener { mp -> mp.isLooping = true }
        video.setOnInfoListener { _, what, _ ->
            if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                // Fade-out fin al fundalului, ca trecerea să nu fie bruscă.
                cover.animate().alpha(0f).setDuration(220).withEndAction {
                    cover.visibility = View.GONE
                    cover.alpha = 1f
                }.start()
                true
            } else false
        }
        val res = clipRes(m)
        if (res == 0) return
        video.setVideoURI(Uri.parse("android.resource://${context.packageName}/$res"))
        video.start()
    }

    /** Repornește animația (după ce ecranul a fost oprit). */
    fun replay(m: Mascot) {
        current = null
        play(m)
    }

    fun stop() {
        video.stopPlayback()
        current = null
        cover.animate().cancel()
        cover.alpha = 1f
        cover.visibility = View.VISIBLE
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }
}
