package fr.offlinetune.core.tags

import fr.offlinetune.core.model.TrackInfo
import fr.offlinetune.core.model.Unsupported
import fr.offlinetune.core.ogg.OggOpusWriter
import fr.offlinetune.core.ogg.OggReader
import fr.offlinetune.core.ogg.VorbisComment
import java.io.File

/** Rewrites the tags of a file already in the library (no re-encoding). [cover]/[lyrics] null = keep existing. */
object TagEditor {
    /** ISRC, barcode (UPC/EAN), label, copyright as found in a file. */
    data class Extras(val isrc: String?, val barcode: String?, val label: String?, val copyright: String?)

    /** The [Extras] of an .opus/.ogg/.mp3/.m4a file; null for other formats or an unreadable file. */
    fun readExtras(file: File): Extras? = runCatching {
        when (file.extension.lowercase()) {
            "opus", "ogg" -> OggReader.inspect(file).comments.let { c ->
                fun g(vararg keys: String) = keys.firstNotNullOfOrNull { k -> c[k]?.firstOrNull()?.takeIf { it.isNotBlank() } }
                Extras(g("ISRC"), g("BARCODE", "UPC", "EAN"), g("LABEL", "ORGANIZATION", "PUBLISHER"), g("COPYRIGHT"))
            }
            "mp3" -> {
                val data = file.readBytes()
                val size = if (data.size > 10 && data[0] == 'I'.code.toByte() && data[1] == 'D'.code.toByte() && data[2] == '3'.code.toByte())
                    ((data[6].toInt() and 0x7F) shl 21) or ((data[7].toInt() and 0x7F) shl 14) or ((data[8].toInt() and 0x7F) shl 7) or (data[9].toInt() and 0x7F)
                else 0
                val frames = if (size > 0) Id3Writer.parseFrames(data.copyOfRange(10, minOf(data.size, 10 + size))) else emptyMap()
                Extras(frames["TSRC"], Id3Writer.txxx(data, "BARCODE"), frames["TPUB"], frames["TCOP"])
            }
            "m4a", "mp4", "aac" -> Mp4Tags.read(file).let { Extras(it["----:ISRC"], it["----:BARCODE"], it["----:LABEL"], it["cprt"]) }
            else -> null
        }
    }.getOrNull()

    fun write(file: File, info: TrackInfo, cover: ByteArray?, lyrics: String?) {
        val tmp = File(file.parentFile, file.name + ".edit")
        try {
            when (file.extension.lowercase()) {
                "opus", "ogg" -> {
                    val (head, packets) = OggReader.packets(file)
                    val old = OggReader.inspect(file)
                    val keepLyrics = lyrics ?: old.comments["LYRICS"]?.firstOrNull()
                    val edited = listOf(
                        "TITLE" to info.title, "ARTIST" to info.artist, "ALBUM" to (info.album ?: ""),
                        "ALBUMARTIST" to (info.albumArtist ?: ""), "DATE" to (info.year?.toString() ?: ""),
                        "TRACKNUMBER" to (info.trackNumber?.toString() ?: ""), "GENRE" to (info.genre ?: ""),
                        "LYRICS" to (keepLyrics ?: ""),
                    ) + listOfNotNull( // null = keep what the file has
                        info.isrc?.let { "ISRC" to it }, info.barcode?.let { "BARCODE" to it },
                        info.label?.let { "LABEL" to it }, info.copyright?.let { "COPYRIGHT" to it },
                    )
                    // Every other comment (ReplayGain/R128, disc number, composer, MusicBrainz...) is kept.
                    val managed = edited.map { it.first }.toSet() + "METADATA_BLOCK_PICTURE"
                    val others = old.comments.filterKeys { it !in managed }.flatMap { (k, vs) -> vs.map { k to it } }
                    val fields = edited + others
                    val pic = cover ?: old.pictureBytes
                    val mime = if (pic != null && pic.size > 3 && pic[0] == 0x89.toByte()) "image/png" else "image/jpeg"
                    tmp.outputStream().buffered().use { OggOpusWriter.write(head, packets.asSequence(), VorbisComment(fields = fields, picture = pic, pictureMime = mime), it) }
                }
                "mp3" -> Id3Writer.rewrite(file, tmp, info, cover, lyrics)
                "m4a", "mp4", "aac" -> Mp4Tags.write(file, tmp, info, cover, lyrics)
                else -> throw Unsupported("la modification des infos des fichiers .${file.extension} (possible pour .opus, .mp3, .m4a)")
            }
            if (!file.delete() || !tmp.renameTo(file)) throw java.io.IOException("cannot replace $file")
        } finally {
            tmp.delete()
        }
    }
}
