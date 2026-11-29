package com.nelo.browser

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import android.widget.VideoView
import androidx.core.content.ContextCompat

enum class Mascot(val res: Int) {
    WELCOME(R.raw.nelo_welcome),
    SEARCHING(R.raw.nelo_searching),
    TURBO(R.raw.nelo_turbo),
    PRIVACY(R.raw.nelo_privacy),
    OFFLINE(R.raw.nelo_offline),
    IDLE(R.raw.nelo_idle)
}

/** Redă animațiile mascotei (în buclă). Un strat alb ascunde cadrul negru de dinaintea primului frame. */
class MascotView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    FrameLayout(context, attrs) {

    private val video = VideoView(context)
    private val cover = View(context)
    private var current: Mascot? = null

    init {
        addView(video, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        cover.setBackgroundColor(ContextCompat.getColor(context, R.color.bg))
        addView(cover, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun play(m: Mascot) {
        if (m == current && video.isPlaying) return
        current = m
        cover.visibility = View.VISIBLE
        video.setOnPreparedListener { mp -> mp.isLooping = true }
        video.setOnInfoListener { _, what, _ ->
            if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                cover.visibility = View.GONE
                true
            } else false
        }
        video.setVideoURI(Uri.parse("android.resource://${context.packageName}/${m.res}"))
        video.start()
    }

    fun stop() {
        video.stopPlayback()
        current = null
        cover.visibility = View.VISIBLE
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }
}
