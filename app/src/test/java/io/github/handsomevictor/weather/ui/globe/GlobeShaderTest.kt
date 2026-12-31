package io.github.handsomevictor.weather.ui.globe

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w600dp-h600dp-mdpi")
class GlobeShaderTest {
    @get:Rule
    val compose = createComposeRule()
    private val drawing by lazy { GlobeDrawing(compose, ApplicationProvider.getApplicationContext()) }

    /** Android draws no shader with the processor. */
    @Before
    fun drawLikeAPhone() {
        System.setProperty(RENDER_MODE, "hardware")
        drawing.show()
    }

    @After
    fun drawAsBefore() {
        System.clearProperty(RENDER_MODE)
    }

    @Test
    fun `a place is drawn where a finger finds it`() = drawing.aPlaceIsDrawnWhereAFingerFindsIt()

    @Test
    fun `there is no seam at 180 degrees and at the poles`() = drawing.thereIsNoSeam()

    @Test
    fun `there are no blocks on a large globe`() = drawing.thereAreNoBlocks()

    @Test
    fun `two moments and the ground are mixed`() = drawing.picturesAreMixed()

    @Test
    fun `more detail is at the same place`() = drawing.moreDetailIsAtTheSamePlace()

    @Test
    fun `next to the globe there is nothing`() = drawing.nextToTheGlobeThereIsNothing()

    @Test
    fun `coasts and borders are at their places`() = drawing.coastsAndBordersAreAtTheirPlaces()

    private companion object {
        const val RENDER_MODE = "robolectric.pixelCopyRenderMode"
    }
}
