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
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
 * The Home feed: new releases from the artists the user listens to, and nothing else.
 * Local and downloaded songs are deliberately not shown here (they live in search and in the
 * "Local" playlist). Data and playback come from [PlaylistFeed]; this is only the layout.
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

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottomPad),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "New releases",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    enabled = !loading && artists.isNotEmpty(),
                    onClick = {
                        scope.launch {
                            val known = withContext(Dispatchers.Default) {
                                songById.values.map { PlaylistFeed.feedKey(it.artist, it.title) }.toSet()
                            }
                            PlaylistFeed.refresh(artists, known, force = true)
                        }
                    },
                ) {
                    if (loading) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh feed")
                    }
                }
            }
        }

        val hint = when {
            artists.isEmpty() -> "Play some songs and new releases from your artists show up here."
            feed.isEmpty() && loading -> "Looking for new releases…"
            feed.isEmpty() -> "Nothing new from your artists right now."
            else -> null
        }
        if (hint != null) {
            item(key = "hint", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    hint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                )
            }
        }

        items(feed, key = { it.trackId }) { item ->
            ReleaseCard(
                item = item,
                resolving = resolvingId == item.trackId,
                onClick = {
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
                },
            )
        }
    }
}

@Composable
private fun ReleaseCard(item: FeedItem, resolving: Boolean, onClick: () -> Unit) {
    val song = remember(item.trackId) { item.asSong() }
    val art = rememberArtwork(song, item.artworkUrl, 400)

    Column(
        Modifier
            .clip(RoundedCornerShape(14.dp))
            .bouncyClickable(0.96f, onClick = onClick),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            if (art != null) {
                Image(
                    bitmap = art,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
            if (resolving) {
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp, color = Color.White)
                }
            }
            LikeButton(
                song = song,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .background(Color.Black.copy(alpha = 0.45f), CircleShape),
                iconSize = 20.dp,
                idleTint = Color.White,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            item.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            "${item.artist} · ${releaseLabel(item.releaseDate)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun releaseLabel(iso: String): String =
    runCatching { LocalDate.parse(iso).format(DateTimeFormatter.ofPattern("MMM d")) }.getOrDefault(iso)
