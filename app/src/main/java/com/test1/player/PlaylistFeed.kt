package com.test1.player

import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/** A new release found on iTunes. Nothing is playable until it is matched to a stream by name. */
data class FeedItem(
    val trackId: Long,
    val title: String,
    val artist: String,
    val album: String,
    val artworkUrl: String?,
    /** ISO date, e.g. 2026-11-20 (iTunes gives a full timestamp; only the day is kept). */
    val releaseDate: String,
    val durationMs: Long,
)

/** Stand-in Song so the shared artwork loader can show a feed cover (id never collides with real songs). */
fun FeedItem.asSong(): Song = Song(
    id = -(10_000_000_000L + trackId),
    title = title,
    artist = artist,
    album = album,
    albumId = -(10_000_000_000L + trackId),
    track = 0,
    durationMs = durationMs,
    uri = Uri.parse("itunes://track/$trackId"),
    fileName = "$title - $artist",
    artworkUrl = artworkUrl,
)

/**
 * New songs from the artists the user listens to. Metadata (title, artist, cover, release date)
 * comes from iTunes; playing a card searches NewPipe by name and streams the best match.
 */
object PlaylistFeed {
    private val _items = MutableStateFlow<List<FeedItem>>(emptyList())
    val items: StateFlow<List<FeedItem>> = _items.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private var lastKey: String? = null

    /** Only releases from roughly the last 18 months count as "new". */
    private const val MAX_AGE_DAYS = 540L
    private const val MAX_ARTISTS = 10
    private const val PER_ARTIST = 8
    private const val TOTAL = 40

    suspend fun refresh(artists: List<String>, known: Set<String>, force: Boolean = false) {
        val key = artists.joinToString("|")
        if (!force && key == lastKey && _items.value.isNotEmpty()) return
        if (_loading.value) return
        _loading.value = true
        try {
            val list = withContext(Dispatchers.IO) { fetch(artists, known) }
            _items.value = list
            lastKey = key
        } finally {
            _loading.value = false
        }
    }

    /** Matches a release to a NewPipe stream by name and plays it. False when nothing fits. */
    suspend fun play(vm: PlayerViewModel, item: FeedItem): Boolean {
        val match = resolveStream(item) ?: return false
        // Keep the iTunes metadata; the stream only supplies the audio.
        val song = match.copy(
            title = item.title,
            artist = item.artist,
            album = item.album.ifBlank { match.album },
            fileName = "${item.title} - ${item.artist}",
            artworkUrl = item.artworkUrl ?: match.artworkUrl,
        )
        withContext(Dispatchers.Main) { vm.play(song, listOf(song)) }
        return true
    }

    // ---- iTunes ----

    private fun fetch(artists: List<String>, known: Set<String>): List<FeedItem> {
        val cutoff = LocalDate.now().minusDays(MAX_AGE_DAYS).toString()
        val out = LinkedHashMap<String, FeedItem>()
        for (artist in artists.take(MAX_ARTISTS)) {
            val found = runCatching { searchArtist(artist) }.getOrDefault(emptyList())
            for (item in found.filter { it.releaseDate >= cutoff }.take(PER_ARTIST)) {
                val k = feedKey(item.artist, item.title)
                if (k !in known) out.putIfAbsent(k, item)
            }
        }
        return out.values.sortedByDescending { it.releaseDate }.take(TOTAL)
    }

    private fun searchArtist(artist: String): List<FeedItem> {
        val q = URLEncoder.encode(artist, "UTF-8")
        val results = JSONObject(
            get("https://itunes.apple.com/search?term=$q&entity=song&attribute=artistTerm&limit=25")
        ).getJSONArray("results")
        val want = tokens(artist)
        val list = mutableListOf<FeedItem>()
        for (k in 0 until results.length()) {
            val o = results.getJSONObject(k)
            val name = o.optString("artistName")
            val have = tokens(name)
            if (want.isEmpty() || (want intersect have).size.toDouble() / want.size < 0.75) continue
            val title = o.optString("trackName")
            if (title.isBlank()) continue
            val date = o.optString("releaseDate").take(10)
            if (date.length != 10) continue
            val art = o.optString("artworkUrl100")
            list += FeedItem(
                trackId = o.optLong("trackId"),
                title = title,
                artist = name,
                album = o.optString("collectionName"),
                artworkUrl = if (art.isBlank()) null else art.replace("100x100", "400x400"),
                releaseDate = date,
                durationMs = o.optLong("trackTimeMillis"),
            )
        }
        return list.sortedByDescending { it.releaseDate }
    }

    // ---- NewPipe match ----

    private suspend fun resolveStream(item: FeedItem): Song? = withContext(Dispatchers.IO) {
        val results = runCatching { NewPipeSupport.search("${item.artist} ${item.title}") }
            .getOrDefault(emptyList())
        val wantTitle = tokens(brackets.replace(item.title, "")).ifEmpty { tokens(item.title) }
        val wantArtist = tokens(item.artist)
        if (wantTitle.isEmpty()) return@withContext null

        var best: Song? = null
        var bestScore = 0.0
        for (s in results) {
            val have = tokens(s.title + " " + s.artist)
            val titleCoverage = (wantTitle intersect have).size.toDouble() / wantTitle.size
            if (titleCoverage < 0.6) continue
            var score = titleCoverage
            if ((wantArtist intersect have).isNotEmpty()) score += 0.5
            if (item.durationMs > 0 && s.durationMs > 0) {
                val diff = abs(item.durationMs - s.durationMs)
                if (diff <= 10_000) score += 0.5 else if (diff > 40_000) score -= 0.5
            }
            if (score > bestScore) {
                bestScore = score
                best = s
            }
        }
        best
    }

    // ---- text helpers ----

    private val noise = setOf("feat", "ft", "featuring", "with", "prod", "official", "audio", "video", "lyrics", "lyric")
    private val brackets = Regex("""\s*[(\[{][^)\]}]*[)\]}]""")
    private val nonWord = Regex("""[^\p{L}\p{N}]+""")
    private val marks = Regex("""\p{M}+""")

    private fun tokens(s: String): Set<String> =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
            .replace(marks, "")
            .replace(nonWord, " ")
            .split(' ')
            .filter { it.isNotEmpty() && it !in noise }
            .toSet()

    /** Same song, any spelling: used to hide releases the user already has. */
    fun feedKey(artist: String, title: String): String =
        tokens(artist).sorted().joinToString(" ") + "|" +
            tokens(brackets.replace(title, "")).sorted().joinToString(" ")

    private fun get(u: String): String {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "Test1Player/0.2")
        return try {
            if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
            c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}

// ---------------------------------------------------------------------------------------------
// UI: the "New releases" shelf
// ---------------------------------------------------------------------------------------------

/**
 * Shelf of new releases. Artists come from [extraArtists] first (the user's most played), then
 * from the artists in their playlists.
 */
@Composable
fun PlaylistFeedSection(
    vm: PlayerViewModel,
    songById: Map<Long, Song>,
    playlists: List<Playlist>,
    title: String = "New releases",
    extraArtists: List<String> = emptyList(),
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

    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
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
        when {
            artists.isEmpty() -> FeedHint("Play some songs and new releases from your artists show up here.")
            feed.isEmpty() && loading -> FeedHint("Looking for new releases…")
            feed.isEmpty() -> FeedHint("Nothing new from your artists right now.")
            else -> LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(feed, key = { it.trackId }) { item ->
                    FeedCard(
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
    }
}

@Composable
private fun FeedHint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun FeedCard(item: FeedItem, resolving: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 500f),
        label = "feed_press",
    )
    val song = remember(item.trackId) { item.asSong() }
    val art = rememberArtwork(song, item.artworkUrl, 400)

    Column(
        Modifier
            .width(140.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clickable(interactionSource = source, indication = null, onClick = onClick),
    ) {
        Box(
            Modifier
                .size(140.dp)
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
        }
        Text(
            item.title,
            modifier = Modifier.padding(top = 8.dp),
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
