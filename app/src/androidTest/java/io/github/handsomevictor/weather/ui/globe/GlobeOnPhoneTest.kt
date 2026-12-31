package io.github.handsomevictor.weather.ui.globe

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The same as GlobeShaderTest, with the graphics chip of a phone. */
@RunWith(AndroidJUnit4::class)
class GlobeOnPhoneTest {
    @get:Rule
    val compose = createComposeRule()
    private val drawing by lazy { GlobeDrawing(compose, InstrumentationRegistry.getInstrumentation().targetContext) }

    @Before
    fun show() = drawing.show()

    @Test
    fun aPlaceIsDrawnWhereAFingerFindsIt() = drawing.aPlaceIsDrawnWhereAFingerFindsIt()

    @Test
    fun thereIsNoSeam() = drawing.thereIsNoSeam()

    @Test
    fun thereAreNoBlocks() = drawing.thereAreNoBlocks()

    @Test
    fun picturesAreMixed() = drawing.picturesAreMixed()

    @Test
    fun moreDetailIsAtTheSamePlace() = drawing.moreDetailIsAtTheSamePlace()

    @Test
    fun nextToTheGlobeThereIsNothing() = drawing.nextToTheGlobeThereIsNothing()

    @Test
    fun coastsAndBordersAreAtTheirPlaces() = drawing.coastsAndBordersAreAtTheirPlaces()
}
