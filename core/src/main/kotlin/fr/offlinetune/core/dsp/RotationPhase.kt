package fr.offlinetune.core.dsp

/**
 * Where the « Son 8D » rotation stands, in turns (0…1). Advanced by the samples a player processes, at the current
 * speed: changing the speed changes how fast it moves, never where it is (no jump, no click). A player that starts
 * (crossfade) takes another player's position with [syncTo], so both songs turn together.
 */
class RotationPhase {
    @Volatile var turns = 0.0
        private set

    fun advance(frames: Int, periodSec: Float, sampleRate: Int) {
        val p = periodSec.coerceIn(4f, 20f).toDouble()
        val t = turns + frames / (p * sampleRate)
        turns = t - kotlin.math.floor(t)
    }

    fun syncTo(other: Double) { turns = other - kotlin.math.floor(other) }
}
