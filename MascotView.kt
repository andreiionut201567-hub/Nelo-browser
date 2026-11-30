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

private val BG_SET = Color.parseColor("#F6FAFC")   // clipurile cu mascota (setări)
private val BG_ICON = Color.parseColor("#EEF4F8")  // clipurile cu iconițe

enum class Mascot(val res: Int, val bg: Int = Color.WHITE) {
    WELCOME(R.raw.nelo_welcome),
    SEARCHING(R.raw.nelo_searching),
    TURBO(R.raw.nelo_turbo),
    PRIVACY(R.raw.nelo_privacy),
    OFFLINE(R.raw.nelo_offline),
    IDLE(R.raw.nelo_idle),
    SETTINGS(R.raw.nelo_set_settings, BG_SET),
    LANGUAGE(R.raw.nelo_set_language, BG_SET),
    SEARCH(R.raw.nelo_set_search, BG_SET),
    SECURITY(R.raw.nelo_set_security, BG_SET),
    ADBLOCK(R.raw.nelo_set_adblock, BG_SET),
    KID(R.raw.nelo_set_kid, BG_SET),
    ADULT(R.raw.nelo_set_adult, BG_SET),
    FONT(R.raw.nelo_ic_font, BG_ICON),
    INCOGNITO(R.raw.nelo_ic_incognito, BG_ICON),
    LOCK(R.raw.nelo_ic_lock, BG_ICON),
    RISK(R.raw.nelo_ic_risk, BG_ICON),
    MALWARE(R.raw.nelo_ic_malware, BG_ICON),
    GROUPS(R.raw.nelo_ic_groups, BG_ICON),
    DOWNLOAD(R.raw.nelo_ic_download, BG_ICON),
    TRANSLATE(R.raw.nelo_ic_translate, BG_ICON),
    POSITION(R.raw.nelo_ic_position, BG_ICON),
    ONB_WELCOME(R.raw.nelo_onb_welcome, BG_SET),
    ONB_HI(R.raw.nelo_onb_hi, BG_SET),
    ONB_FAST(R.raw.nelo_onb_fast, BG_SET),
    ONB_DOWNLOADS(R.raw.nelo_onb_downloads, BG_SET),
    ONB_DONE(R.raw.nelo_onb_done, BG_SET)
}

/**
 * Redă animațiile mascotei, în buclă. În tema întunecată se folosesc variantele „_dark”,
 * care au fundalul paginii întunecate, deci nu apare nimic alb.
 * Colțurile clipurilor cu fundal colorat sunt mascate cu culoarea paginii.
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
        cover.setBackgroundColor(ContextCompat.getColor(context, R.color.bg))
    }

    private val isNight: Boolean
        get() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun resId(m: Mascot): Int {
        if (!isNight) return m.res
        val name = resources.getResourceEntryName(m.res)
        val dark = resources.getIdentifier("${name}_dark", "raw", context.packageName)
        return if (dark != 0) dark else m.res
    }

    fun play(m: Mascot) {
        if (m == current) return
        current = m
        val tile = if (isNight) ContextCompat.getColor(context, R.color.bg) else m.bg
        setBackgroundColor(tile)
        cover.animate().cancel()
        cover.alpha = 1f
        cover.setBackgroundColor(tile)
        cover.visibility = View.VISIBLE
        video.setOnPreparedListener { mp -> mp.isLooping = true }
        video.setOnInfoListener { _, what, _ ->
            if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                cover.animate().alpha(0f).setDuration(280).withEndAction { cover.visibility = View.GONE }.start()
                true
            } else false
        }
        video.setVideoURI(Uri.parse("android.resource://${context.packageName}/${resId(m)}"))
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
