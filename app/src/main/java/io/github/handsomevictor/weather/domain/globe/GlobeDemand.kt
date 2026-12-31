package io.github.handsomevictor.weather.domain.globe

/** The next picture to work on. */
sealed interface GlobeTask {
    val frame: GlobeFrame

    /** Bring it into the memory, so that it can be drawn. Load it first when it is not on the phone. */
    data class Open(override val frame: GlobeFrame) : GlobeTask

    /** Only load it, for later. */
    data class Save(override val frame: GlobeFrame) : GlobeTask
}

/** How far the pictures are. All sets contain names of files. */
data class GlobeProgress(
    val opened: Set<String> = emptySet(),
    val saved: Set<String> = emptySet(),
    val failed: Set<String> = emptySet(),
    /** The last picture did not come. Then nothing is loaded that nobody is waiting for. */
    val isBroken: Boolean = false,
)

/** What the user looks at. */
data class GlobeDemand(
    val forecast: GlobeForecast,
    val layer: GlobeLayer,
    /** The picture on the screen. */
    val index: Int,
    val isPlaying: Boolean = false,
    /** On a connection that counts the data, only what the user has chosen is loaded. */
    val isMetered: Boolean = false,
    /** False when the user wants to decide when something is loaded. Then only what is on the phone is shown. */
    val mayLoad: Boolean = true,
) {
    /** On the screen now, and while the time runs also the next ones. */
    private val needed: List<GlobeFrame> get() = forecast.layers.getValue(layer).frames.drop(index).take(if (isPlaying) AHEAD else 1)

    /** Null when there is nothing to do. */
    fun next(progress: GlobeProgress): GlobeTask? {
        fun GlobeFrame.isMissing() = file !in progress.opened && file !in progress.failed
        fun GlobeFrame.canOpen(mayLoad: Boolean) = isMissing() && (mayLoad || file in progress.saved)
        needed.firstOrNull { it.canOpen(mayLoad) }?.let { return GlobeTask.Open(it) }

        // The others in the order in which somebody who moves the slider will meet them.
        val frames = forecast.layers.getValue(layer).frames
        val mayLoadOthers = mayLoad && !isMetered && !progress.isBroken
        val others = frames.drop(index + 1) + frames.take(index).asReversed()
        others.firstOrNull { it.canOpen(mayLoadOthers) }?.let { return GlobeTask.Open(it) }

        if (!mayLoadOthers) return null
        return forecast.layers.values.flatMap { it.frames }
            .firstOrNull { it.file !in progress.saved && it.file !in progress.failed }?.let { GlobeTask.Save(it) }
    }

    private companion object {
        const val AHEAD = 3
    }
}
