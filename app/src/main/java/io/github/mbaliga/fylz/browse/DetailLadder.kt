package io.github.mbaliga.fylz.browse

import io.github.mbaliga.fylz.model.ViewMode
import kotlin.math.ln

/**
 * The four levels of detail a folder can be shown at, ordered from the most said about each item
 * to the most items on screen. Pinching in steps down this ladder (zooming out: details → list →
 * large icons → small icons); pinching out steps back up. Both ends are closed, not a wrap.
 */
object DetailLadder {

    val rungs: List<ViewMode> = listOf(ViewMode.DETAILS, ViewMode.LIST, ViewMode.GRID, ViewMode.SMALL_GRID)

    /** Where [mode] sits on the ladder. */
    fun rungOf(mode: ViewMode): Int = rungs.indexOf(mode).coerceAtLeast(0)

    /** [mode] moved [delta] rungs (positive = fewer details, more items), clamped to the ladder. */
    fun stepped(mode: ViewMode, delta: Int): ViewMode = rungs[(rungOf(mode) + delta).coerceIn(0, rungs.lastIndex)]

    fun label(mode: ViewMode): String = when (mode) {
        ViewMode.DETAILS -> "Details"
        ViewMode.LIST -> "List"
        ViewMode.GRID -> "Large icons"
        ViewMode.SMALL_GRID -> "Small icons"
    }
}

/** One frame's result: whole steps crossed (positive = fingers spread, i.e. pinch OUT) and what is left over. */
data class PinchAccumulation(val steps: Int, val residual: Float)

/** How much accumulated pinch (natural-log of the spread ratio) makes one step: about a 25% change in spread. */
const val PINCH_STEP_THRESHOLD = 0.22f

/**
 * Folds one frame's spread ratio into whole steps. `ln` makes the multiplicative ratio additive so
 * the residual can carry across frames without drifting; a few percent of jitter never crosses the
 * threshold, a deliberate "one more notch" pinch does.
 */
fun stepPinch(residual: Float, scaleFactor: Float, threshold: Float = PINCH_STEP_THRESHOLD): PinchAccumulation {
    require(scaleFactor > 0f) { "scaleFactor must be positive, was $scaleFactor" }
    require(threshold > 0f) { "threshold must be positive, was $threshold" }
    var acc = residual + ln(scaleFactor)
    var steps = 0
    while (acc >= threshold) { steps += 1; acc -= threshold }
    while (acc <= -threshold) { steps -= 1; acc += threshold }
    return PinchAccumulation(steps, acc)
}
