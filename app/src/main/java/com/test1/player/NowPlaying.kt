package com.test1.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun NowPlayingScreen(song: Song, st: PlayerState, vm: PlayerViewModel, onClose: () -> Unit) {
    BackHandler(onBack = onClose)

    val art = rememberArtwork(song, st.metadata?.artworkUrl)
    val pos = remember { mutableLongStateOf(0L) }
    var showLyrics by remember { mutableStateOf(false) }
    val lines = remember(st.metadata?.synced) { parseLrc(st.metadata?.synced) }

    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    // Swipe-down-to-dismiss: the whole sheet follows the finger, then springs back or closes.
    val dragY = remember { Animatable(0f) }

    // Frame-synced playback position; only the views that read it recompose.
    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos { }
            pos.longValue = vm.positionMs()
        }
    }

    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val p = (dragY.value / 1000f).coerceIn(0f, 1f)
                translationY = dragY.value
                scaleX = 1f - p * 0.08f
                scaleY = 1f - p * 0.08f
                alpha = 1f - p * 0.5f
            }
            // Material surface washed with the colour of the playing track.
            .background(
                Brush.verticalGradient(
                    listOf(colors.primaryContainer, colors.surfaceContainer, colors.background)
                )
            )
            // Vertical drag is disabled on the lyrics page so the lyrics list can scroll.
            .pointerInput(showLyrics) {
                if (showLyrics) return@pointerInput
                detectVerticalDragGestures(
                    onVerticalDrag = { change, amount ->
                        change.consume()
                        scope.launch { dragY.snapTo((dragY.value + amount).coerceAtLeast(0f)) }
                    },
                    onDragEnd = {
                        scope.launch {
                            if (dragY.value > 320f) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onClose()
                                delay(400)
                                dragY.snapTo(0f)
                            } else {
                                dragY.animateTo(
                                    0f,
                                    spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow),
                                )
                            }
                        }
                    },
                    onDragCancel = {
                        scope.launch { dragY.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
                    },
                )
            }
            .pointerInput(Unit) { detectTapGestures { } } // don't let taps fall through to the list
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                FilledTonalIconButton(onClick = onClose) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Close")
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Streamed songs can be saved to the device from here.
                    if (song.isStreamed) DownloadButton(song, vm)
                    FilledTonalButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showLyrics = !showLyrics
                        }
                    ) {
                        Text(if (showLyrics) "Player" else "Lyrics")
                    }
                }
            }

            if (showLyrics) {
                LyricsPage(Modifier.weight(1f), st, song, art, lines, pos, vm)
            } else {
                PlayerPage(Modifier.weight(1f), st, song, art, vm)
            }

            SeekBar(pos, song.durationMs, vm::seekTo)
            Spacer(Modifier.height(12.dp))
            Controls(st.playing, vm)
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** Download icon: tap to save; shows a progress ring while downloading and a check once saved. */
@Composable
private fun DownloadButton(song: Song, vm: PlayerViewModel) {
    val progress by StreamDownloader.progress.collectAsState()
    val done by StreamDownloader.done.collectAsState()
    val p = progress[song.id]
    val finished = song.id in done
    FilledTonalIconButton(onClick = { if (p == null && !finished) vm.download(song) }) {
        when {
            p != null && p >= 0f -> CircularProgressIndicator(
                progress = { p },
                modifier = Modifier.size(22.dp),
                strokeWidth = 2.5.dp,
            )
            p != null -> CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                strokeWidth = 2.5.dp,
            )
            finished -> Icon(Icons.Rounded.Check, contentDescription = "Downloaded")
            else -> Icon(Icons.Rounded.Download, contentDescription = "Download")
        }
    }
}

/** Scales a view down while it is pressed, springing back on release. */
@Composable
private fun Modifier.pressScale(source: MutableInteractionSource, pressedScale: Float = 0.88f): Modifier {
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium),
        label = "pressScale",
    )
    return this.graphicsLayer {
        scaleX = s
        scaleY = s
    }
}

@Composable
private fun PlayerPage(
    modifier: Modifier,
    st: PlayerState,
    song: Song,
    art: ImageBitmap?,
    vm: PlayerViewModel,
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    // Artwork "breathes": full size while playing, shrinks when paused.
    val scale by animateFloatAsState(
        targetValue = if (st.playing) 1f else 0.88f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessLow),
        label = "artScale",
    )
    // Press feedback on the artwork, and a horizontal "card swipe" to change track.
    var pressed by remember { mutableStateOf(false) }
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "artPress",
    )
    val swipeX = remember { Animatable(0f) }

    Column(
        modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .graphicsLayer {
                    val s = scale * pressScale
                    scaleX = s
                    scaleY = s
                    translationX = swipeX.value
                    rotationZ = swipeX.value / 60f
                    alpha = 1f - (abs(swipeX.value) / 900f).coerceIn(0f, 0.5f)
                }
                // Tap the artwork to play / pause.
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            pressed = true
                            tryAwaitRelease()
                            pressed = false
                        },
                        onTap = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            vm.toggle()
                        },
                    )
                }
                // Swipe left for next, right for previous.
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { change, amount ->
                            change.consume()
                            scope.launch { swipeX.snapTo(swipeX.value + amount) }
                        },
                        onDragEnd = {
                            scope.launch {
                                val x = swipeX.value
                                if (abs(x) > 180f) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    if (x < 0f) vm.next() else vm.previous()
                                }
                                swipeX.animateTo(
                                    0f,
                                    spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
                                )
                            }
                        },
                        onDragCancel = {
                            scope.launch { swipeX.animateTo(0f, spring(stiffness = Spring.StiffnessMedium)) }
                        },
                    )
                },
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            shadowElevation = 12.dp,
        ) {
            if (art != null) {
                Image(
                    bitmap = art,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
        }
        Spacer(Modifier.height(28.dp))
        Text(
            st.metadata?.title ?: song.title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        Text(
            st.metadata?.artist ?: song.artist,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LyricsPage(
    modifier: Modifier,
    st: PlayerState,
    song: Song,
    art: ImageBitmap?,
    lines: List<LyricLine>,
    pos: LongState,
    vm: PlayerViewModel,
) {
    Column(modifier.fillMaxWidth()) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            ArtworkImage(art, 56.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    st.metadata?.title ?: song.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    st.metadata?.artist ?: song.artist,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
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

@Composable
private fun SeekBar(pos: LongState, durationMs: Long, onSeek: (Long) -> Unit) {
    val haptic = LocalHapticFeedback.current
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val frac = if (durationMs > 0) (pos.longValue.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val shown = if (dragging) dragValue else frac

    Column(Modifier.fillMaxWidth()) {
        // Default Material 3 slider: primary (the track's accent colour) thumb and active track.
        Slider(
            value = shown,
            onValueChange = {
                if (!dragging) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                dragging = true
                dragValue = it
            },
            onValueChangeFinished = {
                onSeek((dragValue * durationMs).toLong())
                dragging = false
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            },
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                formatTime((shown * durationMs).toLong()),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                formatTime(durationMs),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun formatTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
private fun Controls(playing: Boolean, vm: PlayerViewModel) {
    val haptic = LocalHapticFeedback.current
    val prevSource = remember { MutableInteractionSource() }
    val playSource = remember { MutableInteractionSource() }
    val nextSource = remember { MutableInteractionSource() }

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilledTonalIconButton(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                vm.previous()
            },
            modifier = Modifier.size(60.dp).pressScale(prevSource),
            interactionSource = prevSource,
        ) {
            Icon(
                Icons.Rounded.SkipPrevious,
                contentDescription = "Previous",
                modifier = Modifier.size(34.dp),
            )
        }
        FilledIconButton(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                vm.toggle()
            },
            modifier = Modifier.size(84.dp).pressScale(playSource, pressedScale = 0.92f),
            interactionSource = playSource,
        ) {
            Icon(
                if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (playing) "Pause" else "Play",
                modifier = Modifier.size(48.dp),
            )
        }
        FilledTonalIconButton(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                vm.next()
            },
            modifier = Modifier.size(60.dp).pressScale(nextSource),
            interactionSource = nextSource,
        ) {
            Icon(
                Icons.Rounded.SkipNext,
                contentDescription = "Next",
                modifier = Modifier.size(34.dp),
            )
        }
    }
}
