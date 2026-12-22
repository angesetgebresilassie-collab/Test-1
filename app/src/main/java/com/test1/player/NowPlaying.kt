package com.test1.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun NowPlayingScreen(song: Song, st: PlayerState, vm: PlayerViewModel, onClose: () -> Unit) {
    BackHandler(onBack = onClose)

    val art = rememberArtwork(song, st.metadata?.artworkUrl)
    val artAccent = rememberArtAccent(art)
    val targetAccent = artAccent ?: MaterialTheme.colorScheme.primary
    val accent by animateColorAsState(targetAccent, tween(650), label = "np_accent")
    val onAccent = if (accent.luminance() > 0.52f) Color(0xFF0A0A0F) else Color.White

    val pos = remember { mutableLongStateOf(0L) }
    var showLyrics by remember { mutableStateOf(false) }
    val lines = remember(st.metadata?.synced) { parseLrc(st.metadata?.synced) }
    val scope = rememberCoroutineScope()
    val dismissY = remember { Animatable(0f) }

    // Frame-synced playback position; read inside draw phase in SeekBar and active lines in Lyrics.
    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos { }
            pos.longValue = vm.positionMs()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationY = dismissY.value.coerceAtLeast(0f)
                val p = (dismissY.value / 700f).coerceIn(0f, 1f)
                scaleX = 1f - 0.04f * p
                scaleY = 1f - 0.04f * p
            }
            .clip(RoundedCornerShape((dismissY.value / 14f).coerceIn(0f, 32f).dp))
            .pointerInput(Unit) { detectTapGestures { } }, // don't let taps fall through to the list
    ) {
        // Ambient drifting artwork-tinted Liquid Glass backdrop.
        LiquidBackground(accent = artAccent ?: LocalAccent.current, art = art, paused = false)

        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(top = 8.dp, bottom = 14.dp),
        ) {
            // Subtle drag handle + swipe-down to dismiss zone.
            Box(
                Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (dismissY.value > 220f) {
                                    onClose()
                                } else {
                                    scope.launch {
                                        dismissY.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = 420f))
                                    }
                                }
                            },
                            onDragCancel = {
                                scope.launch {
                                    dismissY.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = 420f))
                                }
                            },
                        ) { _, dragAmount ->
                            scope.launch {
                                dismissY.snapTo((dismissY.value + dragAmount).coerceAtLeast(0f))
                            }
                        }
                    },
            ) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .padding(bottom = 10.dp)
                            .width(40.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.28f)),
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        FrostedCircleButton(onClick = onClose, size = 44.dp) {
                            Icon(
                                Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "Close",
                                tint = Color.White,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            // Balanced frosted pill behind the like heart.
                            Box(
                                Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.12f))
                                    .glassRim(22.dp, topAlpha = 0.24f),
                                contentAlignment = Alignment.Center,
                            ) {
                                LikeButton(
                                    song = song.copy(
                                        title = st.metadata?.title ?: song.title,
                                        artist = st.metadata?.artist ?: song.artist,
                                    ),
                                    iconSize = 24.dp,
                                    idleTint = Color.White,
                                )
                            }
                            if (song.isStreamed) DownloadButton(song, accent, vm)
                            LyricsTogglePill(
                                active = showLyrics,
                                accent = accent,
                                onAccent = onAccent,
                                onClick = { showLyrics = !showLyrics },
                            )
                        }
                    }
                }
            }

            AnimatedContent(
                targetState = showLyrics,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                transitionSpec = {
                    (fadeIn(tween(260)) + slideInVertically(spring(dampingRatio = 0.8f, stiffness = 360f)) {
                        if (targetState) it / 12 else -it / 12
                    }) togetherWith (fadeOut(tween(180)) + slideOutVertically(tween(200)) {
                        if (targetState) -it / 16 else it / 16
                    })
                },
                label = "player_lyrics_switch",
            ) { lyricsMode ->
                if (lyricsMode) {
                    LyricsPage(Modifier.fillMaxSize(), st, song, art, accent, lines, pos, vm)
                } else {
                    PlayerPage(
                        modifier = Modifier.fillMaxSize(),
                        st = st,
                        song = song,
                        art = art,
                        accent = accent,
                        onNext = vm::next,
                        onPrevious = vm::previous,
                    )
                }
            }

            WavySeekBar(
                pos = pos,
                durationMs = song.durationMs,
                playing = st.playing,
                accent = accent,
                onSeek = vm::seekTo,
            )
            Spacer(Modifier.height(14.dp))
            Controls(
                playing = st.playing,
                accent = accent,
                onAccent = onAccent,
                vm = vm,
            )
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun LyricsTogglePill(
    active: Boolean,
    accent: Color,
    onAccent: Color,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val p = pressProgress(source)
    val bg by animateColorAsState(
        if (active) accent else Color.White.copy(alpha = 0.12f),
        tween(260),
        label = "lyrics_pill_bg",
    )
    val fg by animateColorAsState(
        if (active) onAccent else Color.White,
        tween(260),
        label = "lyrics_pill_fg",
    )
    Row(
        modifier = Modifier
            .height(44.dp)
            .graphicsLayer {
                val s = 1f - 0.06f * p
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .background(bg)
            .glassRim(22.dp, topAlpha = if (active) 0.42f else 0.24f)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = if (active) Icons.Rounded.GraphicEq else Icons.Rounded.Lyrics,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = if (active) "Player" else "Lyrics",
            style = MaterialTheme.typography.labelLarge,
            color = fg,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** Download icon: tap to save; shows a progress ring while downloading and a check once saved. */
@Composable
private fun DownloadButton(song: Song, accent: Color, vm: PlayerViewModel) {
    val progress by StreamDownloader.progress.collectAsState()
    val done by StreamDownloader.done.collectAsState()
    val p = progress[song.id]
    val finished = song.id in done
    FrostedCircleButton(
        onClick = { if (p == null && !finished) vm.download(song) },
        tint = if (finished) accent.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.12f),
    ) {
        when {
            p != null && p >= 0f -> CircularProgressIndicator(
                progress = { p },
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.5.dp,
                color = Color.White,
                trackColor = Color.White.copy(alpha = 0.2f),
            )
            p != null -> CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.5.dp,
                color = Color.White,
            )
            finished -> Icon(Icons.Rounded.Check, contentDescription = "Downloaded", tint = Color.White, modifier = Modifier.size(20.dp))
            else -> Icon(Icons.Rounded.Download, contentDescription = "Download", tint = Color.White, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun PlayerPage(
    modifier: Modifier,
    st: PlayerState,
    song: Song,
    art: ImageBitmap?,
    accent: Color,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val swipeX = remember { Animatable(0f) }

    // Artwork "breathes" and morphs corner radius between playing & paused.
    val scale by animateFloatAsState(
        targetValue = if (st.playing) 1f else 0.90f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessLow),
        label = "artScale",
    )
    val artCorner by animateDpAsState(
        targetValue = if (st.playing) 28.dp else 40.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 280f),
        label = "artCorner",
    )
    val title = st.metadata?.title ?: song.title
    val artist = st.metadata?.artist ?: song.artist

    Column(
        modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Horizontal swipe-to-skip artwork stage with ambient accent halo.
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = swipeX.value
                    rotationZ = (swipeX.value / 70f).coerceIn(-6f, 6f)
                }
                .pointerInput(song.id) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            when {
                                swipeX.value < -180f -> {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onNext()
                                }
                                swipeX.value > 180f -> {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onPrevious()
                                }
                            }
                            scope.launch {
                                swipeX.animateTo(0f, spring(dampingRatio = 0.65f, stiffness = 420f))
                            }
                        },
                        onDragCancel = {
                            scope.launch {
                                swipeX.animateTo(0f, spring(dampingRatio = 0.65f, stiffness = 420f))
                            }
                        },
                    ) { _, dragAmount ->
                        scope.launch {
                            swipeX.snapTo((swipeX.value + dragAmount).coerceIn(-280f, 280f))
                        }
                    }
                }
                .shadow(
                    elevation = if (st.playing) 28.dp else 10.dp,
                    shape = RoundedCornerShape(artCorner),
                    clip = false,
                    ambientColor = accent,
                    spotColor = accent,
                )
                .clip(RoundedCornerShape(artCorner))
                .glassRim(artCorner, topAlpha = 0.30f, bottomAlpha = 0.08f, width = 1.25.dp),
        ) {
            Crossfade(
                targetState = art,
                animationSpec = tween(420),
                label = "np_art",
            ) { cover ->
                if (cover != null) {
                    Image(
                        bitmap = cover,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    ArtworkBox(null, Modifier.fillMaxSize(), artCorner)
                }
            }
        }
        Spacer(Modifier.height(28.dp))
        AnimatedContent(
            targetState = title to artist,
            transitionSpec = {
                (slideInVertically(spring(dampingRatio = 0.8f, stiffness = 380f)) { it / 2 } + fadeIn(tween(240))) togetherWith
                    (slideOutVertically(tween(180)) { -it / 2 } + fadeOut(tween(140)))
            },
            label = "np_title_artist",
        ) { (t, a) ->
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    t,
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (st.playing) {
                        EqualizerBars(
                            playing = true,
                            color = lerp(accent, Color.White, 0.35f),
                            modifier = Modifier.size(width = 14.dp, height = 12.dp),
                        )
                    }
                    Text(
                        a,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        color = Color.White.copy(alpha = 0.72f),
                    )
                }
            }
        }
    }
}

@Composable
private fun LyricsPage(
    modifier: Modifier,
    st: PlayerState,
    song: Song,
    art: ImageBitmap?,
    accent: Color,
    lines: List<LyricLine>,
    pos: LongState,
    vm: PlayerViewModel,
) {
    Column(modifier.fillMaxWidth()) {
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Color.White.copy(alpha = 0.08f))
                .glassRim(20.dp, topAlpha = 0.20f, bottomAlpha = 0.04f)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ArtworkImage(art, 48.dp, 12.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    st.metadata?.title ?: song.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    st.metadata?.artist ?: song.artist,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = Color.White.copy(alpha = 0.68f),
                )
            }
            EqualizerBars(
                playing = st.playing,
                color = lerp(accent, Color.White, 0.35f),
                modifier = Modifier.padding(end = 4.dp).size(width = 16.dp, height = 14.dp),
            )
        }
        LyricsView(
            modifier = Modifier.fillMaxWidth().weight(1f),
            lines = lines,
            plain = st.metadata?.lyrics,
            pos = pos,
            onSeek = vm::seekTo,
        )
    }
}

/**
 * Expressive wavy seek bar: the active portion ripples gently like a sound wave while playing
 * and springs smoothly flat when paused or scrubbing. Playback position is read inside the Canvas
 * draw phase only, keeping frame-rate animation cheap; time labels update only once per second.
 */
@Composable
private fun WavySeekBar(
    pos: LongState,
    durationMs: Long,
    playing: Boolean,
    accent: Color,
    onSeek: (Long) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    var dragging by remember { mutableStateOf(false) }
    var dragFrac by remember { mutableFloatStateOf(0f) }
    var barWidthPx by remember { mutableFloatStateOf(1f) }

    val waveAmp by animateFloatAsState(
        targetValue = if (playing && !dragging) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 240f),
        label = "wave_amp",
    )
    val thumbScale by animateFloatAsState(
        targetValue = if (dragging) 1.35f else 1f,
        animationSpec = spring(dampingRatio = 0.5f, stiffness = 450f),
        label = "thumb_scale",
    )
    val waveTransition = rememberInfiniteTransition(label = "seek_wave")
    val phase by waveTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing)),
        label = "seek_phase",
    )

    val shownSecond by remember(durationMs, dragging) {
        derivedStateOf {
            if (dragging) (dragFrac * durationMs).toLong() / 1000L
            else (pos.longValue.coerceIn(0L, durationMs.coerceAtLeast(0L))) / 1000L
        }
    }

    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(34.dp)
                .onSizeChanged { barWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(durationMs) {
                    detectTapGestures { offset ->
                        val f = (offset.x / barWidthPx).coerceIn(0f, 1f)
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSeek((f * durationMs).toLong())
                    }
                }
                .pointerInput(durationMs) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            dragging = true
                            dragFrac = (offset.x / barWidthPx).coerceIn(0f, 1f)
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        },
                        onDragEnd = {
                            onSeek((dragFrac * durationMs).toLong())
                            dragging = false
                        },
                        onDragCancel = { dragging = false },
                    ) { change, _ ->
                        change.consume()
                        dragFrac = (change.position.x / barWidthPx).coerceIn(0f, 1f)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val frac = if (dragging) {
                    dragFrac
                } else if (durationMs > 0) {
                    (pos.longValue.toFloat() / durationMs).coerceIn(0f, 1f)
                } else {
                    0f
                }
                val padX = 8.dp.toPx()
                val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
                val cy = size.height / 2f
                val activeEndX = padX + usableW * frac
                val inactiveStartX = (activeEndX + 10.dp.toPx()).coerceAtMost(size.width - padX)

                // Inactive track
                if (inactiveStartX < size.width - padX) {
                    drawLine(
                        color = Color.White.copy(alpha = 0.22f),
                        start = Offset(inactiveStartX, cy),
                        end = Offset(size.width - padX, cy),
                        strokeWidth = 4.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }

                // Active track: wavy when playing, crisp straight line when paused or dragging.
                val activeColor = lerp(accent, Color.White, 0.16f)
                val ampPx = 3.2.dp.toPx() * waveAmp
                val waveLen = 34.dp.toPx()
                if (activeEndX > padX) {
                    if (ampPx < 0.2f) {
                        drawLine(
                            color = activeColor,
                            start = Offset(padX, cy),
                            end = Offset(activeEndX, cy),
                            strokeWidth = 4.5.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    } else {
                        val path = Path()
                        val step = 3.dp.toPx()
                        var x = padX
                        var first = true
                        while (x <= activeEndX) {
                            val dist = x - padX
                            val edgeFade = ((activeEndX - x) / 14.dp.toPx()).coerceIn(0f, 1f)
                            val y = cy + sin((dist / waveLen) * (2f * PI.toFloat()) - phase) * ampPx * edgeFade
                            if (first) {
                                path.moveTo(x, y)
                                first = false
                            } else {
                                path.lineTo(x, y)
                            }
                            x += step
                        }
                        path.lineTo(activeEndX, cy)
                        drawPath(
                            path = path,
                            color = activeColor,
                            style = Stroke(width = 4.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                    }
                }

                // Expressive vertical pill thumb (expands smoothly while dragging).
                val thumbW = 5.dp.toPx() * (0.95f + 0.15f * thumbScale)
                val thumbH = 18.dp.toPx() * thumbScale
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(activeEndX - thumbW / 2f, cy - thumbH / 2f),
                    size = Size(thumbW, thumbH),
                    cornerRadius = CornerRadius(thumbW / 2f),
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                formatTime(shownSecond * 1000L),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.68f),
            )
            Text(
                formatTime(durationMs),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.68f),
            )
        }
    }
}

private fun formatTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
private fun Controls(playing: Boolean, accent: Color, onAccent: Color, vm: PlayerViewModel) {
    val haptic = LocalHapticFeedback.current
    val playSource = remember { MutableInteractionSource() }
    val playPress = pressProgress(playSource)
    val prevSource = remember { MutableInteractionSource() }
    val prevPress = pressProgress(prevSource)
    val nextSource = remember { MutableInteractionSource() }
    val nextPress = pressProgress(nextSource)

    // M3 Expressive shape morph: circle when paused ↔ rounded squircle when playing.
    val playCorner by animateDpAsState(
        targetValue = if (playing) 28.dp else 44.dp,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = 340f),
        label = "play_corner",
    )

    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Previous button — frosted pill with horizontal press squish
        Box(
            Modifier
                .size(width = 72.dp, height = 60.dp)
                .graphicsLayer {
                    scaleX = 1f + 0.08f * prevPress
                    scaleY = 1f - 0.10f * prevPress
                }
                .clip(RoundedCornerShape(30.dp))
                .background(Color.White.copy(alpha = 0.12f + 0.10f * prevPress))
                .glassRim(30.dp, topAlpha = 0.24f)
                .clickable(interactionSource = prevSource, indication = null) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    vm.previous()
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.SkipPrevious,
                contentDescription = "Previous",
                tint = Color.White,
                modifier = Modifier.size(34.dp),
            )
        }

        // Play / Pause — hero morphing button with accent glow and springy overshoot
        Box(
            Modifier
                .size(width = 96.dp, height = 84.dp)
                .graphicsLayer {
                    val s = 1f - 0.07f * playPress
                    scaleX = s
                    scaleY = s
                }
                .shadow(
                    elevation = if (playing) 20.dp else 10.dp,
                    shape = RoundedCornerShape(playCorner),
                    clip = false,
                    ambientColor = accent,
                    spotColor = accent,
                )
                .clip(RoundedCornerShape(playCorner))
                .background(accent)
                .glassRim(playCorner, topAlpha = 0.40f, bottomAlpha = 0.08f, width = 1.2.dp)
                .clickable(interactionSource = playSource, indication = null) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    vm.toggle()
                },
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = playing,
                transitionSpec = {
                    (scaleIn(spring(dampingRatio = 0.55f, stiffness = 420f), initialScale = 0.65f) + fadeIn(tween(140))) togetherWith
                        (scaleOut(tween(120), targetScale = 0.65f) + fadeOut(tween(100)))
                },
                label = "np_play_icon",
            ) { isPlaying ->
                Icon(
                    if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = onAccent,
                    modifier = Modifier.size(46.dp),
                )
            }
        }

        // Next button — frosted pill with horizontal press squish
        Box(
            Modifier
                .size(width = 72.dp, height = 60.dp)
                .graphicsLayer {
                    scaleX = 1f + 0.08f * nextPress
                    scaleY = 1f - 0.10f * nextPress
                }
                .clip(RoundedCornerShape(30.dp))
                .background(Color.White.copy(alpha = 0.12f + 0.10f * nextPress))
                .glassRim(30.dp, topAlpha = 0.24f)
                .clickable(interactionSource = nextSource, indication = null) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    vm.next()
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.SkipNext,
                contentDescription = "Next",
                tint = Color.White,
                modifier = Modifier.size(34.dp),
            )
        }
    }
}
