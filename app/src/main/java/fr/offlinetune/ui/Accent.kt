package fr.offlinetune.ui

/** A colour of a cover and how much of the cover it covers (from androidx Palette). */
data class Swatch(val rgb: Int, val population: Int)

/**
 * The app's accent colour from a cover: the colour that covers the most surface, provided it is colourful enough
 * (HSL saturation ≥ 0.25, lightness in 0.15–0.85) — so a pink background wins over a small red detail, and greys or
 * near-blacks are never picked. Null when no colour qualifies (the caller falls back to the most vivid one).
 */
fun pickAccent(swatches: List<Swatch>): Int? =
    swatches.filter { s -> val (sat, light) = hsl(s.rgb); sat >= 0.25f && light in 0.15f..0.85f }
        .maxByOrNull { it.population }?.rgb

/** HSL (saturation, lightness) of an ARGB colour, 0…1. */
private fun hsl(rgb: Int): Pair<Float, Float> {
    val r = (rgb shr 16 and 0xFF) / 255f
    val g = (rgb shr 8 and 0xFF) / 255f
    val b = (rgb and 0xFF) / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val l = (max + min) / 2
    val d = max - min
    val s = if (d == 0f) 0f else d / (1 - kotlin.math.abs(2 * l - 1))
    return s to l
}
