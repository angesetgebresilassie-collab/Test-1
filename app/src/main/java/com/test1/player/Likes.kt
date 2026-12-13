package com.test1.player

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Songs the user liked, kept in SharedPreferences. A song is identified by its normalised
 * artist + title (the same key the new-releases feed uses), so the same song counts as liked
 * whether it is a local file, a stream, or a card on the feed.
 */
object LikedSongs {
    private val _keys = MutableStateFlow<Set<String>>(emptySet())
    val keys: StateFlow<Set<String>> = _keys.asStateFlow()
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("liked_songs", Context.MODE_PRIVATE)
        prefs = p
        _keys.value = p.getStringSet("keys", emptySet()).orEmpty().toSet()
    }

    fun keyOf(song: Song): String = PlaylistFeed.feedKey(song.artist, song.title)

    fun toggle(song: Song) {
        val key = keyOf(song)
        val next = _keys.value.let { if (key in it) it - key else it + key }
        _keys.value = next
        prefs?.edit()?.putStringSet("keys", next)?.apply()
    }
}

private val LikeRed = Color(0xFFFF4D6D)
private val LikeAccent = Color(0xFFFFB3C1)

/**
 * Heart button with the like animation: the heart pops with a springy overshoot, a ring expands
 * from it and eight dots burst outward and fade. Unliking gives a small dip-and-settle. Nothing
 * animates on first composition, so scrolling a list never replays it.
 */
@Composable
fun LikeButton(
    song: Song,
    modifier: Modifier = Modifier,
    iconSize: Dp = 24.dp,
    idleTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val context = LocalContext.current
    remember(context) { LikedSongs.init(context) }
    val keys by LikedSongs.keys.collectAsState()
    val key = remember(song.artist, song.title) { LikedSongs.keyOf(song) }
    val liked = key in keys

    val haptic = LocalHapticFeedback.current
    val scale = remember { Animatable(1f) }
    val burst = remember { Animatable(0f) }
    var initial by remember { mutableStateOf(true) }

    LaunchedEffect(liked) {
        if (initial) {
            initial = false
            return@LaunchedEffect
        }
        if (liked) {
            launch {
                scale.snapTo(0.55f)
                scale.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 380f))
            }
            burst.snapTo(0f)
            burst.animateTo(1f, tween(600, easing = FastOutSlowInEasing))
            burst.snapTo(0f)
        } else {
            scale.snapTo(0.8f)
            scale.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 500f))
        }
    }

    Box(
        modifier
            .size(iconSize + 16.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                if (key !in keys) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                LikedSongs.toggle(song)
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.matchParentSize()) {
            val p = burst.value
            if (p <= 0f || p >= 1f) return@Canvas
            val c = center
            val base = iconSize.toPx() * 0.45f
            val reach = iconSize.toPx() * 0.55f
            val fade = 1f - p
            drawCircle(
                color = LikeRed.copy(alpha = fade * 0.6f),
                radius = base + reach * p,
                center = c,
                style = Stroke(width = 2.dp.toPx() * fade),
            )
            for (i in 0 until 8) {
                val a = ((i * 45f + 22.5f) * PI / 180.0).toFloat()
                val r = base + reach * 1.2f * p
                drawCircle(
                    color = (if (i % 2 == 0) LikeRed else LikeAccent).copy(alpha = fade),
                    radius = 3.dp.toPx() * fade,
                    center = Offset(c.x + cos(a) * r, c.y + sin(a) * r),
                )
            }
        }
        Icon(
            if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
            contentDescription = if (liked) "Unlike" else "Like",
            tint = if (liked) LikeRed else idleTint,
            modifier = Modifier
                .size(iconSize)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                },
        )
    }
}
