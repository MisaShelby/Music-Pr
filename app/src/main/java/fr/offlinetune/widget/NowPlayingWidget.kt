package fr.offlinetune.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import fr.offlinetune.App
import fr.offlinetune.MainActivity
import fr.offlinetune.R
import java.io.File

/** Home-screen widget (4×2): cover, title, artist, ⏮ ⏯ ⏭ ♡. Tapping the cover or the text opens the app. */
class NowPlayingWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val s = currentState<Preferences>()
            // Re-read when the service writes a new cover (a live widget session does not run provideGlance again).
            val cover = androidx.compose.runtime.remember(s[COVER_VERSION]) {
                File(context.filesDir, COVER_FILE).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
            }
            Content(s[TITLE] ?: "Musique Pr", s[ARTIST] ?: "Touchez pour ouvrir", s[PLAYING] ?: false, s[FAVORITE] ?: false, cover)
        }
    }

    @Composable
    private fun Content(title: String, artist: String, playing: Boolean, favorite: Boolean, cover: Bitmap?) {
        val text = ColorProvider(Color.White)
        val muted = ColorProvider(Color(0xB3FFFFFF))
        val open = actionStartActivity<MainActivity>()
        Row(
            GlanceModifier.fillMaxSize().background(Color(0xE6151A26)).cornerRadius(24.dp).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(GlanceModifier.size(96.dp).cornerRadius(16.dp).background(Color(0xFF2A3142)).clickable(open)) {
                if (cover != null) Image(ImageProvider(cover), contentDescription = null, modifier = GlanceModifier.fillMaxSize().cornerRadius(16.dp))
            }
            Spacer(GlanceModifier.width(12.dp))
            Column(GlanceModifier.fillMaxHeight().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
                Column(GlanceModifier.fillMaxWidth().clickable(open)) {
                    Text(title, maxLines = 1, style = TextStyle(color = text, fontSize = 16.sp, fontWeight = FontWeight.Bold))
                    Text(artist, maxLines = 1, style = TextStyle(color = muted, fontSize = 13.sp))
                }
                Spacer(GlanceModifier.height(8.dp))
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Button(R.drawable.ic_widget_prev, "Précédent", actionRunCallback<PreviousAction>())
                    Button(if (playing) R.drawable.ic_widget_pause else R.drawable.ic_widget_play, if (playing) "Pause" else "Lecture", actionRunCallback<PlayPauseAction>(), big = true)
                    Button(R.drawable.ic_widget_next, "Suivant", actionRunCallback<NextAction>())
                    Button(if (favorite) R.drawable.ic_notif_fav_on else R.drawable.ic_notif_fav, if (favorite) "Retirer des favoris" else "Ajouter aux favoris", actionRunCallback<FavoriteAction>())
                }
            }
        }
    }

    @Composable
    private fun Button(icon: Int, label: String, action: androidx.glance.action.Action, big: Boolean = false) {
        val size = if (big) 48.dp else 40.dp
        Box(GlanceModifier.size(size).clickable(action), contentAlignment = Alignment.Center) {
            Image(ImageProvider(icon), contentDescription = label, colorFilter = ColorFilter.tint(ColorProvider(Color.White)),
                modifier = GlanceModifier.size(if (big) 30.dp else 24.dp))
        }
    }

    companion object {
        val TITLE = stringPreferencesKey("title")
        val ARTIST = stringPreferencesKey("artist")
        val PLAYING = booleanPreferencesKey("playing")
        val FAVORITE = booleanPreferencesKey("favorite")
        val MEDIA_ID = stringPreferencesKey("mediaId")
        val COVER_VERSION = androidx.datastore.preferences.core.longPreferencesKey("coverVersion")
        const val COVER_FILE = "widget_cover.png"

        /** Pushes the playing song to every widget on the home screen (called by the playback service). */
        suspend fun push(context: Context, mediaId: String?, title: String?, artist: String?, playing: Boolean, favorite: Boolean, cover: Bitmap?, coverChanged: Boolean) {
            val ids = GlanceAppWidgetManager(context).getGlanceIds(NowPlayingWidget::class.java)
            if (ids.isEmpty()) return
            if (coverChanged) {
                val f = File(context.filesDir, COVER_FILE)
                if (cover == null) f.delete() else runCatching { f.outputStream().use { cover.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            }
            val widget = NowPlayingWidget()
            for (id in ids) {
                updateAppWidgetState(context, id) { p ->
                    title?.let { p[TITLE] = it } ?: p.remove(TITLE)
                    artist?.let { p[ARTIST] = it } ?: p.remove(ARTIST)
                    p[PLAYING] = playing
                    p[FAVORITE] = favorite
                    mediaId?.let { p[MEDIA_ID] = it } ?: p.remove(MEDIA_ID)
                    if (coverChanged) p[COVER_VERSION] = System.currentTimeMillis()
                }
                widget.update(context, id)
            }
        }
    }
}

class NowPlayingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NowPlayingWidget()
}

private fun app(context: Context) = context.applicationContext as App

/** The player (a MediaController) must be driven from the main thread; Glance runs actions on a background one. */
private suspend fun onMain(block: () -> Unit) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) { block() }

class PlayPauseAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) = onMain { app(context).player.togglePlay() }
}

class NextAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) = onMain { app(context).player.next() }
}

class PreviousAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) = onMain { app(context).player.previous() }
}

class FavoriteAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        // The song shown on the widget (known even when the app was not running).
        val id = androidx.glance.appwidget.state.getAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId)[NowPlayingWidget.MEDIA_ID]
        id?.let { app(context).library.toggleFavorite(it) }
    }
}
