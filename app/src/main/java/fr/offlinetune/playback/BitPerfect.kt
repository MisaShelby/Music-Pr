package fr.offlinetune.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where « Bit-perfect (DAC USB) » stands. */
sealed interface BitPerfectState {
    data object Off : BitPerfectState
    data class Unavailable(val reason: String) : BitPerfectState
    /** Switched on and possible: applies from the next song (the one playing keeps the mixer it was opened with). */
    data class Pending(val device: String) : BitPerfectState
    /** Ready: the next song goes out as-is if its format is accepted. */
    data class Active(val device: String) : BitPerfectState
    /** The current song cannot go out as-is (see [format]); it plays normally. */
    data class TrackNotAccepted(val device: String, val format: String) : BitPerfectState
}

/** One output format a USB DAC offers (from AudioMixerAttributes). */
data class MixerOption(val sampleRate: Int, val encoding: Int, val channelMask: Int, val bitPerfect: Boolean)

/** The DAC's bit-perfect option for exactly this rate and encoding, stereo preferred; null if there is none. */
fun chooseMixer(options: List<MixerOption>, sampleRate: Int, encoding: Int): MixerOption? =
    options.filter { it.bitPerfect && it.sampleRate == sampleRate && it.encoding == encoding }
        .maxByOrNull { if (it.channelMask == STEREO_MASK) 1 else 0 }

private const val STEREO_MASK = 12 // AudioFormat.CHANNEL_OUT_STEREO

/**
 * State after the setting or the plugged devices changed: never « Active » straight away — only once a song has been
 * set up for the DAC ([BitPerfect.applyFor]); an already applied state is kept.
 */
fun armedState(enabled: Boolean, reason: String?, device: String?, current: BitPerfectState): BitPerfectState = when {
    !enabled -> BitPerfectState.Off
    reason != null -> BitPerfectState.Unavailable(reason)
    current is BitPerfectState.Active || current is BitPerfectState.TrackNotAccepted || current is BitPerfectState.Pending -> current
    else -> BitPerfectState.Pending(device ?: "DAC USB")
}

/**
 * Bit-perfect output to a USB DAC (Android 14+): the song goes to the DAC at its own rate and depth, untouched —
 * no resampling, no effect (every effect of the app is paused meanwhile, see [active]).
 */
object BitPerfect {
    private val _state = MutableStateFlow<BitPerfectState>(BitPerfectState.Off)
    val state: StateFlow<BitPerfectState> = _state.asStateFlow()

    /** True while songs must go out untouched: the players bypass every effect, crossfade and fade. */
    val active: Boolean get() = _state.value.let { it is BitPerfectState.Active || it is BitPerfectState.TrackNotAccepted }

    private val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()

    /** Why it cannot be used now, in the user's words; null when it can. */
    fun availability(context: Context): String? {
        if (Build.VERSION.SDK_INT < 34) return "Nécessite Android 14 ou plus (ce téléphone : Android ${Build.VERSION.RELEASE})."
        val dac = usbDevice(context) ?: return "Aucun DAC USB branché."
        if (options(context, dac).none { it.bitPerfect }) return "Ce téléphone ne propose pas le mode bit-perfect pour ce DAC."
        return null
    }

    /** Follows the setting and the plugged devices (call on setting change and on device add/remove). */
    fun refresh(context: Context, enabled: Boolean) {
        val reason = if (enabled) availability(context) else null
        val next = armedState(enabled, reason, usbDevice(context)?.productName?.toString(), _state.value)
        if (next is BitPerfectState.Off || next is BitPerfectState.Unavailable) clear(context)
        _state.value = next
    }

    /**
     * Before a song's audio output is set up (playback thread, from the renderer): asks Android for the DAC's
     * bit-perfect mode at the song's own format. Only then does the state become « Active ».
     */
    fun applyFor(context: Context, format: Format) {
        val s = _state.value
        val armed = s is BitPerfectState.Pending || s is BitPerfectState.Active || s is BitPerfectState.TrackNotAccepted
        if (!armed || Build.VERSION.SDK_INT < 34) return
        val dac = usbDevice(context) ?: return
        val name = dac.productName?.toString() ?: "DAC USB"
        val bits = sourceBits(format)
        val label = "${format.sampleRate / 1000.0} kHz / $bits bits".replace(".0 kHz", " kHz").replace('.', ',')
        val pick = if (bits == 16) chooseMixer(options(context, dac), format.sampleRate, android.media.AudioFormat.ENCODING_PCM_16BIT) else null
        if (pick == null) {
            clear(context)
            _state.value = BitPerfectState.TrackNotAccepted(name, label)
            return
        }
        if (setPreferred(context, dac, pick)) { _state.value = BitPerfectState.Active(name); appliedRate = format.sampleRate }
        else { clear(context); _state.value = BitPerfectState.TrackNotAccepted(name, label) }
    }

    /** Rate the DAC was last set up for by [applyFor] (0 = none). */
    @Volatile var appliedRate = 0
        private set

    /**
     * The sink is configured for [rate]: a song decoded elsewhere than the main renderer (FFmpeg) did not go through
     * [applyFor]; if the DAC is not set for its rate, say so instead of claiming bit-perfect.
     */
    fun onSinkConfigured(context: Context, rate: Int) {
        if (!active || rate == appliedRate) return
        clear(context)
        val name = (_state.value as? BitPerfectState.Active)?.device ?: (_state.value as? BitPerfectState.TrackNotAccepted)?.device ?: "DAC USB"
        _state.value = BitPerfectState.TrackNotAccepted(name, "${rate / 1000.0} kHz".replace(".0 kHz", " kHz").replace('.', ','))
    }

    fun clear(context: Context) {
        appliedRate = 0
        if (Build.VERSION.SDK_INT < 34) return
        val am = context.getSystemService(AudioManager::class.java) ?: return
        usbDevice(context)?.let { runCatching { am.clearPreferredMixerAttributes(media, it) } }
    }

    /** Bit depth of the song before decoding: raw PCM tells it, FLAC carries it in its stream info, others decode to 16. */
    fun sourceBits(format: Format): Int = when {
        format.pcmEncoding != Format.NO_VALUE -> when (format.pcmEncoding) {
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN -> 16
            C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 24
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN, C.ENCODING_PCM_FLOAT -> 32
            C.ENCODING_PCM_8BIT -> 8
            else -> 16
        }
        format.sampleMimeType == MimeTypes.AUDIO_FLAC -> flacBits(format) ?: 16
        else -> 16
    }

    /** FLAC STREAMINFO: bits per sample − 1 sit in 5 bits across bytes 12–13 (after the 4-byte "fLaC" + header, if present). */
    private fun flacBits(format: Format): Int? {
        val data = format.initializationData.firstOrNull() ?: return null
        val base = if (data.size >= 4 && data[0] == 'f'.code.toByte() && data[1] == 'L'.code.toByte()) 8 else 0
        if (data.size < base + 14) return null
        val b12 = data[base + 12].toInt() and 0xFF
        val b13 = data[base + 13].toInt() and 0xFF
        return (((b12 and 0x01) shl 4) or (b13 ushr 4)) + 1
    }

    private fun usbDevice(context: Context): AudioDeviceInfo? =
        context.getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            ?.firstOrNull { it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET }

    @RequiresApi(34)
    private fun options(context: Context, dac: AudioDeviceInfo): List<MixerOption> =
        mixerAttributes(context, dac).map {
            MixerOption(it.format.sampleRate, it.format.encoding, it.format.channelMask, it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT)
        }

    @RequiresApi(34)
    private fun mixerAttributes(context: Context, dac: AudioDeviceInfo): List<AudioMixerAttributes> =
        runCatching { context.getSystemService(AudioManager::class.java)?.getSupportedMixerAttributes(dac).orEmpty() }.getOrDefault(emptyList())

    @RequiresApi(34)
    private fun setPreferred(context: Context, dac: AudioDeviceInfo, pick: MixerOption): Boolean {
        val am = context.getSystemService(AudioManager::class.java) ?: return false
        val attrs = mixerAttributes(context, dac).firstOrNull {
            it.format.sampleRate == pick.sampleRate && it.format.encoding == pick.encoding && it.format.channelMask == pick.channelMask &&
                it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
        } ?: return false
        return runCatching { am.setPreferredMixerAttributes(media, dac, attrs) }.getOrDefault(false)
    }
}
