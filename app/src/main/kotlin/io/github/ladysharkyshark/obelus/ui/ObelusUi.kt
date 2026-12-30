package io.github.ladysharkyshark.obelus.ui

import android.content.ComponentName
import android.os.Environment
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.NavigationEvent
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.Shortcut
import io.github.ladysharkyshark.obelus.library.WrappedPeriod
import io.github.ladysharkyshark.obelus.musicolet.MusicoletScreen
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.playback.PlaybackService
import io.github.ladysharkyshark.obelus.playback.RANDOM_SONGS
import io.github.ladysharkyshark.obelus.playback.play
import io.github.ladysharkyshark.obelus.playback.shuffle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
sealed interface Screen : NavKey {
    @Serializable data object Library : Screen

    @Serializable data object Genres : Screen

    @Serializable data object Playlists : Screen

    @Serializable data class Playlist(val id: Long) : Screen

    @Serializable data class Favorites(val onlyForgotten: Boolean = false) : Screen

    @Serializable data object Stats : Screen

    @Serializable data class Wrapped(val period: WrappedPeriod) : Screen

    @Serializable data object AllWrapped : Screen

    @Serializable data class Album(val folder: String) : Screen

    @Serializable data class Metadata(val songPath: String) : Screen

    @Serializable data class Artist(val key: String) : Screen

    @Serializable data class Genre(val key: String) : Screen

    @Serializable data class GenreFamily(val key: String) : Screen

    @Serializable data object UnsortedGenres : Screen

    /**
     * Pages that are equal share what was typed. A new [id] keeps a search that starts with a
     * [query] apart from an earlier one, where something else may have been typed since.
     */
    @Serializable data class Search(val query: String = "", val id: Long = 0) : Screen

    @Serializable data object Player : Screen

    @Serializable data object Settings : Screen

    @Serializable data object SettingsSearch : Screen

    @Serializable data object ScanReport : Screen

    @Serializable data object MusicoletImport : Screen

    @Serializable data object Licenses : Screen

    @Serializable data object Log : Screen
}

private enum class Tab(val screen: Screen, val label: Int, val icon: Int) {
    Library(Screen.Library, R.string.library, R.drawable.ic_grid_view),
    Genres(Screen.Genres, R.string.genres, R.drawable.ic_sell),
    Playlists(Screen.Playlists, R.string.playlists, R.drawable.ic_playlist_play),
    Stats(Screen.Stats, R.string.stats, R.drawable.ic_bar_chart),
}

/** The whole interface: first the questions of the first run, then all screens. */
@Composable
fun ObelusUi(shortcut: Shortcut?, onShortcutDone: () -> Unit) {
    val app = LocalContext.current.obelus
    // Changed in Android's settings, so it can be different whenever we come back.
    var hasAccess by remember { mutableStateOf(Environment.isExternalStorageManager()) }
    val folder by
        produceState<Result<String?>?>(null) {
            app.settings.libraryFolder.collect { value = Result.success(it) }
        }
    val library = folder?.getOrNull()

    LifecycleStartEffect(library) {
        hasAccess = Environment.isExternalStorageManager()
        if (library != null) app.scanner.start(library)
        onStopOrDispose {}
    }

    Surface(Modifier.fillMaxSize()) {
        when {
            folder == null -> {} // Settings load within a frame or two.
            !hasAccess -> AccessScreen()
            library == null -> FolderScreen()
            else -> Screens(shortcut, onShortcutDone)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Screens(shortcut: Shortcut?, onShortcutDone: () -> Unit) {
    val player = rememberPlayer()
    val backStack = rememberNavBackStack(Screen.Library)
    val open: (Screen) -> Unit = { screen ->
        // Pages opened from the player lead back to it, but it is never there twice.
        if (screen == Screen.Player) backStack.remove(Screen.Player)
        if (backStack.lastOrNull() != screen) backStack.add(screen)
    }
    val back: () -> Unit = { if (backStack.size > 1) backStack.removeLast() }
    val app = LocalContext.current.obelus

    LaunchedEffect(shortcut, player) {
        if (shortcut == null) return@LaunchedEffect
        if (shortcut == Shortcut.Search) {
            open(Screen.Search())
        } else {
            val connected = player ?: return@LaunchedEffect
            when (shortcut) {
                Shortcut.Continue -> connected.play()
                Shortcut.ShuffleSongs ->
                    connected.play(app.database.library().randomSongs(RANDOM_SONGS))
                Shortcut.ShuffleFavorites ->
                    connected.shuffle(app.database.listening().favorites().first())
                Shortcut.Search -> {}
            }
            open(Screen.Player)
        }
        onShortcutDone()
    }

    Column {
        NavDisplay(
            backStack = backStack,
            onBack = back,
            modifier = Modifier.weight(1f),
            entryProvider =
                entryProvider {
                    entry<Screen.Library> { LibraryScreen(open) }
                    entry<Screen.Genres> { GenresScreen(open) }
                    entry<Screen.Playlists> { PlaylistsScreen(player, open) }
                    entry<Screen.Playlist> { PlaylistScreen(it.id, player, open, back) }
                    entry<Screen.Favorites> { FavoritesScreen(it.onlyForgotten, player, open, back) }
                    entry<Screen.Stats> { StatsScreen(open) }
                    entry<Screen.Wrapped> { WrappedScreen(it.period, player, open, back) }
                    entry<Screen.AllWrapped> { AllWrappedScreen(open, back) }
                    entry<Screen.Album> { AlbumScreen(it.folder, player, open, back) }
                    entry<Screen.Metadata> { MetadataScreen(it.songPath, open, back) }
                    entry<Screen.Artist> { ArtistScreen(it.key, player, open, back) }
                    entry<Screen.Genre> { GenreScreen(it.key, player, open, back) }
                    entry<Screen.GenreFamily> { GenreFamilyScreen(it.key, player, open, back) }
                    entry<Screen.UnsortedGenres> { UnsortedGenresScreen(open, back) }
                    entry<Screen.Search> { SearchScreen(it.query, player, open, back) }
                    entry<Screen.Settings> { SettingsScreen(open, back) }
                    entry<Screen.SettingsSearch> { SettingsSearchScreen(open, back) }
                    entry<Screen.ScanReport> { ScanReportScreen(back) }
                    entry<Screen.MusicoletImport> { MusicoletScreen(back) }
                    entry<Screen.Licenses> { LicensesScreen(back) }
                    entry<Screen.Log> { LogScreen(back) }
                    entry<Screen.Player>(metadata = slideUp) { PlayerScreen(player, open, back) }
                },
        )
        AnimatedVisibility(
            visible = backStack.last() != Screen.Player && !WindowInsets.isImeVisible,
            enter = expandVertically(),
            exit = shrinkVertically(),
        ) {
            BottomBar(player, backStack, open)
        }
    }
}

@Composable
private fun BottomBar(player: Player?, backStack: NavBackStack<NavKey>, open: (Screen) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column {
            MiniPlayer(player, onClick = { open(Screen.Player) }, Modifier.fillMaxWidth())
            NavigationBar {
                val current = Tab.entries.lastOrNull { it.screen in backStack } ?: Tab.Library
                for (tab in Tab.entries) {
                    NavigationBarItem(
                        selected = tab == current,
                        onClick = {
                            // Every tab starts on its first page, with the library below it.
                            backStack.clear()
                            backStack.add(Screen.Library)
                            if (tab != Tab.Library) backStack.add(tab.screen)
                        },
                        icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                        label = { Text(stringResource(tab.label)) },
                    )
                }
            }
        }
    }
}

private val slideUp =
    NavDisplay.transitionSpec {
        ContentTransform(slideInVertically { it }, ExitTransition.KeepUntilTransitionsFinished)
    } +
        NavDisplay.popTransitionSpec {
            ContentTransform(
                EnterTransition.None,
                slideOutVertically { it },
                targetContentZIndex = -1f,
            )
        } +
        NavDisplay.predictivePopTransitionSpec { edge ->
            ContentTransform(
                EnterTransition.None,
                // Swiping down starts at no edge, and the page has to stay below the finger.
                if (edge == NavigationEvent.EDGE_NONE) {
                    slideOutVertically(tween(300, easing = LinearEasing)) { it }
                } else {
                    slideOutVertically { it }
                },
                targetContentZIndex = -1f,
            )
        }

/**
 * Connects to [PlaybackService], or null until then. Stays connected in the background, because the
 * pages would lose their place without a queue to show.
 */
@Composable
private fun rememberPlayer(): Player? {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var player by remember { mutableStateOf<Player?>(null) }

    DisposableEffect(context) {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val connection = MediaController.Builder(context, token).buildAsync()
        val job = scope.launch { player = connection.await() }
        onDispose {
            job.cancel()
            player = null
            MediaController.releaseFuture(connection)
        }
    }
    return player
}
