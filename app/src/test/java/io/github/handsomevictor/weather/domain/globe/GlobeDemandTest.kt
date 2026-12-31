package io.github.handsomevictor.weather.domain.globe

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class GlobeDemandTest {
    private val run = Instant.parse("2026-12-23T00:00:00Z")
    private fun pictures(name: String, count: Int) =
        GlobePictures(GlobeScale(0.0, 1.0, isLogarithmic = false), List(count) { GlobeFrame(run.plusSeconds(it * 10_800L), "$name$it") })

    private val forecast = GlobeForecast(
        run, run, "ECMWF", mapOf(GlobeLayer.Temperature to pictures("t", 5), GlobeLayer.Precipitation to pictures("p", 4)),
    )
    private val demand = GlobeDemand(forecast, GlobeLayer.Temperature, index = 2)

    /** Does one task after the other. Returns their names: "t2" was opened, "+p0" was only saved. */
    private fun GlobeDemand.work(start: GlobeProgress = GlobeProgress(), fails: Set<String> = emptySet()): List<String> {
        var progress = start
        val done = mutableListOf<String>()
        while (true) {
            val task = next(progress) ?: return done
            val file = task.frame.file
            done += if (task is GlobeTask.Open) file else "+$file"
            assertTrue(done.size < 50, "It never ends: $done")
            progress = when {
                file in fails -> progress.copy(failed = progress.failed + file, isBroken = true)
                task is GlobeTask.Open -> progress.copy(opened = progress.opened + file, saved = progress.saved + file, isBroken = false)
                else -> progress.copy(saved = progress.saved + file, isBroken = false)
            }
        }
    }

    @Test
    fun `the picture on the screen comes first, then the ones that the slider meets next, then the other layer`() =
        assertEquals(listOf("t2", "t3", "t4", "t1", "t0", "+p0", "+p1", "+p2", "+p3"), demand.work())

    @Test
    fun `on mobile data only the chosen picture is loaded, and while the time runs the next ones`() {
        assertEquals(listOf("t2"), demand.copy(isMetered = true).work())
        assertEquals(listOf("t2", "t3", "t4"), demand.copy(isMetered = true, isPlaying = true).work())
    }

    @Test
    fun `what is on the phone already costs nothing, so it is opened on mobile data too`() =
        assertEquals(listOf("t2", "t4", "t1"), demand.copy(isMetered = true).work(GlobeProgress(saved = setOf("t1", "t4", "p0"))))

    @Test
    fun `when the user decides about the updates, only what is on the phone is opened`() {
        val quiet = demand.copy(mayLoad = false)
        assertEquals(emptyList<String>(), quiet.work())
        assertEquals(listOf("t4", "t1"), quiet.work(GlobeProgress(saved = setOf("t1", "t4", "p0"))))
        assertEquals(listOf("t2"), quiet.copy(isPlaying = true).work(GlobeProgress(saved = setOf("t2"))))
    }

    @Test
    fun `after a failure nothing is loaded that nobody is waiting for`() {
        assertEquals(listOf("t2"), demand.work(fails = setOf("t2")))
        assertEquals(listOf("t2", "t3"), demand.work(fails = setOf("t3")))
        // What is saved can still be opened.
        assertEquals(listOf("t2", "t1"), demand.work(GlobeProgress(saved = setOf("t1")), fails = setOf("t2")).take(2))
    }

    @Test
    fun `a new choice is worked on before the rest`() {
        val progress = GlobeProgress(opened = setOf("t2"), saved = setOf("t2"))
        assertEquals("t0", demand.copy(index = 0).next(progress)?.frame?.file)
        assertEquals("p1", demand.copy(layer = GlobeLayer.Precipitation, index = 1).next(progress)?.frame?.file)
    }

    @Test
    fun `there is nothing to do when everything is there`() {
        val all = forecast.layers.values.flatMap { it.frames }.map { it.file }.toSet()
        assertNull(demand.next(GlobeProgress(opened = setOf("t0", "t1", "t2", "t3", "t4"), saved = all)))
    }

    /** Six days before the forecast and six days of it, as on the phone. The forecast begins at t48. */
    private val long = demand.copy(
        forecast = GlobeForecast(
            run.plusSeconds(48 * 10_800L), run, "ECMWF", mapOf(GlobeLayer.Temperature to pictures("t", 97), GlobeLayer.Precipitation to pictures("p", 96)),
        ),
        index = 52,
    )

    @Test
    fun `only the two days after the start of the forecast are loaded without a question`() {
        val done = long.work()
        assertEquals((48..64).map { "t$it" }.toSet() + (48..64).map { "p$it" }, done.map { it.trimStart('+') }.toSet())
        assertEquals("t52", done.first())
        // Another day is loaded when somebody looks at it, and nothing else of that day.
        assertEquals(listOf("t10"), long.copy(index = 10).work(GlobeProgress(saved = done.map { it.trimStart('+') }.toSet())))
    }

    @Test
    fun `only the day before and the day after are in the memory`() {
        val saved = long.forecast.layers.values.flatMap { it.frames }.map { it.file }.toSet()
        val opened = long.copy(index = 20).work(GlobeProgress(saved = saved))
        assertEquals((12..28).map { "t$it" }.toSet(), opened.toSet())
        assertEquals(17, long.copy(index = 20).near.size)
        assertEquals((0..8).map { "t$it" }, long.copy(index = 0).near.map { it.file })
    }

    @Test
    fun `while the finger moves, only what is on the phone is shown`() {
        val moving = long.copy(index = 20, isMoving = true)
        assertEquals(emptyList<String>(), moving.work())
        assertEquals(listOf("t20", "t22"), moving.work(GlobeProgress(saved = setOf("t20", "t22", "t40"))))
    }
}
