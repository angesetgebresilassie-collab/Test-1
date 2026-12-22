package com.test1.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

val LiquidBlue = Color(0xFF2E8BFF)

/** The UI accent colour. Home provides the current track's artwork colour here (blue when idle). */
val LocalAccent = compositionLocalOf { LiquidBlue }

/**
 * Real Liquid Glass: samples the layer backdrop, blurs, saturates and refracts at the edges.
 * [blurRadius] overrides the default blur (a bigger value = more frosted).
 */
@Composable
fun GlassSurface(
    backdrop: LayerBackdrop,
    modifier: Modifier = Modifier,
    corner: Dp = 24.dp,
    strong: Boolean = true,
    tint: Color = Color.White.copy(alpha = 0.12f),
    blurRadius: Dp? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier.drawBackdrop(
            backdrop = backdrop,
            shape = { RoundedCornerShape(corner) },
            effects = {
                vibrancy()
                blur((blurRadius ?: if (strong) 8.dp else 5.dp).toPx())
                lens(
                    if (strong) 16.dp.toPx() else 8.dp.toPx(),
                    if (strong) 32.dp.toPx() else 16.dp.toPx(),
                )
            },
            onDrawSurface = { drawRect(tint) },
        ),
        content = content,
    )
}

/** 0 → 1 with a springy overshoot while the button is held down (the "liquid" swell). */
@Composable
fun pressProgress(source: MutableInteractionSource): Float {
    val pressed by source.collectIsPressedAsState()
    val progress by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 380f),
        label = "press",
    )
    return progress
}

@Composable
fun GlassButton(
    backdrop: LayerBackdrop,
    size: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Color.White.copy(alpha = 0.10f),
    blurRadius: Dp? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val p = pressProgress(source)
    GlassSurface(
        backdrop = backdrop,
        modifier = modifier
            .size(size)
            .graphicsLayer {
                val s = 1f + 0.12f * p
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        corner = size / 2,
        tint = tint.copy(alpha = (tint.alpha + 0.14f * p).coerceAtMost(1f)),
        blurRadius = blurRadius,
        content = content,
    )
}

enum class LiquidStyle { Transparent, Surface, Tinted }

/**
 * The three liquid button styles: Transparent (pure refraction), Surface (frosted) and
 * Tinted (solid colour with glass edges). All of them swell when pressed.
 * Tinted buttons use the current accent colour unless [color] is given.
 */
@Composable
fun LiquidButton(
    backdrop: LayerBackdrop,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    style: LiquidStyle = LiquidStyle.Surface,
    color: Color = LocalAccent.current,
    height: Dp = 52.dp,
) {
    val source = remember { MutableInteractionSource() }
    val p = pressProgress(source)
    val tint = when (style) {
        LiquidStyle.Transparent -> Color.White.copy(alpha = 0.06f + 0.14f * p)
        LiquidStyle.Surface -> Color.White.copy(alpha = 0.20f + 0.14f * p)
        LiquidStyle.Tinted -> color.copy(alpha = (0.88f + 0.12f * p).coerceAtMost(1f))
    }
    GlassSurface(
        backdrop = backdrop,
        modifier = modifier
            .height(height)
            .graphicsLayer {
                val s = 1f + 0.10f * p
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(height / 2))
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        corner = height / 2,
        tint = tint,
    ) {
        Row(
            Modifier.align(Alignment.Center).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = Color.White)
            }
            Text(label, fontWeight = FontWeight.SemiBold, maxLines = 1, color = Color.White)
        }
    }
}

@Composable
fun GlassPill(
    backdrop: LayerBackdrop,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    height: Dp = 48.dp,
    style: LiquidStyle = LiquidStyle.Surface,
) {
    LiquidButton(backdrop, label, onClick, modifier, icon, style, LocalAccent.current, height)
}

@Composable
fun ArtworkBox(bitmap: ImageBitmap?, modifier: Modifier, corner: Dp = 14.dp) {
    val accent = LocalAccent.current
    val placeholderBrush = remember(accent) {
        Brush.linearGradient(
            listOf(
                lerp(Color(0xFF1A1B24), accent, 0.36f),
                lerp(Color(0xFF101118), hueShift(accent, 42f), 0.22f),
            ),
        )
    }
    Box(
        modifier
            .clip(RoundedCornerShape(corner))
            .background(placeholderBrush)
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                modifier = Modifier.align(Alignment.Center).size(26.dp),
                tint = lerp(accent, Color.White, 0.55f).copy(alpha = 0.65f),
            )
        }
    }
}

@Composable
fun ArtworkImage(bitmap: ImageBitmap?, size: Dp, corner: Dp = 14.dp) {
    ArtworkBox(bitmap, Modifier.size(size), corner)
}

/** Subtle vertical specular edge border matching JellyNavBar's glass rim. */
internal fun Modifier.glassRim(
    corner: Dp,
    topAlpha: Float = 0.28f,
    bottomAlpha: Float = 0.04f,
    width: Dp = 1.dp,
): Modifier = border(
    width = width,
    brush = Brush.verticalGradient(
        listOf(Color.White.copy(alpha = topAlpha), Color.White.copy(alpha = bottomAlpha)),
    ),
    shape = RoundedCornerShape(corner),
)

/**
 * Lightweight frosted circular icon button with a specular rim and springy press swell,
 * matching JellyNavBar's look without needing a nested LayerBackdrop.
 */
@Composable
internal fun FrostedCircleButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    tint: Color = Color.White.copy(alpha = 0.12f),
    rimAlpha: Float = 0.24f,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val p = pressProgress(source)
    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                val s = if (enabled) 1f - 0.08f * p else 1f
                scaleX = s
                scaleY = s
                alpha = if (enabled) 1f else 0.45f
            }
            .clip(CircleShape)
            .background(tint.copy(alpha = (tint.alpha + 0.10f * p).coerceAtMost(1f)))
            .glassRim(corner = size / 2, topAlpha = rimAlpha, bottomAlpha = 0.04f)
            .clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/** Three animated rounded bars indicating the active playing track. */
@Composable
internal fun EqualizerBars(
    playing: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "eq")
    val p1 by transition.animateFloat(
        initialValue = 0.28f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(420, easing = LinearEasing), RepeatMode.Reverse),
        label = "eq1",
    )
    val p2 by transition.animateFloat(
        initialValue = 0.92f,
        targetValue = 0.22f,
        animationSpec = infiniteRepeatable(tween(520, easing = LinearEasing), RepeatMode.Reverse),
        label = "eq2",
    )
    val p3 by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.88f,
        animationSpec = infiniteRepeatable(tween(360, easing = LinearEasing), RepeatMode.Reverse),
        label = "eq3",
    )
    val energy by animateFloatAsState(
        targetValue = if (playing) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 360f),
        label = "eq_energy",
    )
    Canvas(modifier) {
        val barCount = 3
        val gap = size.width * 0.18f
        val barWidth = (size.width - gap * (barCount - 1)) / barCount
        val levels = floatArrayOf(
            0.28f + (p1 - 0.28f) * energy,
            0.42f + (p2 - 0.42f) * energy,
            0.24f + (p3 - 0.24f) * energy,
        )
        for (i in 0 until barCount) {
            val h = (size.height * levels[i]).coerceAtLeast(barWidth)
            drawRoundRect(
                color = color,
                topLeft = Offset(i * (barWidth + gap), size.height - h),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2f),
            )
        }
    }
}

/** Soft sweeping shimmer placeholder for loading cards. */
@Composable
internal fun ShimmerBox(modifier: Modifier, corner: Dp = 20.dp) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val shift by transition.animateFloat(
        initialValue = -0.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmer_shift",
    )
    val base = Color.White.copy(alpha = 0.06f)
    val highlight = Color.White.copy(alpha = 0.14f)
    Canvas(modifier.clip(RoundedCornerShape(corner))) {
        val start = size.width * shift
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(base, highlight, base),
                start = Offset(start - size.width * 0.5f, 0f),
                end = Offset(start + size.width * 0.5f, size.height),
            ),
        )
    }
}

internal fun hueShift(c: Color, degrees: Float): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(c.toArgb(), hsv)
    hsv[0] = (hsv[0] + degrees + 360f) % 360f
    return Color(android.graphics.Color.HSVToColor(hsv))
}

/**
 * Dark backdrop for the glass to refract: deep obsidian with softly drifting colour glows
 * (smoothly fading between track artwork colours) and a dim, blurred copy of the artwork.
 *
 * Performance: glows advance ~15 times a second and stop completely while [paused]
 * or while the app is in the background.
 */
@Composable
fun LiquidBackground(accent: Color?, art: ImageBitmap?, paused: Boolean = false) {
    val target0 = accent ?: Color(0xFF3D5AFE)
    val target1 = remember(accent) { accent?.let { hueShift(it, 38f) } ?: Color(0xFF7C4DFF) }
    val target2 = remember(accent) { accent?.let { hueShift(it, -48f) } ?: Color(0xFF00B0FF) }
    val target3 = remember(accent) { accent?.let { hueShift(it, 145f) } ?: Color(0xFF1DE9B6) }
    val c0 = animateColorAsState(target0, tween(700), label = "blob0")
    val c1 = animateColorAsState(target1, tween(700), label = "blob1")
    val c2 = animateColorAsState(target2, tween(700), label = "blob2")
    val c3 = animateColorAsState(target3, tween(700), label = "blob3")

    var elapsedMs by remember { mutableLongStateOf(0L) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(paused, lifecycleOwner) {
        if (paused) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(66)
                elapsedMs += 66
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF07070B))) {
        Canvas(Modifier.fillMaxSize()) {
            // Read here (draw phase only), so a tick redraws just this canvas.
            val a = (elapsedMs % 26_000L) / 26_000f
            val b = (elapsedMs % 37_000L) / 37_000f
            val w = size.width
            val h = size.height
            val tau = (2.0 * Math.PI).toFloat()
            fun blob(color: Color, cx: Float, cy: Float, r: Float, alpha: Float = 0.34f) {
                val center = Offset(cx, cy)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(color.copy(alpha = alpha), Color.Transparent),
                        center = center,
                        radius = r,
                    ),
                    radius = r,
                    center = center,
                )
            }
            blob(c0.value, w * (0.25f + 0.25f * sin(a * tau)), h * (0.16f + 0.10f * cos(b * tau)), w * 0.95f)
            blob(c1.value, w * (0.80f + 0.18f * cos(a * tau)), h * (0.42f + 0.12f * sin(b * tau)), w * 0.85f)
            blob(c2.value, w * (0.20f + 0.20f * sin(b * tau)), h * (0.72f + 0.10f * cos(a * tau)), w * 0.90f, 0.28f)
            blob(c3.value, w * (0.75f + 0.15f * sin(a * tau + 1f)), h * (0.94f + 0.05f * cos(b * tau)), w * 0.80f, 0.22f)
        }
        Crossfade(targetState = art, animationSpec = tween(550), label = "artBackground") { bitmap ->
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().blur(56.dp),
                    contentScale = ContentScale.Crop,
                    alpha = 0.42f,
                )
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.28f),
                            Color.Black.copy(alpha = 0.48f),
                            Color.Black.copy(alpha = 0.78f),
                        ),
                    ),
                )
        )
    }
}
