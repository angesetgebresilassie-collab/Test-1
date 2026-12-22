package com.test1.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.sample

private enum class HomeTab(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Filled.Home),
    Albums("Albums", Icons.Filled.Album),
    Artists("Artists", Icons.Filled.Person),
    Playlists("Playlists", Icons.Filled.QueueMusic),
    // Not in the nav bar: opened from the avatar button in the top-right corner.
    Account("Account", Icons.Filled.AccountCircle),
}

private data class AlbumItem(val id: Long, val name: String, val artist: String, val songs: List<Song>)
private data class ArtistItem(val name: String, val songs: List<Song>)
private data class DetailData(
    val title: String,
    val subtitle: String,
    val meta: String,
    val songs: List<Song>,
    val playlistId: String?,
    val numbered: Boolean,
)

/**
 * The whole library as the lists show it, built on a background thread (see Home).
 * [songs] is every song (search uses it); [albums] and [artists] only group the songs that were
 * NOT downloaded by the app, because downloaded songs live in search and the "Local" playlist.
 */
private data class Library(
    val songs: List<Song>,
    val albums: List<AlbumItem>,
    val artists: List<ArtistItem>,
    val songById: Map<Long, Song>,
) {
    companion object {
        val Empty = Library(emptyList(), emptyList(), emptyList(), emptyMap())
    }
}

private sealed interface Detail {
    data class AlbumD(val id: Long) : Detail
    data class ArtistD(val name: String) : Detail
    data class PlaylistD(val id: String) : Detail
    /** The songs the user liked (opened from the Playlists tab). */
    object LikedD : Detail
}

private sealed interface Dlg {
    data class SongMenu(val song: Song, val playlistId: String?) : Dlg
    data class Pick(val songs: List<Song>) : Dlg
    data class NewPlaylist(val songs: List<Song>) : Dlg
    data class RenamePlaylist(val id: String, val name: String) : Dlg
}

/** Name of the playlist that holds every song downloaded by the app. */
private const val LOCAL_PLAYLIST = "Local"

private fun metaOf(list: List<Song>): String {
    val minutes = list.sumOf { it.durationMs } / 60_000
    return "${list.size} songs · $minutes min"
}

/** The song to take cover art from: the first one that already has looked-up artwork. */
private fun List<Song>.coverSong(): Song? = firstOrNull { it.artworkUrl != null } ?: firstOrNull()

/** Mochy's default theme colour: used until a song plays or a background colour is known. */
private val MochyDefaultAccent = Color(0xFF8E8E8E)

/**
 * Dark scheme taken from Mochy Music's Theme.kt: pure black background, #1A1A1A surface variant,
 * #2C2C2C containers, light grey text. Primary / containers follow the colour of the playing track
 * (Mochy tints its player and detail pages from the cover in the same way).
 */
private fun musicScheme(accent: Color): ColorScheme {
    val onAccent = if (accent.luminance() > 0.52f) Color(0xFF0A0A0F) else Color.White
    val baseBg = Color(0xFF07070B)
    val baseSurface = Color(0xFF14151C)
    val container = Color(0xFF23242E)
    val tertiary = hueShift(accent, 42f)
    return darkColorScheme(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = lerp(container, accent, 0.36f),
        onPrimaryContainer = Color.White,
        secondary = lerp(Color(0xFFC2C6D0), accent, 0.18f),
        onSecondary = Color(0xFF0A0A0F),
        secondaryContainer = lerp(container, accent, 0.22f),
        onSecondaryContainer = Color.White,
        tertiary = tertiary,
        onTertiary = if (tertiary.luminance() > 0.52f) Color(0xFF0A0A0F) else Color.White,
        tertiaryContainer = lerp(container, tertiary, 0.28f),
        onTertiaryContainer = Color.White,
        background = baseBg,
        onBackground = Color.White,
        surface = baseBg,
        onSurface = Color.White,
        surfaceVariant = baseSurface,
        onSurfaceVariant = Color(0xFFB4B8C4),
        surfaceTint = accent,
        surfaceContainerLow = Color(0xFF0C0D12),
        surfaceContainer = lerp(Color(0xFF12131A), accent, 0.04f),
        surfaceContainerHigh = lerp(Color(0xFF1A1B24), accent, 0.06f),
        surfaceContainerHighest = lerp(container, accent, 0.08f),
        outline = Color(0xFF7B7F8D),
        outlineVariant = Color(0xFF2C2E3A),
    )
}

@OptIn(FlowPreview::class)
@Composable
fun Home(vm: PlayerViewModel, granted: Boolean, onGrant: () -> Unit, onOpenSettings: () -> Unit) {
    val rawSongs by vm.songs.collectAsState()
    val st by vm.state.collectAsState()
    val playlists by vm.playlists.collectAsState()
    val loaded by vm.loaded.collectAsState()
    val scanning by vm.scanning.collectAsState()
    val online by vm.online.collectAsState()

    // Songs as shown in the lists (title / artist / artwork from the file-name lookup once it
    // arrives), plus the album and artist groupings. This is a lot of mapping, grouping and
    // sorting on a big library, and the lookup publishes new results every couple of seconds, so it
    // runs on a background thread and sampling keeps it from re-running on every single result.
    // Doing it on the main thread was a source of stutter while scrolling during the lookup.
    // Streamed songs that were added to playlists are only added to songById, so playlists can
    // show and play them; they never appear in the library lists.
    val libraryFlow = remember(vm) {
        combine(
            vm.songs,
            vm.found.sample(1500).onStart { emit(vm.found.value) },
            vm.savedStreams,
        ) { raw, found, saved ->
            val songs = raw.map { s ->
                val m = found[s.id]
                if (m == null) s else s.copy(
                    title = m.title.ifBlank { s.title },
                    artist = m.artist.ifBlank { s.artist },
                    artworkUrl = m.artworkUrl,
                )
            }
            // Downloaded songs are left out of the browse lists: they show up in search and in
            // the "Local" playlist only.
            val browse = songs.filter { !it.downloaded }
            val albums = browse.groupBy { it.albumId }.map { (id, list) ->
                AlbumItem(id, list.first().album, list.first().artist, list.sortedBy { it.track % 1000 })
            }.sortedBy { it.name.lowercase() }
            val artists = browse.groupBy { it.artist }
                .map { (name, list) -> ArtistItem(name, list) }
                .sortedBy { it.name.lowercase() }
            Library(songs, albums, artists, saved + songs.associateBy { it.id })
        }.flowOn(Dispatchers.Default)
    }
    val library by libraryFlow.collectAsState(initial = Library.Empty)
    val songs = library.songs
    val albums = library.albums
    val artists = library.artists
    val songById = library.songById

    // Likes: persisted by LikedSongs; the liked list is whatever liked songs can be resolved.
    val context = LocalContext.current
    remember(context) { LikedSongs.init(context) }
    val likedKeys by LikedSongs.keys.collectAsState()
    val likedSongs = remember(songById, likedKeys) {
        songById.values.filter { LikedSongs.keyOf(it) in likedKeys }.sortedBy { it.title.lowercase() }
    }

    // The feed's artists: the ones with the most songs in the whole library.
    val topArtists = remember(songs) {
        songs.groupingBy { it.artist }.eachCount().entries
            .filter { !it.key.equals("Unknown artist", ignoreCase = true) }
            .sortedByDescending { it.value }
            .take(6)
            .map { it.key }
    }

    // The "Local" playlist always holds every song downloaded by the app. It is created when the
    // first download exists and topped up when new ones arrive.
    val downloadedIds = remember(songs) { songs.filter { it.downloaded }.map { it.id } }
    val localPlaylist = playlists.firstOrNull { it.name.equals(LOCAL_PLAYLIST, ignoreCase = true) }
    LaunchedEffect(downloadedIds, localPlaylist?.id, localPlaylist?.songIds) {
        if (downloadedIds.isEmpty()) return@LaunchedEffect
        val local = localPlaylist
        if (local == null) {
            vm.createPlaylist(LOCAL_PLAYLIST, downloadedIds)
        } else {
            val missing = downloadedIds.filter { it !in local.songIds }
            if (missing.isNotEmpty()) vm.addAllToPlaylist(local.id, missing)
        }
    }

    // Blur source for the floating nav bar, and its scroll-aware label state.
    val hazeState = rememberHazeState()
    val navScroll = rememberNuvioNavBarScrollState()
    // Small decode + off-main-thread colour extraction: changing song no longer stalls the UI.
    val art = rememberArtwork(st.current, st.metadata?.artworkUrl, 96)
    val accent = rememberArtAccent(art)

    // Account: the user's avatar and background (blur is read inside AppBackground itself).
    val account: AccountViewModel = viewModel()
    val avatarPath by account.avatarPath.collectAsState()
    val backgroundPath by account.backgroundPath.collectAsState()
    val navMode by account.navMode.collectAsState()
    val avatarImage = rememberFileImage(avatarPath, 512)
    val backgroundImage = rememberFileImage(backgroundPath, 1600)
    val backgroundAccent = rememberBackgroundAccent(backgroundImage)

    // Nav bar mode: Tucked / Expanded pin the labels; Auto leaves it to scrolling (see nestedScroll below).
    LaunchedEffect(navMode) {
        if (navMode == NavMode.Tucked) navScroll.collapse() else navScroll.expand()
    }

    // The whole UI follows the colour of the track that is playing. Until a song plays (or if its
    // artwork is greyscale) it uses the colour of the user's background, then Mochy's default grey
    // as a last resort.
    // Not animated here on purpose: animating it would recompose the entire screen every frame.
    // The nav bar and mini player fade the colour locally instead.
    val accentColor = accent ?: backgroundAccent ?: MochyDefaultAccent
    val scheme = remember(accentColor) { musicScheme(accentColor) }

    var tab by remember { mutableStateOf(HomeTab.Home) }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<Detail?>(null) }
    var dialog by remember { mutableStateOf<Dlg?>(null) }
    var nowPlayingOpen by remember { mutableStateOf(false) }
    val lastDetail = remember { mutableStateOf<Detail?>(null) }
    if (detail != null) lastDetail.value = detail
    val lastSong = remember { mutableStateOf<Song?>(null) }
    st.current?.let { lastSong.value = it }

    val q = query.trim()

    // Streamed songs (NewPipe) are searched while the search page is open; leaving it clears them.
    LaunchedEffect(q, searching) { vm.searchOnline(if (searching) q else "") }

    val shownSongs = remember(songs, q) {
        if (q.isEmpty()) songs
        else songs.filter { it.title.contains(q, true) || it.artist.contains(q, true) || it.album.contains(q, true) }
    }
    val shownAlbums = remember(albums, q) {
        if (q.isEmpty()) albums else albums.filter { it.name.contains(q, true) || it.artist.contains(q, true) }
    }
    val shownArtists = remember(artists, q) {
        if (q.isEmpty()) artists else artists.filter { it.name.contains(q, true) }
    }
    val shownPlaylists = remember(playlists, q) {
        if (q.isEmpty()) playlists else playlists.filter { it.name.contains(q, true) }
    }

    val bottomPad = if (st.current != null) 280.dp else 140.dp

    fun resolve(d: Detail): DetailData? = when (d) {
        is Detail.AlbumD -> albums.firstOrNull { it.id == d.id }
            ?.let { DetailData(it.name, it.artist, metaOf(it.songs), it.songs, null, true) }
        is Detail.ArtistD -> artists.firstOrNull { it.name == d.name }?.let {
            val albumCount = it.songs.map { s -> s.albumId }.distinct().size
            DetailData(it.name, "$albumCount albums", metaOf(it.songs), it.songs, null, false)
        }
        is Detail.PlaylistD -> playlists.firstOrNull { it.id == d.id }?.let { p ->
            val list = p.songIds.mapNotNull { songById[it] }
            DetailData(p.name, "Playlist", metaOf(list), list, p.id, false)
        }
        is Detail.LikedD -> DetailData("Liked songs", "Your favourites", metaOf(likedSongs), likedSongs, null, false)
    }

    fun toggleSearch() {
        searching = !searching
        if (!searching) query = ""
    }

    BackHandler(enabled = detail != null) { detail = null }
    BackHandler(enabled = searching) { toggleSearch() }

    MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        CompositionLocalProvider(LocalAccent provides accentColor) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Box(Modifier.fillMaxSize()) {
                    // Everything the floating nav bar blurs (background, lists, detail page) lives in
                    // this box; in Auto mode it also feeds the bar's scroll-aware labels.
                    Box(
                        Modifier
                            .fillMaxSize()
                            .hazeSource(hazeState)
                            .then(
                                if (navMode == NavMode.Auto) Modifier.nestedScroll(navScroll.nestedScrollConnection)
                                else Modifier
                            )
                    ) {
                        // The user's background image (pre-blurred) or the plain dark colour.
                        AppBackground(backgroundImage, account)

                        // Main content (kept composed with smooth scale-back parallax while a detail page is open).
                        val mainAlpha by animateFloatAsState(
                            targetValue = if (detail != null) 0f else 1f,
                            animationSpec = tween(220),
                            label = "main_alpha",
                        )
                        val mainScale by animateFloatAsState(
                            targetValue = if (detail != null) 0.94f else 1f,
                            animationSpec = spring(dampingRatio = 0.8f, stiffness = 360f),
                            label = "main_scale",
                        )
                        Column(
                            Modifier
                                .fillMaxSize()
                                .statusBarsPadding()
                                .graphicsLayer {
                                    alpha = mainAlpha
                                    scaleX = mainScale
                                    scaleY = mainScale
                                }
                        ) {
                            Header(
                                title = if (searching) "Search" else tab.label,
                                searching = searching,
                                query = query,
                                scanning = scanning,
                                showRefresh = searching || tab != HomeTab.Account,
                                avatar = avatarImage,
                                onAccountPage = tab == HomeTab.Account && !searching,
                                onQuery = { query = it },
                                onRefresh = vm::rescan,
                                onAccount = {
                                    detail = null
                                    if (searching) toggleSearch()
                                    tab = if (tab == HomeTab.Account) HomeTab.Home else HomeTab.Account
                                },
                            )
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                when {
                                    // The Account page works without music access or a library.
                                    tab == HomeTab.Account && !(searching && q.isNotEmpty()) -> AccountScreen(
                                        vm = account,
                                        avatar = avatarImage,
                                        background = backgroundImage,
                                        bottomPad = bottomPad,
                                    )
                                    // Search comes before the library checks so streamed results
                                    // also work with an empty library or without music access.
                                    searching && q.isNotEmpty() -> SearchResults(
                                        query = q,
                                        songs = shownSongs,
                                        online = online,
                                        albums = shownAlbums,
                                        artists = shownArtists,
                                        playlists = shownPlaylists,
                                        songById = songById,
                                        st = st,
                                        bottomPad = bottomPad,
                                        onPlay = { vm.play(it, if (it.isStreamed) online else shownSongs) },
                                        onMenu = { dialog = Dlg.SongMenu(it, null) },
                                        onAlbum = { detail = Detail.AlbumD(it.id) },
                                        onArtist = { detail = Detail.ArtistD(it.name) },
                                        onPlaylist = { detail = Detail.PlaylistD(it.id) },
                                    )
                                    !granted -> MessageCard(
                                        "Allow access to your music",
                                        "The player needs permission to read audio files on this device. Nothing leaves your phone.",
                                        icon = Icons.Rounded.LibraryMusic,
                                    ) {
                                        Button(onClick = onGrant, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                                            Text("Allow access")
                                        }
                                        OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                                            Text("Open app settings")
                                        }
                                    }
                                    // Also covers the moment between the songs loading and the
                                    // background thread finishing the lists (songs still empty).
                                    !loaded || (scanning && songs.isEmpty()) || (songs.isEmpty() && rawSongs.isNotEmpty()) -> MessageCard(
                                        "Looking for your music…",
                                        "Reading your device's media library.",
                                        icon = Icons.Rounded.GraphicEq,
                                    ) {
                                        CircularProgressIndicator(strokeWidth = 3.dp)
                                    }
                                    songs.isEmpty() -> MessageCard(
                                        "No music found",
                                        "Nothing playable showed up in the media library. If you just copied songs onto the phone, tap rescan so Android indexes them.",
                                        icon = Icons.Rounded.MusicNote,
                                    ) {
                                        Button(onClick = { vm.rescan() }, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text("Rescan storage")
                                        }
                                    }
                                    else -> AnimatedContent(
                                        targetState = tab,
                                        transitionSpec = {
                                            val forward = targetState.ordinal >= initialState.ordinal
                                            val enterSlide = slideInHorizontally(spring(dampingRatio = 0.85f, stiffness = 420f)) {
                                                if (forward) it / 14 else -it / 14
                                            }
                                            val exitSlide = slideOutHorizontally(tween(180)) {
                                                if (forward) -it / 18 else it / 18
                                            }
                                            (enterSlide + fadeIn(tween(220))) togetherWith (exitSlide + fadeOut(tween(140)))
                                        },
                                        label = "tab",
                                    ) { t ->
                                        when (t) {
                                            // The feed: new releases only.
                                            HomeTab.Home -> NewReleasesFeed(
                                                vm = vm,
                                                songById = songById,
                                                playlists = playlists,
                                                extraArtists = topArtists,
                                                bottomPad = bottomPad,
                                            )
                                            HomeTab.Albums -> AlbumGrid(shownAlbums, bottomPad) { detail = Detail.AlbumD(it.id) }
                                            HomeTab.Artists -> ArtistList(shownArtists, bottomPad) { detail = Detail.ArtistD(it.name) }
                                            HomeTab.Playlists -> PlaylistList(
                                                playlists = shownPlaylists,
                                                songById = songById,
                                                likedCount = likedSongs.size,
                                                bottomPad = bottomPad,
                                                onNew = { dialog = Dlg.NewPlaylist(emptyList()) },
                                                onLiked = { detail = Detail.LikedD },
                                                onOpen = { detail = Detail.PlaylistD(it.id) },
                                            )
                                            // Shown by the first branch of the `when` above.
                                            HomeTab.Account -> Unit
                                        }
                                    }
                                }
                            }
                        }

                        // Album / artist / playlist page.
                        AnimatedVisibility(
                            visible = detail != null,
                            enter = fadeIn(tween(250)) + slideInVertically(tween(350)) { it / 8 },
                            exit = fadeOut(tween(200)),
                        ) {
                            val data = lastDetail.value?.let { resolve(it) }
                            if (data != null) {
                                DetailScreen(
                                    data = data,
                                    st = st,
                                    bottomPad = bottomPad,
                                    onBack = { detail = null },
                                    onPlay = { vm.play(it, data.songs) },
                                    onPlayAll = { vm.playAll(data.songs) },
                                    onShuffle = { vm.shuffleAll(data.songs) },
                                    onAddAll = { dialog = Dlg.Pick(data.songs) },
                                    onMenu = { dialog = Dlg.SongMenu(it, data.playlistId) },
                                    onDelete = data.playlistId?.let { id ->
                                        {
                                            vm.deletePlaylist(id)
                                            detail = null
                                        }
                                    },
                                    onRename = data.playlistId?.let { id ->
                                        { dialog = Dlg.RenamePlaylist(id, data.title) }
                                    },
                                )
                            }
                        }
                    }

                    // Mini player (slides up when a song starts), then the Nuvio floating nav bar.
                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 12.dp),
                    ) {
                        AnimatedVisibility(
                            visible = st.current != null,
                            enter = slideInVertically(spring(dampingRatio = 0.75f, stiffness = 380f)) { it } +
                                fadeIn(tween(200)),
                            exit = slideOutVertically(tween(220)) { it } + fadeOut(tween(160)),
                        ) {
                            lastSong.value?.let { song ->
                                Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) {
                                    MiniPlayer(song, st, vm) { nowPlayingOpen = true }
                                }
                            }
                        }
                        BottomBar(
                            selected = tab,
                            searching = searching,
                            hazeState = hazeState,
                            scrollState = navScroll,
                            onTab = {
                                tab = it
                                detail = null
                                if (searching) toggleSearch()
                            },
                            onSearch = {
                                detail = null
                                toggleSearch()
                            },
                        )
                    }

                    // Full-screen player.
                    AnimatedVisibility(
                        visible = nowPlayingOpen && st.current != null,
                        enter = slideInVertically(tween(450)) { it } + fadeIn(tween(450)),
                        exit = slideOutVertically(tween(350)) { it } + fadeOut(tween(350)),
                    ) {
                        st.current?.let { song ->
                            NowPlayingScreen(song, st, vm) { nowPlayingOpen = false }
                        }
                    }

                    // Bottom sheets: song menu, playlist picker, new / rename playlist.
                    dialog?.let { d ->
                        DialogHost(
                            dialog = d,
                            playlists = playlists,
                            vm = vm,
                            onDismiss = { dialog = null },
                            onSwitch = { dialog = it },
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Header, search, bottom bar
// ---------------------------------------------------------------------------------------------

@Composable
private fun Header(
    title: String,
    searching: Boolean,
    query: String,
    scanning: Boolean,
    showRefresh: Boolean,
    avatar: ImageBitmap?,
    onAccountPage: Boolean,
    onQuery: (String) -> Unit,
    onRefresh: () -> Unit,
    onAccount: () -> Unit,
) {
    val accent = LocalAccent.current
    Column(Modifier.padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            AnimatedContent(
                targetState = title,
                modifier = Modifier.weight(1f),
                transitionSpec = {
                    (slideInVertically(spring(dampingRatio = 0.78f, stiffness = 380f)) { it / 2 } + fadeIn(tween(200))) togetherWith
                        (slideOutVertically(tween(150)) { -it / 2 } + fadeOut(tween(120)))
                },
                label = "header_title",
            ) { t ->
                Text(
                    t,
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White,
                    maxLines = 1,
                )
            }
            if (showRefresh) {
                FrostedCircleButton(onClick = onRefresh, size = 40.dp) {
                    RefreshIcon(scanning)
                }
            }
            // Account button in the top-right corner with subtle accent halo when open.
            Box(
                Modifier
                    .padding(start = 8.dp)
                    .size(40.dp)
                    .bouncyClickable(0.90f, ripple = false, onClick = onAccount)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .then(
                        if (onAccountPage) Modifier.border(2.dp, accent, CircleShape)
                        else Modifier.glassRim(20.dp, topAlpha = 0.24f, bottomAlpha = 0.06f)
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (avatar != null) {
                    Image(
                        bitmap = avatar,
                        contentDescription = "Account",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Icon(
                        Icons.Filled.Person,
                        contentDescription = "Account",
                        modifier = Modifier.size(22.dp),
                        tint = Color.White.copy(alpha = 0.85f),
                    )
                }
            }
        }
        AnimatedVisibility(visible = searching) {
            SearchField(query, onQuery)
        }
    }
}

/** Spins while the library is being rescanned. The transition only exists while scanning. */
@Composable
private fun RefreshIcon(scanning: Boolean) {
    if (scanning) {
        val transition = rememberInfiniteTransition(label = "rescan_spin")
        val angle by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
            label = "rescan_angle",
        )
        Icon(
            Icons.Filled.Refresh,
            contentDescription = "Rescanning",
            tint = Color.White,
            modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = angle },
        )
    } else {
        Icon(
            Icons.Filled.Refresh,
            contentDescription = "Rescan",
            tint = Color.White,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    TextField(
        value = query,
        onValueChange = onQuery,
        singleLine = true,
        placeholder = { Text("Songs, albums, artists, playlists") },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQuery("") }) {
                    Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                }
            }
        } else null,
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.White.copy(alpha = 0.12f),
            unfocusedContainerColor = Color.White.copy(alpha = 0.08f),
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .glassRim(99.dp, topAlpha = 0.24f, bottomAlpha = 0.06f)
            .focusRequester(focus),
    )
}

/**
 * Nuvio's floating jelly nav bar (see JellyNavBar.kt), unchanged. Two things keep it cheap:
 * the item list is remembered (it only changes when the selection does, so Home recomposing
 * no longer rebuilds the bar), and the accent colour fades in here, so only the bar
 * recomposes during the fade instead of the whole screen.
 *
 * The Account page is not a tab here (it lives behind the avatar button), so no item is
 * highlighted while it is open.
 */
@Composable
private fun BottomBar(
    selected: HomeTab,
    searching: Boolean,
    hazeState: HazeState,
    scrollState: NuvioNavBarScrollState,
    onTab: (HomeTab) -> Unit,
    onSearch: () -> Unit,
) {
    val latestOnTab by rememberUpdatedState(onTab)
    val latestOnSearch by rememberUpdatedState(onSearch)
    val items = remember(selected, searching) {
        HomeTab.values().filter { it != HomeTab.Account }.map { t ->
            FloatingNavigationItem(
                label = t.label,
                selected = !searching && t == selected,
                onClick = { latestOnTab(t) },
                icon = t.icon,
            )
        } + FloatingNavigationItem(
            label = "Search",
            selected = searching,
            onClick = { latestOnSearch() },
            icon = Icons.Filled.Search,
        )
    }
    val accent by animateColorAsState(LocalAccent.current, tween(600), label = "nav_accent")
    CompositionLocalProvider(LocalAccent provides accent) {
        FloatingNavigationBar(
            items = items,
            scrollState = scrollState,
            hazeState = hazeState,
        )
    }
}

@Composable
private fun MessageCard(
    title: String,
    body: String,
    icon: ImageVector? = null,
    actions: @Composable ColumnScope.() -> Unit,
) {
    val accent = LocalAccent.current
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Card(
            modifier = Modifier.fillMaxWidth().glassRim(30.dp, topAlpha = 0.22f, bottomAlpha = 0.05f),
            shape = RoundedCornerShape(30.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f)),
        ) {
            Column(
                Modifier.padding(26.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (icon != null) {
                    Box(
                        Modifier
                            .size(60.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(accent.copy(alpha = 0.22f))
                            .glassRim(20.dp, topAlpha = 0.28f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            icon,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                }
                Text(
                    title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                )
                Text(
                    body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(4.dp))
                actions()
            }
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth().padding(top = 32.dp, start = 16.dp, end = 16.dp),
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

// ---------------------------------------------------------------------------------------------
// Shared pieces: list row
// ---------------------------------------------------------------------------------------------

/** Material list item for detail pages. Every song row has a like heart before the ⋮ menu. */
@Composable
private fun TrackRow(
    song: Song,
    index: Int?,
    subtitle: String?,
    isCurrent: Boolean,
    isPlaying: Boolean = true,
    onClick: () -> Unit,
    onMenu: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val container = if (isCurrent) primary.copy(alpha = 0.16f) else Color.Transparent
    val rowMod = Modifier
        .padding(horizontal = 6.dp, vertical = 2.dp)
        .clip(RoundedCornerShape(18.dp))
        .background(container)
        .then(if (isCurrent) Modifier.glassRim(18.dp, topAlpha = 0.24f, bottomAlpha = 0.04f) else Modifier)
        .bouncyClickable(0.97f, onClick = onClick)

    ListItem(
        headlineContent = {
            Text(
                song.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                color = if (isCurrent) lerp(primary, Color.White, 0.35f) else Color.White,
            )
        },
        supportingContent = if (subtitle != null) {
            {
                Text(
                    subtitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (isCurrent) Color.White.copy(alpha = 0.72f) else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else null,
        leadingContent = {
            if (index != null) {
                Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
                    if (isCurrent) {
                        EqualizerBars(
                            playing = isPlaying,
                            color = lerp(primary, Color.White, 0.25f),
                            modifier = Modifier.size(width = 16.dp, height = 14.dp),
                        )
                    } else {
                        Text(
                            "$index",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            } else {
                val art = rememberArtwork(song, song.artworkUrl, 160)
                Box(Modifier.size(48.dp)) {
                    ArtworkBox(art, Modifier.fillMaxSize(), 12.dp)
                    if (isCurrent) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.Black.copy(alpha = 0.45f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            EqualizerBars(
                                playing = isPlaying,
                                color = Color.White,
                                modifier = Modifier.size(width = 18.dp, height = 16.dp),
                            )
                        }
                    }
                }
            }
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LikeButton(song, iconSize = 22.dp)
                IconButton(onClick = onMenu) {
                    Icon(
                        Icons.Filled.MoreVert,
                        contentDescription = "More",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = rowMod,
    )
}

// ---------------------------------------------------------------------------------------------
// Tabs
// ---------------------------------------------------------------------------------------------

/** Expressive album grid: rounded glass-rimmed covers with crisp bold captions. */
@Composable
private fun AlbumGrid(albums: List<AlbumItem>, bottomPad: Dp, onOpen: (AlbumItem) -> Unit) {
    if (albums.isEmpty()) {
        EmptyHint("No matching albums")
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = bottomPad),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        items(albums, key = { it.id }) { album ->
            val cover = album.songs.coverSong()
            val art = rememberArtwork(cover, cover?.artworkUrl, 400)
            Column(
                Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .bouncyClickable(0.95f) { onOpen(album) },
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .shadow(12.dp, RoundedCornerShape(20.dp), clip = false, ambientColor = Color.Black, spotColor = Color.Black)
                        .glassRim(20.dp, topAlpha = 0.18f, bottomAlpha = 0.04f),
                ) {
                    ArtworkBox(art, Modifier.fillMaxSize(), 20.dp)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    album.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    album.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ArtistList(artists: List<ArtistItem>, bottomPad: Dp, onOpen: (ArtistItem) -> Unit) {
    LazyColumn(
        contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = bottomPad),
    ) {
        if (artists.isEmpty()) item(key = "empty") { EmptyHint("No matching artists") }
        items(artists, key = { it.name }) { artist ->
            ArtistRow(artist, onOpen)
        }
    }
}

@Composable
private fun ArtistRow(artist: ArtistItem, onOpen: (ArtistItem) -> Unit) {
    val cover = artist.songs.coverSong()
    val art = rememberArtwork(cover, cover?.artworkUrl, 160)
    ListItem(
        headlineContent = {
            Text(
                artist.name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Medium,
            )
        },
        supportingContent = { Text("${artist.songs.size} songs") },
        leadingContent = { ArtworkBox(art, Modifier.size(56.dp), 28.dp) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.bouncyClickable(0.97f) { onOpen(artist) },
    )
}

@Composable
private fun AlbumRow(album: AlbumItem, onOpen: (AlbumItem) -> Unit) {
    val cover = album.songs.coverSong()
    val art = rememberArtwork(cover, cover?.artworkUrl, 160)
    ListItem(
        headlineContent = {
            Text(
                album.name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Medium,
            )
        },
        supportingContent = {
            Text(album.artist, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        leadingContent = { ArtworkBox(art, Modifier.size(56.dp), 14.dp) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.bouncyClickable(0.97f) { onOpen(album) },
    )
}

@Composable
private fun PlaylistRow(playlist: Playlist, songById: Map<Long, Song>, onOpen: (Playlist) -> Unit) {
    val cover = playlist.songIds.mapNotNull { songById[it] }.coverSong()
    val art = rememberArtwork(cover, cover?.artworkUrl, 160)
    ListItem(
        headlineContent = {
            Text(
                playlist.name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Medium,
            )
        },
        supportingContent = { Text("${playlist.songIds.size} songs") },
        leadingContent = { ArtworkBox(art, Modifier.size(56.dp), 14.dp) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.bouncyClickable(0.97f) { onOpen(playlist) },
    )
}

@Composable
private fun PlaylistList(
    playlists: List<Playlist>,
    songById: Map<Long, Song>,
    likedCount: Int,
    bottomPad: Dp,
    onNew: () -> Unit,
    onLiked: () -> Unit,
    onOpen: (Playlist) -> Unit,
) {
    val accent = LocalAccent.current
    LazyColumn(
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 6.dp, bottom = bottomPad),
    ) {
        item(key = "featured") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Liked songs gradient hero tile
                Box(
                    Modifier
                        .weight(1f)
                        .height(116.dp)
                        .shadow(16.dp, RoundedCornerShape(24.dp), clip = false, ambientColor = Color(0xFFFF4D6D), spotColor = Color(0xFFFF4D6D))
                        .clip(RoundedCornerShape(24.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFFFF4D6D), Color(0xFFC9184A)),
                            ),
                        )
                        .glassRim(24.dp, topAlpha = 0.36f, bottomAlpha = 0.08f)
                        .bouncyClickable(0.95f, onClick = onLiked)
                        .padding(14.dp),
                ) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.Favorite, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                    Column(Modifier.align(Alignment.BottomStart)) {
                        Text(
                            "Liked songs",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                            maxLines = 1,
                        )
                        Text(
                            "$likedCount songs",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.85f),
                        )
                    }
                }
                // New playlist accent-tinted tile
                Box(
                    Modifier
                        .weight(1f)
                        .height(116.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    lerp(Color(0xFF1A1C26), accent, 0.34f),
                                    lerp(Color(0xFF13141C), accent, 0.14f),
                                ),
                            ),
                        )
                        .glassRim(24.dp, topAlpha = 0.26f, bottomAlpha = 0.06f)
                        .bouncyClickable(0.95f, onClick = onNew)
                        .padding(14.dp),
                ) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.28f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                    }
                    Column(Modifier.align(Alignment.BottomStart)) {
                        Text(
                            "New playlist",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                            maxLines = 1,
                        )
                        Text(
                            "Create a mix",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.72f),
                        )
                    }
                }
            }
        }
        if (playlists.isEmpty()) {
            item(key = "empty") {
                EmptyHint("Create a playlist, then add songs from the ⋮ menu on any song.")
            }
        }
        items(playlists, key = { it.id }) { playlist ->
            PlaylistRow(playlist, songById, onOpen)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Global search results
// ---------------------------------------------------------------------------------------------

@Composable
private fun SectionTitle(text: String, count: Int) {
    Text(
        "$text · $count",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 16.dp, bottom = 4.dp),
    )
}

/**
 * One list for everything: songs, albums, artists and playlists from the library matching the
 * query, plus streamed songs ([online]) shown in the same Songs list with the same rows.
 */
@Composable
private fun SearchResults(
    query: String,
    songs: List<Song>,
    online: List<Song>,
    albums: List<AlbumItem>,
    artists: List<ArtistItem>,
    playlists: List<Playlist>,
    songById: Map<Long, Song>,
    st: PlayerState,
    bottomPad: Dp,
    onPlay: (Song) -> Unit,
    onMenu: (Song) -> Unit,
    onAlbum: (AlbumItem) -> Unit,
    onArtist: (ArtistItem) -> Unit,
    onPlaylist: (Playlist) -> Unit,
) {
    val empty = songs.isEmpty() && online.isEmpty() && albums.isEmpty() && artists.isEmpty() && playlists.isEmpty()
    LazyColumn(
        contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 0.dp, bottom = bottomPad),
    ) {
        if (empty) {
            item(key = "none") { EmptyHint("No results for \"$query\"") }
        }
        if (songs.isNotEmpty() || online.isNotEmpty()) {
            item(key = "h_songs") { SectionTitle("Songs", songs.size + online.size) }
            items(songs.take(20), key = { "s${it.id}" }) { song ->
                TrackRow(
                    song = song,
                    index = null,
                    subtitle = song.artist,
                    isCurrent = st.current?.id == song.id,
                    isPlaying = st.playing,
                    onClick = { onPlay(song) },
                    onMenu = { onMenu(song) },
                )
            }
            items(online, key = { "o${it.id}" }) { song ->
                TrackRow(
                    song = song,
                    index = null,
                    subtitle = song.artist,
                    isCurrent = st.current?.id == song.id,
                    isPlaying = st.playing,
                    onClick = { onPlay(song) },
                    onMenu = { onMenu(song) },
                )
            }
        }
        if (albums.isNotEmpty()) {
            item(key = "h_albums") { SectionTitle("Albums", albums.size) }
            items(albums.take(10), key = { "al${it.id}" }) { album -> AlbumRow(album, onAlbum) }
        }
        if (artists.isNotEmpty()) {
            item(key = "h_artists") { SectionTitle("Artists", artists.size) }
            items(artists.take(10), key = { "ar${it.name}" }) { artist -> ArtistRow(artist, onArtist) }
        }
        if (playlists.isNotEmpty()) {
            item(key = "h_playlists") { SectionTitle("Playlists", playlists.size) }
            items(playlists, key = { "p${it.id}" }) { playlist -> PlaylistRow(playlist, songById, onPlaylist) }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Detail page (album / artist / playlist / liked songs)
// ---------------------------------------------------------------------------------------------

@Composable
private fun DetailScreen(
    data: DetailData,
    st: PlayerState,
    bottomPad: Dp,
    onBack: () -> Unit,
    onPlay: (Song) -> Unit,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onAddAll: () -> Unit,
    onMenu: (Song) -> Unit,
    onDelete: (() -> Unit)?,
    onRename: (() -> Unit)?,
) {
    val cover = data.songs.coverSong()
    val art = rememberArtwork(cover, cover?.artworkUrl, 640)
    val artAccent = rememberArtAccent(art)
    val washTarget = artAccent ?: MaterialTheme.colorScheme.primary
    val wash by animateColorAsState(washTarget, tween(550), label = "detail_wash")
    val bg = MaterialTheme.colorScheme.background

    Box(
        Modifier
            .fillMaxSize()
            .background(bg)
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        // Artwork-tinted ambient header wash fading smoothly into deep obsidian
        Box(
            Modifier
                .fillMaxWidth()
                .height(440.dp)
                .background(
                    Brush.verticalGradient(
                        0f to lerp(bg, wash, 0.42f),
                        0.55f to lerp(bg, wash, 0.14f),
                        1f to Color.Transparent,
                    ),
                ),
        )
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Box(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                FrostedCircleButton(onClick = onBack, size = 42.dp) {
                    Icon(
                        Icons.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = bottomPad),
            ) {
                item(key = "hero") {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier
                                .size(224.dp)
                                .shadow(26.dp, RoundedCornerShape(30.dp), clip = false, ambientColor = wash, spotColor = wash)
                                .glassRim(30.dp, topAlpha = 0.28f, bottomAlpha = 0.06f),
                        ) {
                            ArtworkBox(art, Modifier.fillMaxSize(), 30.dp)
                        }
                        Spacer(Modifier.height(18.dp))
                        Text(
                            data.title,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            data.subtitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(6.dp))
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.09f))
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Text(
                                data.meta,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.78f),
                            )
                        }
                        Spacer(Modifier.height(18.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val playSource = remember { MutableInteractionSource() }
                            val shuffleSource = remember { MutableInteractionSource() }
                            Button(
                                onClick = onPlayAll,
                                interactionSource = playSource,
                                modifier = Modifier.weight(1f).height(54.dp).pressScale(playSource, 0.96f),
                                shape = CircleShape,
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(22.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Play", fontWeight = FontWeight.Bold)
                            }
                            FilledTonalButton(
                                onClick = onShuffle,
                                interactionSource = shuffleSource,
                                modifier = Modifier.weight(1f).height(54.dp).pressScale(shuffleSource, 0.96f),
                                shape = CircleShape,
                            ) {
                                Icon(Icons.Filled.Shuffle, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Shuffle", fontWeight = FontWeight.SemiBold)
                            }
                            if (onRename != null) {
                                FrostedCircleButton(onClick = onRename, size = 50.dp) {
                                    Icon(Icons.Filled.Edit, contentDescription = "Rename playlist", tint = Color.White, modifier = Modifier.size(20.dp))
                                }
                            }
                            FrostedCircleButton(
                                onClick = onDelete ?: onAddAll,
                                size = 50.dp,
                                tint = if (onDelete != null) Color(0xFFFF5252).copy(alpha = 0.22f) else Color.White.copy(alpha = 0.12f),
                            ) {
                                Icon(
                                    if (onDelete != null) Icons.Filled.Delete else Icons.Filled.Add,
                                    contentDescription = if (onDelete != null) "Delete playlist" else "Add to playlist",
                                    tint = if (onDelete != null) Color(0xFFFF8A8A) else Color.White,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    }
                }
                if (data.songs.isEmpty()) {
                    item(key = "empty") { EmptyHint("No songs yet. Add some from the ⋮ menu on any song.") }
                }
                itemsIndexed(data.songs, key = { _, song -> song.id }) { i, song ->
                    TrackRow(
                        song = song,
                        index = if (data.numbered) i + 1 else null,
                        subtitle = if (data.numbered) null else song.artist,
                        isCurrent = st.current?.id == song.id,
                        isPlaying = st.playing,
                        onClick = { onPlay(song) },
                        onMenu = { onMenu(song) },
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Bottom sheets
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DialogHost(
    dialog: Dlg,
    playlists: List<Playlist>,
    vm: PlayerViewModel,
    onDismiss: () -> Unit,
    onSwitch: (Dlg) -> Unit,
) {
    val downloads by StreamDownloader.progress.collectAsState()
    val downloaded by StreamDownloader.done.collectAsState()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 18.dp)
        ) {
            when (dialog) {
                is Dlg.SongMenu -> {
                    val art = rememberArtwork(dialog.song, dialog.song.artworkUrl, 160)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ArtworkImage(art, 52.dp, 14.dp)
                        Column(Modifier.weight(1f)) {
                            Text(
                                dialog.song.title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                dialog.song.artist,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    Spacer(Modifier.height(6.dp))
                    MenuItem("Add to playlist", icon = Icons.Rounded.PlaylistAdd) {
                        onSwitch(Dlg.Pick(listOf(dialog.song)))
                    }
                    if (dialog.song.isStreamed) {
                        val progress = downloads[dialog.song.id]
                        val finished = dialog.song.id in downloaded
                        MenuItem(
                            text = when {
                                finished -> "Downloaded"
                                progress == null -> "Download"
                                progress < 0f -> "Downloading…"
                                else -> "Downloading… ${(progress * 100).toInt()}%"
                            },
                            icon = if (finished) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
                        ) {
                            if (progress == null && !finished) vm.download(dialog.song)
                            onDismiss()
                        }
                    }
                    if (dialog.playlistId != null) {
                        MenuItem("Move up in playlist", icon = Icons.Rounded.ArrowUpward) {
                            vm.moveInPlaylist(dialog.playlistId, dialog.song.id, -1)
                            onDismiss()
                        }
                        MenuItem("Move down in playlist", icon = Icons.Rounded.ArrowDownward) {
                            vm.moveInPlaylist(dialog.playlistId, dialog.song.id, 1)
                            onDismiss()
                        }
                        MenuItem(
                            "Remove from this playlist",
                            icon = Icons.Rounded.Delete,
                            destructive = true,
                        ) {
                            vm.removeFromPlaylist(dialog.playlistId, dialog.song.id)
                            onDismiss()
                        }
                    }
                }
                is Dlg.Pick -> {
                    Text(
                        "Add to playlist",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(8.dp))
                    Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                        playlists.forEach { p ->
                            val already = dialog.songs.all { it.id in p.songIds }
                            MenuItem(
                                text = p.name,
                                icon = if (already) Icons.Rounded.CheckCircle else Icons.Rounded.QueueMusic,
                            ) {
                                vm.addAllToPlaylist(p.id, dialog.songs.map { it.id })
                                onDismiss()
                            }
                        }
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), modifier = Modifier.padding(vertical = 4.dp))
                    MenuItem("New playlist…", icon = Icons.Rounded.Add) { onSwitch(Dlg.NewPlaylist(dialog.songs)) }
                }
                is Dlg.NewPlaylist -> NewPlaylistContent(dialog.songs, vm, onDismiss)
                is Dlg.RenamePlaylist -> RenamePlaylistContent(dialog.id, dialog.name, vm, onDismiss)
            }
        }
    }
}

@Composable
private fun MenuItem(
    text: String,
    icon: ImageVector? = null,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val fg = if (destructive) Color(0xFFFF6B6B) else Color.White
    ListItem(
        leadingContent = if (icon != null) {
            {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(
                            if (destructive) Color(0xFFFF5252).copy(alpha = 0.16f)
                            else Color.White.copy(alpha = 0.08f),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(20.dp))
                }
            }
        } else null,
        headlineContent = {
            Text(
                text,
                fontWeight = FontWeight.SemiBold,
                color = fg,
            )
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clip(RoundedCornerShape(18.dp)).bouncyClickable(0.97f, onClick = onClick),
    )
}

@Composable
private fun NewPlaylistContent(songs: List<Song>, vm: PlayerViewModel, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    Text(
        "New playlist",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
    )
    Spacer(Modifier.height(12.dp))
    OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        singleLine = true,
        label = { Text("Playlist name") },
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
    )
    Spacer(Modifier.height(14.dp))
    Button(
        onClick = {
            vm.createPlaylist(name, songs.map { it.id })
            onDismiss()
        },
        modifier = Modifier.fillMaxWidth().height(52.dp),
    ) {
        Text("Create")
    }
}

@Composable
private fun RenamePlaylistContent(id: String, current: String, vm: PlayerViewModel, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(current) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    Text(
        "Rename playlist",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
    )
    Spacer(Modifier.height(12.dp))
    OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        singleLine = true,
        label = { Text("Playlist name") },
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
    )
    Spacer(Modifier.height(14.dp))
    Button(
        onClick = {
            vm.renamePlaylist(id, name)
            onDismiss()
        },
        enabled = name.isNotBlank(),
        modifier = Modifier.fillMaxWidth().height(52.dp),
    ) {
        Text("Save")
    }
}
