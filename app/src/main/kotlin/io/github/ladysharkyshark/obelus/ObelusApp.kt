package io.github.ladysharkyshark.obelus

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.SingletonImageLoader
import io.github.ladysharkyshark.obelus.backup.AutoBackup
import io.github.ladysharkyshark.obelus.backup.Backups
import io.github.ladysharkyshark.obelus.backup.BackupWorker
import io.github.ladysharkyshark.obelus.discord.CoverArtArchive
import io.github.ladysharkyshark.obelus.gain.LoudnessMeter
import io.github.ladysharkyshark.obelus.gain.LoudnessWorker
import io.github.ladysharkyshark.obelus.library.Album
import io.github.ladysharkyshark.obelus.library.Artist
import io.github.ladysharkyshark.obelus.library.ArtistKeys
import io.github.ladysharkyshark.obelus.library.Favorite
import io.github.ladysharkyshark.obelus.library.Genre
import io.github.ladysharkyshark.obelus.library.GenreGroups
import io.github.ladysharkyshark.obelus.library.LibraryDatabase
import io.github.ladysharkyshark.obelus.library.LibraryScanner
import io.github.ladysharkyshark.obelus.library.Song
import io.github.ladysharkyshark.obelus.library.albumsInOrder
import io.github.ladysharkyshark.obelus.library.artists
import io.github.ladysharkyshark.obelus.library.artworkLoader
import io.github.ladysharkyshark.obelus.library.genres
import io.github.ladysharkyshark.obelus.library.groups
import io.github.ladysharkyshark.obelus.listenbrainz.ListenBrainz
import io.github.ladysharkyshark.obelus.listenbrainz.ListenSender
import io.github.ladysharkyshark.obelus.listenbrainz.ListenWorker
import io.github.ladysharkyshark.obelus.listenbrainz.PopularityFinder
import io.github.ladysharkyshark.obelus.listenbrainz.PopularityWorker
import io.github.ladysharkyshark.obelus.musicbrainz.GenreFinder
import io.github.ladysharkyshark.obelus.musicbrainz.GenreWorker
import io.github.ladysharkyshark.obelus.musicbrainz.MusicBrainz
import io.github.ladysharkyshark.obelus.musicolet.MusicoletImporter
import io.github.ladysharkyshark.obelus.sharing.Catalogs
import io.github.ladysharkyshark.obelus.sharing.LinkFinder
import io.github.ladysharkyshark.obelus.visualizer.MusicFrames
import java.io.File
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Holds what the interface and the playback service share. Lives as long as the process. */
class ObelusApp : Application(), SingletonImageLoader.Factory {
    /** For work that should outlive the screen or service that started it. */
    val scope: CoroutineScope = MainScope()
    val settings by lazy { Settings(dataStore) }
    val database by lazy { LibraryDatabase.open(this) }
    val scanner by lazy {
        val attempts = File(noBackupFilesDir, "albums being read")
        LibraryScanner(database.library(), attempts, scope, ::continueAfterScanning)
    }
    val musicolet by lazy {
        MusicoletImporter(database, scanner, File(cacheDir, "musicolet"), scope)
    }
    val backups by lazy { Backups(database, settings.libraryFolder, settings.saved) }
    /** Its state is about this phone and this installation, so Android's own backup leaves it out. */
    val autoBackup by lazy {
        AutoBackup(contentResolver, backups, settings, File(noBackupFilesDir, "auto backup.json"))
    }
    val musicFrames = MusicFrames()
    /** After how long without anyone using the phone the music stops. Null means never. */
    val sleepTimer = MutableStateFlow<Duration?>(null)
    val loudnessMeter by lazy { LoudnessMeter(database.loudness(), settings) }
    private val version by lazy {
        packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
    }
    val musicBrainz by lazy { MusicBrainz(version) }
    val genreFinder by lazy {
        GenreFinder(database.genres(), musicBrainz, settings.findGenresOnline)
    }
    val catalogs by lazy { Catalogs(version) }
    val linkFinder by lazy {
        LinkFinder(
            musicBrainz,
            catalogs,
            mayAskMusicBrainz = settings.findLinksOnline,
            mayAskDeezer = settings.askDeezer,
            mayAskApple = settings.askApple,
            File(cacheDir, "links"),
        )
    }
    val coverArtArchive by lazy { CoverArtArchive(version) }
    val listenBrainz by lazy { ListenBrainz(version) }
    val popularityFinder by lazy {
        PopularityFinder(database.popularity(), listenBrainz, settings.findPopularityOnline)
    }

    /** Remembers the token of the account, which Android's own backup must not get. */
    val listenSender by lazy {
        ListenSender(
            database,
            listenBrainz,
            isAllowed = settings.sendListens,
            sendLoves = settings.listenBrainzLoves,
            // Only once it is over does the sleep timer know what nobody was awake to hear.
            withAsleep =
                combine(settings.countAsleep, sleepTimer) { withAsleep, timer ->
                    if (withAsleep || timer == null) withAsleep else null
                },
            File(noBackupFilesDir, "listenbrainz.json"),
        )
    }

    /**
     * All albums, or null until they are loaded. Kept in memory because nearly every screen needs
     * them, and has to be able to show them at once to keep its scroll position.
     */
    val albums: StateFlow<List<Album>?> by lazy {
        database
            .library()
            .albums()
            .conflate()
            .flowOn(Dispatchers.Default)
            .stateIn(scope, SharingStarted.Eagerly, null)
    }

    /** All album artists with their albums, or null until they are loaded. */
    val artists: StateFlow<List<Artist>?> by lazy {
        val dao = database.library()
        combine(
                albums.filterNotNull(),
                dao.albumArtists(),
                dao.songArtists(),
                combine(settings.separateArtists, settings.artistSortNames, ::Pair),
            ) { albums, members, songArtists, (separately, sortNames) ->
                artists(albums, members, songArtists, separately, sortNames)
            }
            .conflate()
            .flowOn(Dispatchers.Default)
            .stateIn(scope, SharingStarted.Eagerly, null)
    }

    /** Which keys mean the same artist, or null until that is known. */
    val artistKeys: StateFlow<ArtistKeys?> by lazy {
        val dao = database.library()
        combine(albums.filterNotNull(), dao.albumArtists(), dao.songArtists(), ::ArtistKeys)
            .conflate()
            .flowOn(Dispatchers.Default)
            .stateIn(scope, SharingStarted.WhileSubscribed(5.seconds.inWholeMilliseconds), null)
    }

    /** All genres with their albums, or null until they are loaded. */
    val genres: StateFlow<List<Genre>?> by lazy {
        combine(database.library().genres().conflate(), artists.filterNotNull()) { rows, artists ->
                genres(rows, artists.albumsInOrder())
            }
            .flowOn(Dispatchers.Default)
            .stateIn(scope, SharingStarted.WhileSubscribed(5.seconds.inWholeMilliseconds), null)
    }

    /** The [genres] sorted into families, or null until they are loaded. */
    val genreGroups: StateFlow<GenreGroups?> by lazy {
        combine(
                genres.filterNotNull(),
                database.genres().choices(),
                artists.filterNotNull(),
            ) { genres, choices, artists ->
                groups(genres, choices, artists.albumsInOrder())
            }
            .flowOn(Dispatchers.Default)
            .stateIn(scope, SharingStarted.WhileSubscribed(5.seconds.inWholeMilliseconds), null)
    }

    suspend fun setFavorite(song: Song, value: Boolean) {
        if (value) database.listening().addFavorite(Favorite(song.key, System.currentTimeMillis()))
        else database.listening().removeFavorite(song.key)
    }

    override fun onCreate() {
        super.onCreate()
        Log.start(File(noBackupFilesDir, "log"))
        scope.launch {
            // The first value is only what it was before. Every scan looks up genres anyway.
            settings.findGenresOnline.drop(1).filter { it }.collect {
                GenreWorker.schedule(this@ObelusApp)
            }
        }
        scope.launch {
            settings.findPopularityOnline.drop(1).filter { it }.collect {
                PopularityWorker.schedule(this@ObelusApp)
            }
        }
        scope.launch { listenSender.news.collect { ListenWorker.schedule(this@ObelusApp) } }
        scope.launch {
            combine(
                    settings.autoBackup.map { it != AutoBackupPeriod.Never },
                    settings.autoBackupFolder.map { it != null },
                    settings.autoBackupCharging,
                ) { isOn, hasFolder, onlyCharging ->
                    onlyCharging.takeIf { isOn && hasFolder }
                }
                .distinctUntilChanged()
                .collect { onlyCharging ->
                    if (onlyCharging == null) BackupWorker.cancel(this@ObelusApp)
                    else BackupWorker.schedule(this@ObelusApp, onlyCharging)
                }
        }
    }

    private suspend fun continueAfterScanning() {
        LoudnessWorker.schedule(this)
        if (settings.findGenresOnline.first()) GenreWorker.schedule(this)
        if (settings.findPopularityOnline.first()) PopularityWorker.schedule(this)
    }

    override fun newImageLoader(context: Context): ImageLoader = artworkLoader(context)
}

val Context.obelus: ObelusApp
    get() = applicationContext as ObelusApp
