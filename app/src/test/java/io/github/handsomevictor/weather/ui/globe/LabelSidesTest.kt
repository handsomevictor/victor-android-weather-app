package io.github.handsomevictor.weather.ui.globe

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import io.github.handsomevictor.weather.ui.globe.LabelSide.Above
import io.github.handsomevictor.weather.ui.globe.LabelSide.Below
import io.github.handsomevictor.weather.ui.globe.LabelSide.Left
import io.github.handsomevictor.weather.ui.globe.LabelSide.Right
import io.kotest.property.Arb
import io.kotest.property.arbitrary.bind
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.map
import io.kotest.property.arbitrary.numericFloat
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** On which side of its dot the label of a place is. A label is 30 x 16 pixels, and its text is far away from everything by 4 of them. */
class LabelSidesTest {
    private fun spot(key: Any, x: Float, y: Float, hasLabel: Boolean = true, avoids: List<Rect> = emptyList()) = Offset(x, y).let {
        LabelSpot(key, it, Rect(it, radius = 5f), Size(30f, 16f).takeIf { hasLabel }, distance = 9f, avoids)
    }

    private val page = Rect(0f, 0f, 400f, 600f)
    private fun sides(vararg spots: LabelSpot, covers: List<Rect> = emptyList(), before: Map<Any, LabelSide?> = emptyMap()) =
        labelSides(spots.toList(), LabelRoom(page, covers), before, gap = GAP, lead = LEAD)

    private val buttons = Rect(16f, 30f, 300f, 78f)
    private fun nextToButtons(y: Float, before: LabelSide?) = sides(spot(1, 100f, y), covers = listOf(buttons), before = mapOf(1 to before))[1]

    @Test
    fun `with room around it, a label is above its dot`() =
        assertEquals(mapOf(1 to Above, 2 to Above, 3 to Above), sides(spot(1, 100f, 100f), spot(2, 135f, 100f), spot(3, 100f, 130f)))

    @Test
    fun `a label under the buttons goes to the other side, and one over the card stays`() {
        val card = Rect(16f, 400f, 384f, 588f)
        assertEquals(mapOf(1 to Below, 2 to Above), sides(spot(1, 100f, 90f), spot(2, 100f, 390f), covers = listOf(buttons, card)))
        // In the narrow gap between the two there is only room beside the dot.
        val high = card.copy(top = 104f)
        assertEquals(mapOf(1 to Right, 2 to Left), sides(spot(1, 100f, 91f), spot(2, 370f, 91f), covers = listOf(Rect(0f, 0f, 400f, 78f), high)))
    }

    @Test
    fun `at the edge of the page a label goes inwards`() = assertEquals(
        mapOf(1 to Right, 2 to Left, 3 to Below, 4 to Above),
        sides(spot(1, 12f, 300f), spot(2, 388f, 300f), spot(3, 200f, 12f), spot(4, 200f, 588f)),
    )

    /** The dot is enough to see that there is a place. */
    @Test
    fun `without a free side there is no label`() {
        val around = listOf(Rect(60f, 60f, 140f, 90f), Rect(60f, 110f, 140f, 140f))
        assertEquals(emptyMap<Any, LabelSide>(), sides(spot(1, 100f, 100f), covers = around + Rect(110f, 0f, 200f, 200f) + Rect(0f, 0f, 90f, 200f)))
    }

    @Test
    fun `a dot that is covered has no label`() =
        assertEquals(mapOf(2 to Below), sides(spot(1, 100f, 74f), spot(2, 200f, 84f), covers = listOf(buttons)))

    @Test
    fun `of two places close to each other, the first one has the better side`() {
        assertEquals(mapOf(1 to Above, 2 to Below), sides(spot(1, 100f, 100f), spot(2, 120f, 100f)))
        // Above, it would lie on the dot of the second one.
        assertEquals(mapOf(1 to Below, 2 to Above), sides(spot(1, 100f, 100f), spot(2, 105f, 82f)))
        // It comes back when it is clearly free again. The label ends 25 pixels above its dot, and the other dot is 5 pixels large.
        for ((y, side) in listOf(69f to Below, 63f to Below, 62f to Above)) {
            assertEquals(side, sides(spot(1, 100f, 100f), spot(2, 105f, y), before = mapOf(1 to Below, 2 to Above))[1], "$y")
        }
    }

    @Test
    fun `two places that look like one have one label`() {
        assertEquals(mapOf(1 to Above), sides(spot(1, 100f, 100f), spot(2, 103f, 102f)))
        assertEquals(mapOf(2 to Above), sides(spot(1, 100f, 100f, hasLabel = false), spot(2, 103f, 102f)))
    }

    @Test
    fun `a label stays away from what it has to avoid, and a dot in there has none`() {
        val ring = listOf(Rect(Offset(100f, 82f), radius = 14f))
        assertEquals(Below, sides(spot(1, 100f, 105f, avoids = ring))[1])
        assertEquals(null, sides(spot(1, 100f, 98f, avoids = ring))[1])
    }

    /** One step up and one step down, as a finger does that wants to hold still. */
    @Test
    fun `a label comes back to the better side only when there is more room than it needs`() {
        // Above needs 9 + 16 + 4 pixels to the buttons.
        assertEquals(Above, nextToButtons(y = 107f, before = Above))
        assertEquals(Below, nextToButtons(y = 106f, before = Above))
        assertEquals(Below, nextToButtons(y = 107f, before = Below))
        assertEquals(Below, nextToButtons(y = 114f, before = Below))
        assertEquals(Above, nextToButtons(y = 115f, before = Below))
        // The same for a label that is not there.
        assertEquals(Below, nextToButtons(y = 83f, before = Below))
        assertEquals(null, nextToButtons(y = 82f, before = Below))
        assertEquals(null, nextToButtons(y = 86f, before = null))
        assertEquals(Below, nextToButtons(y = 87f, before = null))
    }

    private val anySpots = Arb.list(
        Arb.bind(Arb.numericFloat(-20f, 420f), Arb.numericFloat(-20f, 620f), Arb.boolean()) { x, y, hasLabel -> Triple(x, y, hasLabel) }, 1..12,
    ).map { places -> places.mapIndexed { index, (x, y, hasLabel) -> spot(index, x, y, hasLabel) } }
    private val anyCovers = Arb.list(
        Arb.bind(Arb.numericFloat(0f, 380f), Arb.numericFloat(0f, 580f), Arb.numericFloat(10f, 300f), Arb.numericFloat(10f, 200f)) { x, y, w, h -> Rect(x, y, x + w, y + h) }, 0..4,
    )

    @Test
    fun `nothing ever cuts a label, and no label lies on another or on its dot`() = runBlocking<Unit> {
        checkAll(anySpots, anyCovers) { spots, covers ->
            val sides = sides(*spots.toTypedArray(), covers = covers)
            val labels = sides.map { (key, side) -> spots[key as Int].areaAt(side) }
            for ((index, label) in labels.withIndex()) {
                assertTrue(label.left >= GAP && label.top >= GAP && label.right <= page.right - GAP && label.bottom <= page.bottom - GAP, "$label")
                for (spot in spots) if (spot.key in sides) assertTrue(!label.overlaps(spot.mark), "$label ${spot.key}")
                for (other in covers + labels.drop(index + 1)) assertTrue(!label.inflate(GAP - 0.01f).overlaps(other), "$label $other")
            }
        }
    }

    @Test
    fun `while nothing moves, no label changes its side`() = runBlocking<Unit> {
        checkAll(anySpots, anyCovers) { spots, covers ->
            val all = spots.map { it.key }
            val first = sides(*spots.toTypedArray(), covers = covers)
            assertEquals(first, sides(*spots.toTypedArray(), covers = covers, before = all.associateWith { first[it] }))
        }
    }

    /** Every label after each step of a finger that moves the places by the same small way, there and back. */
    private fun tremble(spots: List<LabelSpot>, covers: List<Rect>, x: Float, y: Float): List<Map<Any, LabelSide>> {
        // The places also move against each other, as they do on a globe that turns.
        val moved = spots.mapIndexed { index, it ->
            val sign = if (index % 2 == 0) 1 else -1
            spot(it.key, it.dot.x + sign * x, it.dot.y + sign * y, hasLabel = it.size != null)
        }
        return (1..STEPS).runningFold(sides(*spots.toTypedArray(), covers = covers)) { last, step ->
            sides(*(if (step % 2 == 1) moved else spots).toTypedArray(), covers = covers, before = spots.associate { it.key to last[it.key] })
        }
    }

    /** It may have to look for another side first. But it never goes there and back again and again. */
    @Test
    fun `while a finger trembles, the labels come to rest`() = runBlocking<Unit> {
        checkAll(anySpots, anyCovers, Arb.numericFloat(-1.5f, 1.5f), Arb.numericFloat(-1.5f, 1.5f)) { spots, covers, x, y ->
            val steps = tremble(spots, covers, x, y)
            assertEquals(emptyList<Int>(), (STEPS_TO_REST + 1..STEPS).filter { steps[it] != steps[it - 1] }, "$steps")
            for (spot in spots) {
                val moves = steps.zipWithNext().count { (before, after) -> before[spot.key] != after[spot.key] }
                assertTrue(moves <= 2, "${spot.key} $steps")
            }
        }
    }

    /** With a little less room above, and not enough additional room beside it. Few places are exactly there. */
    @Test
    fun `in a corner, a label goes away and comes back on the other side, and stays there`() =
        assertEquals(listOf(Above, null, Left, Left, Left), tremble(listOf(spot(1, 380.9f, 578.7f)), emptyList(), 0.3f, 1.4f).take(5).map { it[1] })

    private companion object {
        const val GAP = 4f
        const val LEAD = 8f
        const val STEPS = 12
        const val STEPS_TO_REST = 3
    }
}
