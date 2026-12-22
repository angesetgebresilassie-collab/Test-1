package com.test1.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------------------------------------
// Small motion helpers shared by the whole UI
// ---------------------------------------------------------------------------------------------

/**
 * Springy press feedback. The scale is read inside graphicsLayer, so animating it only
 * invalidates the layer (no recomposition, no relayout).
 */
internal fun Modifier.pressScale(source: InteractionSource, pressedScale: Float = 0.96f): Modifier = composed {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.5f, stiffness = 600f),
        label = "press_scale",
    )
    Modifier.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** clickable() with the springy press scale. Put clip() before it if the ripple should be rounded. */
@Composable
internal fun Modifier.bouncyClickable(
    pressedScale: Float = 0.97f,
    ripple: Boolean = true,
    onClick: () -> Unit,
): Modifier {
    val source = remember { MutableInteractionSource() }
    return this
        .pressScale(source, pressedScale)
        .clickable(
            interactionSource = source,
            indication = if (ripple) LocalIndication.current else null,
            onClick = onClick,
        )
}

/**
 * Vivid accent colour of the artwork, computed off the main thread. Keeps the previous colour
 * while the next cover is still loading so the UI does not flash back to the default.
 */
@Composable
internal fun rememberArtAccent(art: ImageBitmap?): Color? {
    val accent by produceState<Color?>(initialValue = null, art) {
        if (art == null) {
            delay(400)
            value = null
        } else {
            value = withContext(Dispatchers.Default) { art.accentColor() }
        }
    }
    return accent
}

// ---------------------------------------------------------------------------------------------
// Mini player
// ---------------------------------------------------------------------------------------------

/**
 * Mini player unified with the floating JellyNavBar: frosted artwork-tinted glass with a specular
 * rim, smooth frame-synced capsule progress line, horizontal swipe-to-skip, breathing artwork,
 * morphing play/pause button, and animated text slide when changing songs.
 */
@Composable
internal fun MiniPlayer(song: Song, st: PlayerState, vm: PlayerViewModel, onOpen: () -> Unit) {
    val art = rememberArtwork(song, st.metadata?.artworkUrl, 192)
    val artAccent = rememberArtAccent(art)
    val target = artAccent ?: MaterialTheme.colorScheme.primary
    val accent = animateColorAsState(target, tween(600), label = "mini_accent")
    val onTarget by animateColorAsState(
        if (accent.value.luminance() > 0.52f) Color(0xFF0A0A0F) else Color.White,
        tween(300),
        label = "mini_on_accent",
    )
    val base = Color(0xFF171820)
    val title = st.metadata?.title ?: song.title
    val artist = st.metadata?.artist ?: song.artist

    val progress = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(song.id, st.playing) {
        while (true) {
            val duration = song.durationMs
            progress.floatValue = if (duration > 0) (vm.positionMs().toFloat() / duration).coerceIn(0f, 1f) else 0f
            if (!st.playing) break
            withFrameNanos { }
        }
    }

    val artScale by animateFloatAsState(
        targetValue = if (st.playing) 1f else 0.9f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 300f),
        label = "mini_art_scale",
    )
    val playCorner by animateDpAsState(
        targetValue = if (st.playing) 14.dp else 22.dp,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = 380f),
        label = "mini_play_corner",
    )

    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val swipeX = remember { Animatable(0f) }
    val source = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(26.dp)

    Box(
        Modifier
            .fillMaxWidth()
            .height(70.dp)
            .graphicsLayer {
                translationX = swipeX.value
                rotationZ = (swipeX.value / 140f).coerceIn(-2f, 2f)
            }
            .pointerInput(song.id) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        when {
                            swipeX.value < -120f -> {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                vm.next()
                            }
                            swipeX.value > 120f -> {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                vm.previous()
                            }
                        }
                        scope.launch {
                            swipeX.animateTo(0f, spring(dampingRatio = 0.65f, stiffness = 440f))
                        }
                    },
                    onDragCancel = {
                        scope.launch {
                            swipeX.animateTo(0f, spring(dampingRatio = 0.65f, stiffness = 440f))
                        }
                    },
                ) { _, dragAmount ->
                    scope.launch {
                        swipeX.snapTo((swipeX.value + dragAmount).coerceIn(-180f, 180f))
                    }
                }
            }
            .pressScale(source, 0.97f)
            .shadow(16.dp, shape, clip = false, ambientColor = target, spotColor = target)
            .clip(shape)
            .drawBehind {
                val c = accent.value
                // Translucent frosted artwork-tinted fill
                drawRect(
                    Brush.horizontalGradient(
                        listOf(
                            lerp(base, c, 0.44f).copy(alpha = 0.88f),
                            lerp(base, c, 0.14f).copy(alpha = 0.84f),
                        ),
                    ),
                )
                // Soft inner top gloss matching JellyNavBar
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.14f),
                        0.45f to Color.Transparent,
                    ),
                )
                // Rounded capsule progress line along bottom inset
                val padX = 18.dp.toPx()
                val trackW = (size.width - padX * 2f).coerceAtLeast(1f)
                val barH = 3.dp.toPx()
                val barY = size.height - 6.dp.toPx()
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.14f),
                    topLeft = Offset(padX, barY),
                    size = Size(trackW, barH),
                    cornerRadius = CornerRadius(barH / 2f),
                )
                val filledW = (trackW * progress.floatValue).coerceIn(0f, trackW)
                if (filledW > 0f) {
                    drawRoundRect(
                        color = lerp(c, Color.White, 0.25f),
                        topLeft = Offset(padX, barY),
                        size = Size(filledW, barH),
                        cornerRadius = CornerRadius(barH / 2f),
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 2.6.dp.toPx(),
                        center = Offset(padX + filledW, barY + barH / 2f),
                    )
                }
            }
            .glassRim(corner = 26.dp, topAlpha = 0.30f, bottomAlpha = 0.08f, width = 1.dp)
            .clickable(interactionSource = source, indication = null, onClick = onOpen),
    ) {
        Row(
            Modifier.fillMaxSize().padding(start = 10.dp, end = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Crossfade(targetState = art, animationSpec = tween(350), label = "mini_art") { cover ->
                ArtworkBox(
                    cover,
                    Modifier.size(48.dp).graphicsLayer {
                        scaleX = artScale
                        scaleY = artScale
                    },
                    14.dp,
                )
            }
            Spacer(Modifier.width(12.dp))
            AnimatedContent(
                targetState = title to artist,
                modifier = Modifier.weight(1f),
                transitionSpec = {
                    (slideInVertically(spring(dampingRatio = 0.8f, stiffness = 400f)) { it / 2 } + fadeIn(tween(240))) togetherWith
                        (slideOutVertically(tween(160)) { -it / 2 } + fadeOut(tween(120)))
                },
                label = "mini_text",
            ) { (t, a) ->
                Column {
                    Text(
                        t,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        a,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.74f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box(
                Modifier
                    .size(44.dp)
                    .bouncyClickable(0.86f, ripple = false) { vm.toggle() }
                    .clip(RoundedCornerShape(playCorner))
                    .drawBehind { drawRect(accent.value) },
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = st.playing,
                    transitionSpec = {
                        (scaleIn(spring(dampingRatio = 0.55f, stiffness = 450f), initialScale = 0.65f) + fadeIn(tween(120))) togetherWith
                            (scaleOut(tween(100), targetScale = 0.65f) + fadeOut(tween(90)))
                    },
                    label = "mini_play",
                ) { playing ->
                    Icon(
                        if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playing) "Pause" else "Play",
                        tint = onTarget,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
            Spacer(Modifier.width(2.dp))
            Box(
                Modifier.size(42.dp).bouncyClickable(0.8f, ripple = false) { vm.next() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.SkipNext,
                    contentDescription = "Next",
                    tint = Color.White,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
    }
}
