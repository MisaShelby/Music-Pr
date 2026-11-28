package fr.offlinetune.playback.formats

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.TransferListener
import fr.offlinetune.library.Formats
import java.io.File
import java.io.IOException

/** The app's minimal FFmpeg (tools/ffmpeg): decodes WMA, APE, WavPack and DSDIFF files to WAV. */
object FfmpegTranscoder {
    private val EXTENSIONS = setOf("wma", "ape", "wv", "dff")
    private val loaded by lazy { runCatching { System.loadLibrary("mptranscode") }.isSuccess }

    fun handles(uri: String) = Formats.ext(uri) in EXTENSIONS

    @JvmStatic private external fun nativeTranscode(fd: Int, outPath: String): Int

    /** Decodes [uri] into the WAV file [out]; throws [IOException] if it cannot. Slow: never on the main thread. */
    fun transcode(context: Context, uri: Uri, out: File) {
        if (!loaded) throw IOException("Décodeur indisponible sur ce téléphone")
        val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: throw IOException("Fichier illisible")
        pfd.use {
            val r = nativeTranscode(it.fd, out.absolutePath)
            if (r != 0) throw IOException("Conversion impossible (FFmpeg $r)")
        }
    }
}

/** The app-wide cache of converted songs (2 GB). */
object Transcoded {
    private const val LIMIT = 2L * 1024 * 1024 * 1024
    @Volatile private var instance: TranscodeCache? = null

    fun cache(context: Context): TranscodeCache = instance ?: synchronized(this) {
        instance ?: TranscodeCache(File(context.cacheDir, "transcoded"), LIMIT) { src, out ->
            FfmpegTranscoder.transcode(context.applicationContext, Uri.parse(src), out)
        }.also { instance = it }
    }

    /** Identifies the version of a source: a changed file (size or date) is converted again. */
    fun key(context: Context, uri: Uri): String {
        var size = -1L; var date = -1L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { c ->
                if (c.moveToFirst()) { size = c.getLong(0); if (c.columnCount > 1 && !c.isNull(1)) date = c.getLong(1) }
            }
        }
        return "$uri|$size|$date"
    }
}

/**
 * Data source for the player: WMA / APE / WavPack / DFF songs are converted to WAV on first play (on ExoPlayer's
 * loading thread) and read from the cache; everything else goes to the normal source.
 */
@UnstableApi
class TranscodingDataSource(private val context: Context, private val upstream: DataSource) : DataSource {
    private var current: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) = upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        val uri = dataSpec.uri
        if (!FfmpegTranscoder.handles(uri.toString())) { current = upstream; return upstream.open(dataSpec) }
        val wav = Transcoded.cache(context).get(Transcoded.key(context, uri), uri.toString())
        val file = FileDataSource()
        current = file
        return file.open(dataSpec.buildUpon().setUri(Uri.fromFile(wav)).build())
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        current?.read(buffer, offset, length) ?: throw IOException("not opened")

    override fun getUri(): Uri? = current?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders ?: emptyMap()

    override fun close() { try { current?.close() } finally { current = null } }

    class Factory(private val context: Context) : DataSource.Factory {
        private val upstream = DefaultDataSource.Factory(context)
        override fun createDataSource(): DataSource = TranscodingDataSource(context.applicationContext, upstream.createDataSource())
    }
}
