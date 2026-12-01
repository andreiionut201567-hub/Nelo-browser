package com.nelobrowser.app

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.net.Uri
import android.view.View
import android.widget.VideoView
import androidx.annotation.RawRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

@Composable
fun NeloAnim(
    @RawRes rawResId: Int,
    darkMode: Boolean,
    size: Dp = 150.dp,
    modifier: Modifier = Modifier
) {
    Crossfade(
        targetState = rawResId,
        animationSpec = tween(durationMillis = 450),
        label = "nelo_fade",
        modifier = modifier
    ) { resId ->
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(28.dp))
                .background(if (darkMode) Color(0xFF0E1420) else Color(0xFFF4F8FF))
        ) {
            AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        setOnPreparedListener { mp ->
                            mp.isLooping = true
                            mp.setVolume(0f, 0f)
                            mp.start()
                        }
                        if (darkMode) {
                            val m = ColorMatrix(
                                floatArrayOf(
                                    -0.85f, 0f,     0f,     0f, 235f,
                                    0f,    -0.85f,  0f,     0f, 240f,
                                    0f,     0f,    -0.35f,  0f, 255f,
                                    0f,     0f,     0f,     1f, 0f
                                )
                            )
                            setLayerType(View.LAYER_TYPE_HARDWARE, Paint().apply {
                                colorFilter = ColorMatrixColorFilter(m)
                            })
                        }
                    }
                },
                update = { vv ->
                    if (vv.tag != resId) {
                        vv.tag = resId
                        vv.setVideoURI(Uri.parse("android.resource://${vv.context.packageName}/$resId"))
                        vv.start()
                    }
                },
                modifier = Modifier.size(size)
            )
        }
    }
}
