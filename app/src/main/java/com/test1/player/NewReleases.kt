package com.test1.player

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * The Home feed: new releases from the artists the user listens to, styled with a featured
 * hero card (using the cached frosted ArtStrip overlay), shimmer loading placeholders, and
 * rounded editorial release cards. Data and playback come from [PlaylistFeed].
 */
@Composable
fun NewReleasesFeed(
    vm: PlayerViewModel,
    songById: Map<Long, Song>,
    playlists: List<Playlist>,
    extraArtists: List<String>,
    bottomPad: Dp,
) {
    val feed by PlaylistFeed.items.collectAsState()
    val loading by PlaylistFeed.loading.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var resolvingId by remember { mutableStateOf<Long?>(null) }

    val artists = remember(playlists, songById, extraArtists) {
        val fromPlaylists = playlists.flatMap { it.songIds }
            .mapNotNull { songById[it]?.artist }
            .filter { it.isNotBlank() && !it.equals("Unknown artist", ignoreCase = true) }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .map { it.key }
        (extraArtists + fromPlaylists).distinct().take(10)
    }

    // Runs again only when the set of artists changes, not on every library update.
    LaunchedEffect(artists) {
        if (artists.isEmpty()) return@LaunchedEffect
        val known = withContext(Dispatchers.Default) {
            songById.values.map { PlaylistFeed.feedKey(it.artist, it.title) }.toSet()
        }
        PlaylistFeed.refresh(artists, known)
    }

    fun playRelease(item: FeedItem) {
        if (resolvingId == null) {
            resolvingId = item.trackId
            scope.launch {
                val ok = runCatching { PlaylistFeed.play(vm, item) }.getOrDefault(false)
                resolvingId = null
                if (!ok) {
                    Toast.makeText(
                        context,
                        "Couldn't find a playable version of ${item.title}",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    val hero = feed.firstOrNull()
    val rest = if (feed.size > 1) feed.drop(1) else emptyList()
    val accent = LocalAccent.current

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = bottomPad),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "New releases",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                if (feed.isNotEmpty()) {
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.22f))
                            .glassRim(99.dp, topAlpha = 0.26f, bottomAlpha = 0.06f)
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                    ) {
                        Text(
                            "${feed.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                FrostedCircleButton(
                    onClick = {
                        scope.launch {
                            val known = withContext(Dispatchers.Default) {
                                songById.values.map { PlaylistFeed.feedKey(it.artist, it.title) }.toSet()
                            }
                            PlaylistFeed.refresh(artists, known, force = true)
                        }
                    },
                    size = 38.dp,
                    enabled = !loading && artists.isNotEmpty(),
                ) {
                    if (loading) {
                        CircularProgressIndicator(
                            Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Color.White,
                        )
                    } else {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = "Refresh feed",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        // Loading skeleton grid when fetching for the first time
        if (feed.isEmpty() && loading) {
            item(key = "skel_hero", span = { GridItemSpan(maxLineSpan) }) {
                ShimmerBox(Modifier.fillMaxWidth().aspectRatio(1.45f), corner = 28.dp)
            }
            items(4, key = { "skel_$it" }) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShimmerBox(Modifier.fillMaxWidth().aspectRatio(1f), corner = 20.dp)
                    ShimmerBox(Modifier.fillMaxWidth(0.75f).height(14.dp), corner = 7.dp)
                    ShimmerBox(Modifier.fillMaxWidth(0.5f).height(12.dp), corner = 6.dp)
                }
            }
        } else if (feed.isEmpty()) {
            val hint = when {
                artists.isEmpty() -> "Play some songs and new releases from your artists will show up here."
                else -> "Nothing new from your artists right now. Pull back in later or tap refresh."
            }
            item(key = "hint", span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .glassRim(24.dp, topAlpha = 0.16f)
                        .padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(accent.copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Color.White)
                    }
                    Text(
                        hint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.78f),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        } else {
            // Featured hero card for the newest drop
            if (hero != null) {
                item(key = "hero_${hero.trackId}", span = { GridItemSpan(maxLineSpan) }) {
                    HeroReleaseCard(
                        item = hero,
                        resolving = resolvingId == hero.trackId,
                        accent = accent,
                        onClick = { playRelease(hero) },
                    )
                }
            }
            items(rest, key = { it.trackId }) { item ->
                ReleaseCard(
                    item = item,
                    resolving = resolvingId == item.trackId,
                    onClick = { playRelease(item) },
                )
            }
        }
    }
}

@Composable
private fun HeroReleaseCard(
    item: FeedItem,
    resolving: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    val song = remember(item.trackId) { item.asSong() }
    val art = rememberArtwork(song, item.artworkUrl, 720)
    val strip = rememberArtStrip(art)
    val shape = RoundedCornerShape(28.dp)

    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1.42f)
            .shadow(20.dp, shape, clip = false, ambientColor = accent, spotColor = accent)
            .clip(shape)
            .bouncyClickable(0.97f, onClick = onClick)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .glassRim(28.dp, topAlpha = 0.28f, bottomAlpha = 0.08f),
    ) {
        if (art != null) {
            Image(
                bitmap = art,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            ArtworkBox(null, Modifier.fillMaxSize(), 28.dp)
        }
        // Cached frosted artwork strip melting softly into the lower edge
        if (strip != null) {
            Image(
                bitmap = strip,
                contentDescription = null,
                modifier = Modifier.fillMaxWidth().fillMaxHeight(STRIP_FRACTION).align(Alignment.BottomCenter),
                contentScale = ContentScale.FillBounds,
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.16f),
                        0.45f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.72f),
                    ),
                ),
        )
        // Top badges
        Box(
            Modifier
                .align(Alignment.TopStart)
                .padding(14.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.42f))
                .glassRim(99.dp, topAlpha = 0.30f)
                .padding(horizontal = 12.dp, vertical = 5.dp),
        ) {
            Text(
                "NEW DROP · ${releaseLabel(item.releaseDate).uppercase()}",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
            )
        }
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp)
                .size(40.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.42f))
                .glassRim(20.dp, topAlpha = 0.28f),
            contentAlignment = Alignment.Center,
        ) {
            LikeButton(song = song, iconSize = 20.dp, idleTint = Color.White)
        }

        // Bottom caption + play pill
        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(18.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    item.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    item.artist,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White.copy(alpha = 0.82f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .shadow(10.dp, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (resolving) {
                    CircularProgressIndicator(
                        Modifier.size(22.dp),
                        strokeWidth = 2.5.dp,
                        color = Color.Black,
                    )
                } else {
                    Icon(
                        Icons.Rounded.PlayArrow,
                        contentDescription = "Play",
                        tint = Color(0xFF0A0A0F),
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ReleaseCard(item: FeedItem, resolving: Boolean, onClick: () -> Unit) {
    val song = remember(item.trackId) { item.asSong() }
    val art = rememberArtwork(song, item.artworkUrl, 400)
    val strip = rememberArtStrip(art)
    val shape = RoundedCornerShape(22.dp)

    Column(
        Modifier
            .clip(shape)
            .bouncyClickable(0.95f, onClick = onClick),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .glassRim(22.dp, topAlpha = 0.20f, bottomAlpha = 0.04f),
        ) {
            if (art != null) {
                Image(
                    bitmap = art,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                ArtworkBox(null, Modifier.fillMaxSize(), 22.dp)
            }
            if (strip != null) {
                Image(
                    bitmap = strip,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.32f)
                        .align(Alignment.BottomCenter),
                    contentScale = ContentScale.FillBounds,
                )
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)))),
            )
            Text(
                releaseLabel(item.releaseDate),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.92f),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            )
            if (resolving) {
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp, color = Color.White)
                }
            }
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.44f))
                    .glassRim(17.dp, topAlpha = 0.28f),
                contentAlignment = Alignment.Center,
            ) {
                LikeButton(
                    song = song,
                    iconSize = 18.dp,
                    idleTint = Color.White,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            item.title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            item.artist,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun releaseLabel(iso: String): String =
    runCatching { LocalDate.parse(iso).format(DateTimeFormatter.ofPattern("MMM d")) }.getOrDefault(iso)
