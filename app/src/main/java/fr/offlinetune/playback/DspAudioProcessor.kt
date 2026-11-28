package fr.offlinetune.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import fr.offlinetune.core.dsp.DspChain
import fr.offlinetune.core.dsp.DspSettings
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Shared, live-updated sound settings read by every player's processor. */
object DspState {
    @Volatile var settings: DspSettings = DspSettings()

    /** Where the 8D rotation of the player being heard stands (turns); a starting player takes it up. */
    @Volatile var sharedTurns = 0.0
}

/** Per player: asks its processor to take up the shared 8D position (new player, start of a crossfade). */
class PhaseLink { @Volatile var resync = true }

/** Last mono samples played by the main player, for the « Spectre » visualizer (no microphone involved). */
object LiveSpectrum {
    private val ring = FloatArray(fr.offlinetune.core.dsp.Spectrum.SIZE)
    private var pos = 0
    @Volatile private var rate = 0

    @Synchronized fun push(samples: FloatArray, count: Int, channels: Int, sampleRate: Int) {
        rate = sampleRate
        var i = 0
        while (i + channels <= count) {
            var m = 0f
            for (c in 0 until channels) m += samples[i + c]
            ring[pos] = m / channels
            pos = (pos + 1) % ring.size
            i += channels
        }
    }

    @Synchronized fun snapshot(): Pair<FloatArray, Int> {
        val out = FloatArray(ring.size) { ring[(pos + it) % ring.size] }
        return out to rate
    }
}

/**
 * Runs the app's own [DspChain] on decoded PCM (16-bit or float), inside ExoPlayer's audio sink.
 *
 * Mono sources come out as stereo, so that 8D and spatial sound can work on them. The ReplayGain factor is the one of
 * the song the incoming samples belong to ([tracker], fed by [GainRenderer]), so it changes at the exact sample where
 * the next song starts.
 */
@UnstableApi
class DspAudioProcessor(
    private val bassCutDb: () -> Float = { 0f },
    private val tap: () -> Boolean = { false },
    private val tracker: StreamGainTracker? = null,
    private val phaseLink: PhaseLink = PhaseLink(),
) : BaseAudioProcessor() {
    private val chain = DspChain()
    // DJ bass swap: extra low shelf (150 Hz) driven by the crossfade controller.
    private var shelf: fr.offlinetune.core.dsp.Biquad? = null
    private var shelfDb = 0f
    private var applied: DspSettings? = null
    private var scratch = FloatArray(0)
    private var upmix = false

    // ReplayGain, recomputed only when the song or the app's state changes.
    private var gainInfo: StreamInfo? = null
    private var gainVersion = -1
    private var gain = 1f

    // 8D rotation: follows the samples at the current speed; never reset at song changes or seeks.
    private val phase = fr.offlinetune.core.dsp.RotationPhase()

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        // Other PCM forms (8/24/32-bit) are normally converted by the sink first; if one gets here, step aside
        // (inactive processor) rather than failing the playback.
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        applied = null
        upmix = inputAudioFormat.channelCount == 1
        return if (upmix) AudioProcessor.AudioFormat(inputAudioFormat.sampleRate, 2, inputAudioFormat.encoding) else inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val fmt = outputAudioFormat
        if (BitPerfect.active) { passThrough(inputBuffer, remaining, fmt.encoding == C.ENCODING_PCM_FLOAT); return }
        val ch = fmt.channelCount
        val s = DspState.settings
        if (s != applied) { chain.configure(s, fmt.sampleRate, ch); applied = s }

        val float = fmt.encoding == C.ENCODING_PCM_FLOAT
        val inSamples = if (float) remaining / 4 else remaining / 2
        val samples = if (upmix) inSamples * 2 else inSamples
        if (scratch.size < samples) scratch = FloatArray(samples)
        val input = inputBuffer.order(ByteOrder.nativeOrder())
        for (i in 0 until inSamples) {
            val v = if (float) input.getFloat() else input.getShort() / 32768f
            if (upmix) { scratch[i * 2] = v; scratch[i * 2 + 1] = v } else scratch[i] = v
        }
        val frames = samples / ch

        val info = tracker?.current
        val version = ReplayGainState.version
        if (info !== gainInfo || version != gainVersion) {
            gain = info?.let { ReplayGainState.resolver(it) } ?: 1f
            gainInfo = info; gainVersion = version
        }
        if (phaseLink.resync) { phase.syncTo(DspState.sharedTurns); phaseLink.resync = false }
        val turns = phase.turns
        phase.advance(frames, s.eightDPeriodSec, fmt.sampleRate)
        if (tap()) DspState.sharedTurns = phase.turns

        if (s.enabled) chain.process(scratch, frames, gain, turns)
        val cut = bassCutDb()
        if (cut < -0.1f) {
            val b = shelf ?: fr.offlinetune.core.dsp.Biquad(ch).also { shelf = it }
            if (kotlin.math.abs(cut - shelfDb) > 0.5f) { b.set(fr.offlinetune.core.dsp.Biquad.Type.LOW_SHELF, 150.0, cut.toDouble(), 0.707, fmt.sampleRate); shelfDb = cut }
            for (f in 0 until frames) for (c in 0 until ch) { val i = f * ch + c; scratch[i] = b.process(scratch[i].toDouble(), c).toFloat() }
        } else if (shelf != null) { shelf = null; shelfDb = 0f }

        if (tap()) LiveSpectrum.push(scratch, samples, ch, fmt.sampleRate)
        val out = replaceOutputBuffer(if (float) samples * 4 else samples * 2).order(ByteOrder.nativeOrder())
        if (float) for (i in 0 until samples) out.putFloat(scratch[i])
        else for (i in 0 until samples) out.putShort((scratch[i] * 32767f).coerceIn(-32768f, 32767f).toInt().toShort())
        out.flip()
    }

    /** Bit-perfect: the bytes go out exactly as decoded (a mono sample is only written twice, once per side). */
    private fun passThrough(input: ByteBuffer, remaining: Int, float: Boolean) {
        val size = if (float) 4 else 2
        val out = replaceOutputBuffer(if (upmix) remaining * 2 else remaining)
        if (!upmix) out.put(input)
        else while (input.remaining() >= size) {
            val start = input.position()
            for (k in 0 until size) out.put(input.get(start + k))
            for (k in 0 until size) out.put(input.get(start + k))
            input.position(start + size)
        }
        out.flip()
    }

    override fun onFlush() = chain.reset()
    override fun onReset() { chain.reset(); applied = null; gainInfo = null; gainVersion = -1 }
}
