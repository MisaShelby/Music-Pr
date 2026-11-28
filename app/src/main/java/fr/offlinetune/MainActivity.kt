package fr.offlinetune

import android.Manifest
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.palette.graphics.Palette
import fr.offlinetune.ui.AppRoot
import fr.offlinetune.ui.Covers
import fr.offlinetune.ui.currentCoverKey
import fr.offlinetune.ui.theme.Ink
import fr.offlinetune.ui.theme.OfflineTuneTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private var sharedText by mutableStateOf<String?>(null)

    /** Goes up each time the phone is unlocked while the app was on screen: the player shows the spectrum full screen. */
    private var unlockTick by mutableIntStateOf(0)
    /** The app was on screen when the phone went to sleep. */
    private var stoppedByScreenOff = false
    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_USER_PRESENT) onUnlocked()
        }
    }

    private fun onUnlocked() {
        if (!stoppedByScreenOff) return
        stoppedByScreenOff = false
        if ((application as App).player.state.value.isPlaying) unlockTick++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(0), navigationBarStyle = SystemBarStyle.dark(0))
        // Only on a fresh start: after a rotation the same intent would reload the sheet and lose edits.
        if (savedInstanceState == null) handleShare(intent)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        val app = application as App
        // Show the saved library from the start (the folder is searched again only on « Actualiser »).
        app.library.startupAsync()
        ContextCompat.registerReceiver(this, unlockReceiver, IntentFilter(Intent.ACTION_USER_PRESENT), ContextCompat.RECEIVER_NOT_EXPORTED)
        setContent {
            val coverKey = currentCoverKey(app)
            val accent by produceState(Ink.Brass, coverKey) {
                value = coverKey?.let { key ->
                    withContext(Dispatchers.IO) {
                        val bmp = Covers.load(this@MainActivity, key, 256) ?: return@withContext null
                        val p = Palette.from(bmp).generate()
                        // The colour covering the most surface (if colourful enough), else the most vivid one.
                        val wide = fr.offlinetune.ui.pickAccent(p.swatches.map { fr.offlinetune.ui.Swatch(it.rgb, it.population) })
                        (wide ?: (p.vibrantSwatch ?: p.lightVibrantSwatch ?: p.mutedSwatch)?.rgb)?.let { Color(it) }
                    }
                } ?: Ink.Brass
            }
            OfflineTuneTheme(accent) {
                AppRoot(app, sharedText, unlockTick) { sharedText = null }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Phone without a lock screen: no « unlocked » broadcast, the screen just comes back on.
        val km = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        if (stoppedByScreenOff && !km.isKeyguardLocked) onUnlocked()
    }

    override fun onResume() {
        super.onResume()
        // The music folder could not be read earlier (storage not ready yet): try again now.
        (application as App).library.retryIfFailed()
    }

    override fun onStop() {
        super.onStop()
        stoppedByScreenOff = !(getSystemService(POWER_SERVICE) as PowerManager).isInteractive
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(unlockReceiver) }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    private fun handleShare(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW && fr.offlinetune.spotify.SpotifyLogin.isCallback(intent.data)) {
            fr.offlinetune.spotify.SpotifyLogin.handle(this, intent.data!!)
            intent.data = null
            return
        }
        if (intent?.action == Intent.ACTION_SEND) intent.getStringExtra(Intent.EXTRA_TEXT)?.let { sharedText = it }
        if (intent?.action == Intent.ACTION_VIEW) intent.data?.let { uri -> intent.data = null; playExternal(uri) }
    }

    /**
     * An audio file opened from another app (Mes fichiers, a message…): played here. When it is a song of the
     * library (same file name), the library's entry is used, with its cover and lyrics.
     */
    private fun playExternal(uri: android.net.Uri) {
        val app = application as App
        kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch {
            val name = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
            }
            app.library.loadCache()
            val known = name?.let { n -> app.library.tracks.value.firstOrNull { it.pathSegments.lastOrNull() == n } }
            val track = known?.let { fr.offlinetune.playback.PlayableTrack(it.uri, it.title, it.artist, it.album, it.coverUri) }
                ?: fr.offlinetune.playback.PlayableTrack(uri.toString(), name?.substringBeforeLast('.') ?: "Fichier audio", "", null, null)
            app.player.playList(listOf(track), 0)
        }
    }
}
