package fr.offlinetune

import android.app.Application
import kotlinx.coroutines.launch
import fr.offlinetune.download.DownloadQueue
import fr.offlinetune.library.LibraryRepository
import fr.offlinetune.playback.PlayerConnection
import fr.offlinetune.settings.SettingsStore
import fr.offlinetune.ui.download.DownloadModel

/** Simple service locator: one instance of each long-lived component. */
class App : Application() {
    lateinit var settings: SettingsStore
        private set
    val player by lazy { PlayerConnection(this) }
    val library by lazy { LibraryRepository(this, settings) }
    val downloads by lazy { DownloadQueue(this, settings, library) }
    val downloadModel by lazy { DownloadModel(settings, downloads, spotifyAccount) }
    /** Home screen → library: open this tab (and search text). Consumed by the library screen. */
    val libraryRequest = kotlinx.coroutines.flow.MutableStateFlow<LibraryRequest?>(null)

    /** Latest settings, readable without suspending (kept up to date from DataStore). */
    @Volatile var latest: fr.offlinetune.settings.AppSettings = fr.offlinetune.settings.AppSettings()
        private set
    private val appScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)

    val spotifyAccount by lazy {
        fr.offlinetune.core.search.providers.SpotifyAccount(
            clientId = { latest.spotifyId?.trim()?.ifEmpty { null } },
            load = { latest.spotifyTokens },
            save = { t -> settings.update { it.copy(spotifyTokens = t) }; latest = latest.copy(spotifyTokens = t) },
        )
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    val preview by lazy { fr.offlinetune.playback.PreviewPlayer(this) }
    val lyricsFiller by lazy { fr.offlinetune.library.LyricsFiller(this, library) }

    /** Song to open in « Paroles » (set from the player when a song has no lyrics). */
    val lyricsTarget = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    val recognizer by lazy { fr.offlinetune.recognize.Recognizer(this, settings) }

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(this)
        recognizer.start()
        appScope.launch {
            settings.flow.collect {
                latest = it
                fr.offlinetune.ui.theme.LookState.look = it.look
                fr.offlinetune.ui.theme.LookState.lock = it.lockLook
            }
        }
        // The songs known from the last run are ready before the library screen shows up.
        library.preloadAsync()
        appScope.launch { library.loadFavorites() }
        // ReplayGain on: measure the unmeasured songs at the next charge (also with the app closed). Off: nothing planned.
        appScope.launch {
            kotlinx.coroutines.flow.combine(settings.flow, library.tracks) { s, t -> s.replayGainMode to t }.collect { (mode, tracks) ->
                if (mode == "OFF") fr.offlinetune.library.LoudnessJob.cancel(this@App)
                else if (tracks.any { library.loudness.get(it.uri) == null }) fr.offlinetune.library.LoudnessJob.schedule(this@App)
            }
        }
    }
}

/** Home screen asking the library to show a tab ([tab] = LibTab name), optionally with a search. */
data class LibraryRequest(val tab: String, val query: String? = null, val playlistUri: String? = null)
