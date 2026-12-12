package com.test1.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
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
    Songs("Songs", Icons.Filled.MusicNote),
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

/** The whole library as the lists show it, built on a background thread (see Home). */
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
}

private sealed interface Dlg {
    data class SongMenu(val song: Song, val playlistId: String?) : Dlg
    data class Pick(val songs: List<Song>) : Dlg
    data class NewPlaylist(val songs: List<Song>) : Dlg
    data class RenamePlaylist(val id: String, val name: String) : Dlg
}

private fun metaOf(list: List<Song>): String {
    val minutes = list.sumOf { it.durationMs } / 60_000
    return "${list.size} songs · $minutes min"
}

/** The song to take cover art from: the first one that already has looked-up artwork. */
private fun List<Song>.coverSong(): Song? = firstOrNull { it.artworkUrl != null } ?: firstOrNull()

/** Obsidian-style dark scheme (see ObsidianTheme.kt). */
private fun musicScheme(accent: Color): ColorScheme = obsidianScheme(accent)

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
            val albums = songs.groupBy { it.albumId }.map { (id, list) ->
                AlbumItem(id, list.first().album, list.first().artist, list.sortedBy { it.track % 1000 })
            }.sortedBy { it.name.lowercase() }
            val artists = songs.groupBy { it.artist }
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

    // The UI now uses Obsidian's purple accent. The track / background colours are still computed
    // (accent, backgroundAccent) so switching back is a one-line change:
    //   val accentColor = accent ?: backgroundAccent ?: LiquidBlue
    val accentColor = ObsColor.accent
    val scheme = remember(accentColor) { musicScheme(accentColor) }

    var tab by remember { mutableStateOf(HomeTab.Songs) }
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
    }

    fun toggleSearch() {
        searching = !searching
        if (!searching) query = ""
    }

    BackHandler(enabled = detail != null) { detail = null }
    BackHandler(enabled = searching) { toggleSearch() }

    MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography, shapes = ObsShapes) {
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

                        // Main content (kept composed but hidden while a detail page is open, so scroll positions survive).
                        Column(
                            Modifier
                                .fillMaxSize()
                                .statusBarsPadding()
                                .graphicsLayer { alpha = if (detail != null) 0f else 1f }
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
                                    tab = if (tab == HomeTab.Account) HomeTab.Songs else HomeTab.Account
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
                                    ) {
                                        Button(onClick = onGrant, shape = ObsButtonShape, modifier = Modifier.fillMaxWidth()) {
                                            Text("Allow access")
                                        }
                                        OutlinedButton(onClick = onOpenSettings, shape = ObsButtonShape, modifier = Modifier.fillMaxWidth()) {
                                            Text("Open app settings")
                                        }
                                    }
                                    // Also covers the moment between the songs loading and the
                                    // background thread finishing the lists (songs still empty).
                                    !loaded || (scanning && songs.isEmpty()) || (songs.isEmpty() && rawSongs.isNotEmpty()) -> MessageCard(
                                        "Looking for your music…",
                                        "Reading your device's media library.",
                                    ) {
                                        CircularProgressIndicator()
                                    }
                                    songs.isEmpty() -> MessageCard(
                                        "No music found",
                                        "Nothing playable showed up in the media library. If you just copied songs onto the phone, tap rescan so Android indexes them.",
                                    ) {
                                        Button(onClick = { vm.rescan() }, shape = ObsButtonShape, modifier = Modifier.fillMaxWidth()) {
                                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text("Rescan storage")
                                        }
                                    }
                                    else -> Crossfade(targetState = tab, animationSpec = tween(220), label = "tab") { t ->
                                        when (t) {
                                            HomeTab.Songs -> SongGrid(
                                                songs = shownSongs,
                                                st = st,
                                                bottomPad = bottomPad,
                                                onPlay = { vm.play(it, shownSongs) },
                                                onPlayAll = { vm.playAll(shownSongs) },
                                                onShuffle = { vm.shuffleAll(shownSongs) },
                                                onMenu = { dialog = Dlg.SongMenu(it, null) },
                                            )
                                            HomeTab.Albums -> AlbumGrid(shownAlbums, bottomPad) { detail = Detail.AlbumD(it.id) }
                                            HomeTab.Artists -> ArtistList(shownArtists, bottomPad) { detail = Detail.ArtistD(it.name) }
                                            HomeTab.Playlists -> PlaylistList(
                                                playlists = shownPlaylists,
                                                songById = songById,
                                                bottomPad = bottomPad,
                                                onNew = { dialog = Dlg.NewPlaylist(emptyList()) },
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

                    // Mini player (slides up when a song starts), then the flat Obsidian-style nav bar.
                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth(),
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
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                if (showRefresh) {
                    IconButton(onClick = onRefresh, modifier = Modifier.size(40.dp)) {
                        RefreshIcon(scanning)
                    }
                }
                // Account button in the top-right corner: shows the user's avatar.
                Box(
                    Modifier
                        .padding(start = 8.dp)
                        .size(32.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .then(
                            if (onAccountPage) Modifier.border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp))
                            else Modifier
                        )
                        .clickable(onClick = onAccount),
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
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            AnimatedVisibility(visible = searching) {
                SearchField(query, onQuery)
            }
        }
        // Obsidian's thin divider under the header.
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(ObsColor.border))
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
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.graphicsLayer { rotationZ = angle },
        )
    } else {
        Icon(
            Icons.Filled.Refresh,
            contentDescription = "Rescan",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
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
        shape = RoundedCornerShape(6.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .border(1.dp, ObsColor.border, RoundedCornerShape(6.dp))
            .focusRequester(focus),
    )
}

/**
 * Flat Obsidian-style mobile navbar: a secondary-background bar with a hairline on top, simple
 * icon + label items and the accent colour on the selected one. The Nuvio jelly bar
 * (JellyNavBar.kt) is no longer used here; the haze / scroll parameters are kept so Home's
 * call site did not change.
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
    val accent = MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxWidth().background(ObsColor.bgSecondary)) {
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(ObsColor.border))
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 4.dp),
        ) {
            HomeTab.values().filter { it != HomeTab.Account }.forEach { t ->
                ObsNavItem(
                    label = t.label,
                    icon = t.icon,
                    selected = !searching && t == selected,
                    accent = accent,
                    onClick = { onTab(t) },
                    modifier = Modifier.weight(1f),
                )
            }
            ObsNavItem(
                label = "Search",
                icon = Icons.Filled.Search,
                selected = searching,
                accent = accent,
                onClick = onSearch,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ObsNavItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tint by animateColorAsState(
        if (selected) accent else ObsColor.textMuted,
        tween(180),
        label = "nav_item_tint",
    )
    Column(
        modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Text(
            label,
            color = tint,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@Composable
private fun MessageCard(
    title: String,
    body: String,
    actions: @Composable ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = ObsCardShape,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            border = BorderStroke(1.dp, ObsColor.border),
        ) {
            Column(
                Modifier.padding(20.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Medium,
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
// Shared pieces: grid card, list row
// ---------------------------------------------------------------------------------------------

/**
 * Music card: the artwork fills the whole card, with a frosted (blurred) strip along the bottom
 * behind the title and artist so the text stays readable on any cover. The blur is pre-computed
 * once per cover (see ArtStrip.kt) instead of being a live blur, so it costs nothing per frame
 * while scrolling. Obsidian styling: 8dp corners and a 1dp border.
 */
@Composable
private fun MediaCard(
    art: ImageBitmap?,
    title: String,
    subtitle: String,
    highlighted: Boolean,
    onClick: () -> Unit,
    onMenu: (() -> Unit)? = null,
) {
    val primary = MaterialTheme.colorScheme.primary
    val source = remember { MutableInteractionSource() }
    val borderColor by animateColorAsState(
        targetValue = if (highlighted) primary else ObsColor.border,
        animationSpec = tween(250),
        label = "card_border",
    )
    val strip = rememberArtStrip(art)
    Card(
        onClick = onClick,
        interactionSource = source,
        modifier = Modifier.fillMaxWidth().aspectRatio(0.8f).pressScale(source, 0.95f),
        shape = ObsCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(if (highlighted) 2.dp else 1.dp, borderColor),
    ) {
        Box(Modifier.fillMaxSize()) {
            ArtworkBox(art, Modifier.fillMaxSize(), 0.dp)

            // Frosted strip + dark fade + text.
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(STRIP_FRACTION)
            ) {
                if (strip != null) {
                    Image(
                        bitmap = strip,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.FillBounds,
                        filterQuality = FilterQuality.High,
                    )
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.60f))
                            )
                        )
                )
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = Color.White,
                    )
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (onMenu != null) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(32.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.5f))
                        .bouncyClickable(0.85f, onClick = onMenu),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.MoreVert,
                        contentDescription = "More",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

/** Material list item for detail pages. */
@Composable
private fun TrackRow(
    song: Song,
    index: Int?,
    subtitle: String?,
    isCurrent: Boolean,
    onClick: () -> Unit,
    onMenu: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    ListItem(
        headlineContent = {
            Text(
                song.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Medium,
                color = if (isCurrent) primary else Color.Unspecified,
            )
        },
        supportingContent = if (subtitle != null) {
            {
                Text(
                    subtitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else null,
        leadingContent = {
            if (index != null) {
                Text(
                    "$index",
                    modifier = Modifier.width(28.dp),
                    color = if (isCurrent) primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                val art = rememberArtwork(song, song.artworkUrl, 160)
                ArtworkBox(art, Modifier.size(48.dp), 6.dp)
            }
        },
        trailingContent = {
            IconButton(onClick = onMenu) {
                Icon(
                    Icons.Filled.MoreVert,
                    contentDescription = "More",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.bouncyClickable(0.97f, onClick = onClick),
    )
}

// ---------------------------------------------------------------------------------------------
// Tabs
// ---------------------------------------------------------------------------------------------

@Composable
private fun SongGrid(
    songs: List<Song>,
    st: PlayerState,
    bottomPad: Dp,
    onPlay: (Song) -> Unit,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onMenu: (Song) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = bottomPad),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (songs.isEmpty()) {
            item(key = "empty", span = { GridItemSpan(maxLineSpan) }) { EmptyHint("No matching songs") }
        } else {
            item(key = "controls", span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onPlayAll,
                        shape = ObsButtonShape,
                        modifier = Modifier.weight(1f).height(44.dp),
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Play")
                    }
                    FilledTonalButton(
                        onClick = onShuffle,
                        shape = ObsButtonShape,
                        modifier = Modifier.weight(1f).height(44.dp),
                    ) {
                        Icon(Icons.Filled.Shuffle, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Shuffle")
                    }
                }
            }
        }
        items(songs, key = { it.id }) { song ->
            // Decoded at card size, not full size: much less work and memory while scrolling.
            val art = rememberArtwork(song, song.artworkUrl, 400)
            MediaCard(
                art = art,
                title = song.title,
                subtitle = song.artist,
                highlighted = st.current?.id == song.id,
                onClick = { onPlay(song) },
                onMenu = { onMenu(song) },
            )
        }
    }
}

@Composable
private fun AlbumGrid(albums: List<AlbumItem>, bottomPad: Dp, onOpen: (AlbumItem) -> Unit) {
    if (albums.isEmpty()) {
        EmptyHint("No matching albums")
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = bottomPad),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(albums, key = { it.id }) { album ->
            val cover = album.songs.coverSong()
            val art = rememberArtwork(cover, cover?.artworkUrl, 400)
            MediaCard(
                art = art,
                title = album.name,
                subtitle = album.artist,
                highlighted = false,
                onClick = { onOpen(album) },
            )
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
        leadingContent = { ArtworkBox(art, Modifier.size(48.dp), 6.dp) },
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
        leadingContent = { ArtworkBox(art, Modifier.size(48.dp), 6.dp) },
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
        leadingContent = { ArtworkBox(art, Modifier.size(48.dp), 6.dp) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.bouncyClickable(0.97f) { onOpen(playlist) },
    )
}

@Composable
private fun PlaylistList(
    playlists: List<Playlist>,
    songById: Map<Long, Song>,
    bottomPad: Dp,
    onNew: () -> Unit,
    onOpen: (Playlist) -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    LazyColumn(
        contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = bottomPad),
    ) {
        item(key = "new") {
            ListItem(
                headlineContent = {
                    Text("New playlist", fontWeight = FontWeight.Medium, color = primary)
                },
                leadingContent = {
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.bouncyClickable(0.97f, onClick = onNew),
            )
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
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Medium,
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
// Detail page (album / artist / playlist)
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

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .pointerInput(Unit) { detectTapGestures { } }
            .statusBarsPadding()
    ) {
        Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = bottomPad),
        ) {
            item(key = "hero") {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ArtworkBox(art, Modifier.size(220.dp), 8.dp)
                    Spacer(Modifier.height(16.dp))
                    Text(
                        data.title,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        data.subtitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        data.meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = onPlayAll,
                            shape = ObsButtonShape,
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Play")
                        }
                        FilledTonalButton(
                            onClick = onShuffle,
                            shape = ObsButtonShape,
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) {
                            Icon(Icons.Filled.Shuffle, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Shuffle")
                        }
                        if (onRename != null) {
                            FilledTonalIconButton(
                                onClick = onRename,
                                shape = ObsButtonShape,
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(Icons.Filled.Edit, contentDescription = "Rename playlist")
                            }
                        }
                        FilledTonalIconButton(
                            onClick = onDelete ?: onAddAll,
                            shape = ObsButtonShape,
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                if (onDelete != null) Icons.Filled.Delete else Icons.Filled.Add,
                                contentDescription = if (onDelete != null) "Delete playlist" else "Add to playlist",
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
                    onClick = { onPlay(song) },
                    onMenu = { onMenu(song) },
                )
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
        shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp)
        ) {
            when (dialog) {
                is Dlg.SongMenu -> {
                    Text(
                        dialog.song.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        dialog.song.artist,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(8.dp))
                    // Streamed songs can go into playlists too (they are remembered for that).
                    MenuItem("Add to playlist") { onSwitch(Dlg.Pick(listOf(dialog.song))) }
                    if (dialog.song.isStreamed) {
                        val progress = downloads[dialog.song.id]
                        val finished = dialog.song.id in downloaded
                        MenuItem(
                            when {
                                finished -> "Downloaded"
                                progress == null -> "Download"
                                progress < 0f -> "Downloading…"
                                else -> "Downloading… ${(progress * 100).toInt()}%"
                            }
                        ) {
                            if (progress == null && !finished) vm.download(dialog.song)
                            onDismiss()
                        }
                    }
                    if (dialog.playlistId != null) {
                        MenuItem("Move up in playlist") {
                            vm.moveInPlaylist(dialog.playlistId, dialog.song.id, -1)
                            onDismiss()
                        }
                        MenuItem("Move down in playlist") {
                            vm.moveInPlaylist(dialog.playlistId, dialog.song.id, 1)
                            onDismiss()
                        }
                        MenuItem("Remove from this playlist", destructive = true) {
                            vm.removeFromPlaylist(dialog.playlistId, dialog.song.id)
                            onDismiss()
                        }
                    }
                }
                is Dlg.Pick -> {
                    Text(
                        "Add to playlist",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.height(8.dp))
                    Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                        playlists.forEach { p ->
                            val already = dialog.songs.all { it.id in p.songIds }
                            MenuItem(if (already) "${p.name}  ✓" else p.name) {
                                vm.addAllToPlaylist(p.id, dialog.songs.map { it.id })
                                onDismiss()
                            }
                        }
                    }
                    MenuItem("New playlist…") { onSwitch(Dlg.NewPlaylist(dialog.songs)) }
                }
                is Dlg.NewPlaylist -> NewPlaylistContent(dialog.songs, vm, onDismiss)
                is Dlg.RenamePlaylist -> RenamePlaylistContent(dialog.id, dialog.name, vm, onDismiss)
            }
        }
    }
}

@Composable
private fun MenuItem(text: String, destructive: Boolean = false, onClick: () -> Unit) {
    ListItem(
        headlineContent = {
            Text(
                text,
                fontWeight = FontWeight.Medium,
                color = if (destructive) ObsColor.error else Color.Unspecified,
            )
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).bouncyClickable(0.97f, onClick = onClick),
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
        fontWeight = FontWeight.Medium,
    )
    Spacer(Modifier.height(12.dp))
    OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        singleLine = true,
        label = { Text("Playlist name") },
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
    )
    Spacer(Modifier.height(14.dp))
    Button(
        onClick = {
            vm.createPlaylist(name, songs.map { it.id })
            onDismiss()
        },
        shape = ObsButtonShape,
        modifier = Modifier.fillMaxWidth().height(48.dp),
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
        fontWeight = FontWeight.Medium,
    )
    Spacer(Modifier.height(12.dp))
    OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        singleLine = true,
        label = { Text("Playlist name") },
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
    )
    Spacer(Modifier.height(14.dp))
    Button(
        onClick = {
            vm.renamePlaylist(id, name)
            onDismiss()
        },
        enabled = name.isNotBlank(),
        shape = ObsButtonShape,
        modifier = Modifier.fillMaxWidth().height(48.dp),
    ) {
        Text("Save")
    }
}
