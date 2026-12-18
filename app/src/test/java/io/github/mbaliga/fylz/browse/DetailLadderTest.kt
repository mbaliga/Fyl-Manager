package io.github.mbaliga.fylz.browse

import io.github.mbaliga.fylz.model.ViewMode
import kotlin.math.exp
import org.junit.Test
import org.junit.Assert.assertEquals

class DetailLadderTest {

    @Test fun laddersFromMostDetailToMostItems() {
        assertEquals(listOf(ViewMode.DETAILS, ViewMode.LIST, ViewMode.GRID, ViewMode.SMALL_GRID), DetailLadder.rungs)
    }

    @Test fun pinchingInStepsTowardSmallIconsAndStopsAtTheEnds() {
        assertEquals(ViewMode.LIST, DetailLadder.stepped(ViewMode.DETAILS, 1))
        assertEquals(ViewMode.GRID, DetailLadder.stepped(ViewMode.LIST, 1))
        assertEquals(ViewMode.SMALL_GRID, DetailLadder.stepped(ViewMode.GRID, 1))
        assertEquals(ViewMode.SMALL_GRID, DetailLadder.stepped(ViewMode.SMALL_GRID, 1))
        assertEquals(ViewMode.DETAILS, DetailLadder.stepped(ViewMode.DETAILS, -1))
        assertEquals(ViewMode.DETAILS, DetailLadder.stepped(ViewMode.SMALL_GRID, -9))
    }

    @Test fun jitterDoesNotStep() {
        var r = 0f
        repeat(200) { r = stepPinch(r, if (it % 2 == 0) 1.01f else 0.99f).also { a -> assertEquals(0, a.steps) }.residual }
    }

    @Test fun aDeliberatePinchStepsOnceAndKeepsTheRemainder() {
        // spread +30% in one go: one step out, with a little left over
        val out = stepPinch(0f, 1.3f)
        assertEquals(1, out.steps)
        // and pinching in by the same factor crosses back the other way
        val back = stepPinch(0f, 1f / 1.3f)
        assertEquals(-1, back.steps)
    }

    @Test fun manySmallFramesAddUpLikeOneBigOne() {
        var r = 0f
        var steps = 0
        val frame = exp(0.05f)
        repeat(10) { val a = stepPinch(r, frame); steps += a.steps; r = a.residual } // total ln = 0.5 → two steps
        assertEquals(2, steps)
    }
}
