package io.github.handsomevictor.weather.ui.weather.sky

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.PowerManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.handsomevictor.weather.domain.Sky
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * The sky of [sky] over the whole page: its colour, the sun or the stars, clouds, fog, rain, snow and lightning.
 *
 * Everything that moves only changes the drawing. It stands still while the app or the page is not visible, while something else is in front of
 * the app, while the phone saves power, and when the user has removed animations. Each of the layers is only drawn again when something in it
 * has moved: the whole sky in every frame makes the page scroll badly.
 *
 * @param isVisible whether anything of the page is on the screen. Asked in every frame.
 * @param isBusy whether the page moves. Then the clouds wait, and nobody sees that. Asked in every frame.
 * @param front the texts and the cards on it. Behind the texts the sky stays dark enough for them, and nothing bright falls.
 */
@Composable
internal fun SkyBackground(
    sky: Sky,
    modifier: Modifier = Modifier,
    isVisible: () -> Boolean = { true },
    isBusy: () -> Boolean = { false },
    front: InFront = Nothing,
) {
    val colors = skyColors()
    val shown = rememberChanging(sky)
    val clock = rememberSkyClock(shown, isVisible, isBusy)
    val painter = remember(colors) { SkyPainter(colors) }
    // Layers of their own, so that nothing else is recorded again when one of them moves. In the wind some drops are beside the page. The next
    // page is there, and they must not fall in front of its cards.
    Box(modifier.fillMaxSize().clipToBounds()) {
        Spacer(Modifier.fillMaxSize().graphicsLayer {}.drawBehind { with(painter) { air(shown.now, clock.slow, front) } })
        Spacer(Modifier.fillMaxSize().enlarged(CLOUD_SCALE).drawBehind { with(painter) { clouds(shown.now, clock.slow, clock.cloudWay, front) } })
        Spacer(Modifier.fillMaxSize().drawBehind { with(painter) { shade(shown.now, front) } })
        Spacer(Modifier.fillMaxSize().graphicsLayer {}.drawBehind { with(painter) { quick(shown.now, clock, front) } })
    }
}

private object Nothing : InFront

/** Drawn in a small picture, which is then enlarged [scale] times. */
private fun Modifier.enlarged(scale: Int): Modifier = layout { measurable, constraints ->
    val (width, height) = constraints.maxWidth to constraints.maxHeight
    val small = measurable.measure(Constraints.fixed((width + scale - 1) / scale, (height + scale - 1) / scale))
    layout(width, height) {
        small.placeWithLayer(0, 0) {
            scaleX = scale.toFloat()
            scaleY = scaleX
            transformOrigin = TransformOrigin(0f, 0f)
            compositingStrategy = CompositingStrategy.Offscreen
        }
    }
}

/** One sky slowly turns into the next one, for example when a refresh brings rain. */
@Stable
private class ChangingSky(first: Sky) {
    private var from by mutableStateOf(first)
    private var to by mutableStateOf(first)
    private val part = Animatable(1f)
    val now: Sky get() = part.value.let { if (it >= 1f) to else from.towards(to, it) }

    suspend fun change(sky: Sky, isSlow: Boolean, animate: suspend (Animatable<Float, *>) -> Unit) {
        if (sky != to) {
            from = now
            to = sky
            if (isSlow) part.snapTo(0f)
        } else if (part.value >= 1f) {
            return
        }
        // Also when animations are turned off on the way from one sky to the next one.
        if (isSlow) animate(part) else part.snapTo(1f)
    }
}

@Composable
private fun rememberChanging(sky: Sky): ChangingSky {
    val changing = remember { ChangingSky(sky) }
    val motion = MaterialTheme.motionScheme.slowEffectsSpec<Float>()
    val reduceMotion = LocalReduceMotion.current
    LaunchedEffect(sky, reduceMotion) { changing.change(sky, isSlow = !reduceMotion) { it.animateTo(1f, motion) } }
    return changing
}

/** The time in seconds. Whatever reads one of the two is drawn again when it changes. */
@Stable
internal class SkyClock {
    /** Not from zero, so that the sky is already full when it appears. */
    private var time = 100.0

    /** For rain, snow, lightning and shooting stars. It stands still when there is nothing of that. */
    var fast by mutableDoubleStateOf(time)
        private set

    /** For clouds, stars and the light of the sun. */
    var slow by mutableDoubleStateOf(time)
        private set

    /**
     * How far the clouds have come, in widths of the page. Added up, because another wind only changes their speed: calculated from the time,
     * all of them would jump when a refresh brings another wind.
     */
    var cloudWay = 1.0
        private set

    /** Otherwise a flash of lightning could stay on the screen. */
    var isRunning by mutableStateOf(false)
    private var lastFast = 0L
    private var lastSlow = 0L

    fun start(now: Long) {
        lastFast = now
        lastSlow = now
    }

    /** @return whether nothing slow will change for a while. */
    fun tick(now: Long, sky: Sky, isBusy: Boolean): Boolean {
        val passed = now - lastFast
        if (passed >= FAST_NANOS) {
            lastFast = now
            time += seconds(passed)
            // Once more after the end of a shooting star, so that it goes away.
            if (needsEveryFrame(sky) || hasShootingStar(sky, fast)) fast = time
        }
        val slowPassed = now - lastSlow
        if (isBusy) {
            lastSlow = now
        } else if (slowPassed >= if (sky.clouds > 0 || sky.fog > 0) CLOUD_NANOS else SLOW_NANOS) {
            lastSlow = now
            cloudWay += seconds(slowPassed) * cloudSpeed(sky.wind)
            slow += seconds(slowPassed)
        } else {
            return false
        }
        return true
    }

    fun needsEveryFrame(sky: Sky) = sky.isQuick() || hasShootingStar(sky, time)

    private fun hasShootingStar(sky: Sky, seconds: Double) = starlight(sky) > 0 && shootingStar(seconds) != null

    private fun seconds(nanos: Long) = min(nanos, LONGEST_FRAME_NANOS) / 1e9
}

/** Something falls or flashes. */
private fun Sky.isQuick() = rain > 0 || snow > 0 || thunder > 0

private fun starlight(sky: Sky) = (1 - sky.unknown) * (1 - sky.daylight) * (1 - smooth(0.2f, 0.95f, sky.clouds)) * (1 - sky.fog) * (1 - 0.7f * sky.twilight)

@Composable
private fun rememberSkyClock(sky: ChangingSky, isVisible: () -> Boolean, isBusy: () -> Boolean): SkyClock {
    val clock = remember { SkyClock() }
    val visible by rememberUpdatedState(isVisible)
    val busy by rememberUpdatedState(isBusy)
    val lifecycle = LocalLifecycleOwner.current
    val window = LocalWindowInfo.current
    val savesPower = savesPower()
    if (LocalReduceMotion.current || savesPower) return clock
    LaunchedEffect(clock, sky, lifecycle, window) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // Below the notifications the app is still resumed, but its window has no focus.
            snapshotFlow { window.isWindowFocused }.collectLatest { isInFront -> if (isInFront) clock.run(sky, { visible() }, { busy() }) }
        }
    }
    return clock
}

private suspend fun SkyClock.run(sky: ChangingSky, isVisible: () -> Boolean, isBusy: () -> Boolean) {
    try {
        isRunning = true
        withInfiniteAnimationFrameNanos(::start)
        var isDone = true
        while (true) {
            // Nobody has to wake up for frames that would show nothing new.
            if (!isVisible() || isDone && !needsEveryFrame(sky.now)) delay(NOTHING_NEW_MILLIS)
            withInfiniteAnimationFrameNanos { now ->
                isDone = !isVisible() || tick(now, sky.now, isBusy())
                if (!isVisible()) start(now)
            }
        }
    } finally {
        isRunning = false
    }
}

/**
 * In widths of the page in one second, to the right. Somebody who looks at the page for a moment must see that the clouds move: without wind
 * they need about 35 seconds for the whole width, in a storm about 10.
 */
internal fun cloudSpeed(wind: Float): Float = (0.028f + 0.07f * abs(wind)) * if (wind < 0) -1 else 1

/** 60 pictures in one second are enough for rain, also on a faster screen. A little less, because no frame is exact. */
private const val FAST_NANOS = 12_000_000L

/** Clouds have no edges, so 30 are enough. The drops of heavy rain that are far away are a part of their picture. */
private const val CLOUD_NANOS = 28_000_000L

/** Stars and the light of the sun only change a little, so 20 are enough. */
private const val SLOW_NANOS = 45_000_000L

/** Shorter than [CLOUD_NANOS], because the next frame only comes after it. With 30, every second picture of the clouds came one frame too late. */
private const val NOTHING_NEW_MILLIS = 20L

@Composable
private fun savesPower(): Boolean {
    val context = LocalContext.current
    val power = remember(context) { context.getSystemService(PowerManager::class.java) }
    var saves by remember { mutableStateOf(power.isPowerSaveMode) }
    LifecycleResumeEffect(power) {
        saves = power.isPowerSaveMode
        // It can be turned on from the quick settings, while the page stays open behind them.
        val changes = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                saves = power.isPowerSaveMode
            }
        }
        ContextCompat.registerReceiver(context, changes, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        onPauseOrDispose { context.unregisterReceiver(changes) }
    }
    return saves
}

/** Draws one sky. It keeps its shader and its lists of numbers, so that a frame needs almost no new memory. */
private class SkyPainter(private val colors: SkyColors) {
    private val shader = RuntimeShader(CLOUD_SHADER)
    private val cloudBrush = ShaderBrush(shader)
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private var numbers = FloatArray(0)
    private var sorted = FloatArray(0)
    private var levels = IntArray(0)
    private val texts = TextPlaces()
    private val textArea = Path()
    private val bolt = Path()
    private val branches = Path()
    private var boltOf = Double.NaN
    private val cover = Path()

    /** The colours of [colored]. They only change while one sky turns into another one, and with the texts. */
    private var colored: Sky? = null
    private var coloredCorner = Offset.Zero
    private var stops = colors.of(Sky(0f))
    private var shadeIsNeeded = 0f

    /** So strong can a star and a flash of lightning be behind the texts. */
    private var readableStar = 0f
    private var readableFlash = 0f

    private fun room(size: Int): FloatArray {
        if (numbers.size < size) numbers = FloatArray(size + size / 2)
        return numbers
    }

    private fun DrawScope.color(sky: Sky, front: InFront) {
        val corner = front.textCorner / size.width
        if (sky == colored && corner == coloredCorner) return
        colored = sky
        coloredCorner = corner
        stops = colors.of(sky)
        val cloud = if (sky.clouds > 0) 0.55f * strength(sky) * smooth(0.1f, 0.8f, sky.clouds) else 0f
        // Where the sun is close, and where the sky is bright without it.
        val air = maxOf(sunlit(sky, corner), lerp(stops.middle, colors.sunlight(sky), 0.2f * sunshine(sky)), compareBy { it.luminance() })
        // The clouds, and in front of them the rain that is far away.
        val clouds = lerp(air, colors.brightCloud(sky), maxOf(cloud, 0.68f * sky.fog))
        val brightest = lerp(clouds, colors.brightCloud(sky), 0.34f * veil(sky))
        shadeIsNeeded = colors.shadeFor(brightest, darkEnough(sky))
        // Where the sky is brightest.
        val behindTexts = colors.shade.copy(alpha = shadeIsNeeded).compositeOver(brightest)
        readableStar = colors.readable(colors.star, behindTexts)
        readableFlash = colors.readable(colors.lightning, behindTexts)
    }

    /** Whatever falls makes it a little brighter behind the texts, and a flash of lightning a lot. */
    private fun darkEnough(sky: Sky) = lerp(lerp(DARK_ENOUGH, DARK_ENOUGH_FOR_DROPS, (4 * maxOf(sky.rain, sky.snow)).coerceAtMost(1f)), DARK_ENOUGH_FOR_LIGHTNING, sky.thunder)

    /** How much of [CLOUD_SHADER]'s rain far away there is. */
    private fun veil(sky: Sky) = smooth(0.4f, 1f, sky.rain)

    /** How much the clouds hide of the air behind them. */
    private fun strength(sky: Sky) = (0.68f + 0.14f * sky.gloom) * (1 - 0.6f * sky.fog) * (1 - sky.unknown)

    fun DrawScope.air(sky: Sky, seconds: Double, front: InFront) {
        color(sky, front)
        drawRect(Brush.verticalGradient(0f to stops.top, MIDDLE to stops.middle, 1f to stops.bottom))
        val stars = starlight(sky)
        if (stars > 0) stars(stars, seconds, front)
        val sun = sunshine(sky)
        if (sun > 0) sun(sun, colors.sunlight(sky), seconds)
    }

    private fun sunshine(sky: Sky) =
        (sky.daylight * (1 - smooth(0.3f, 0.95f, sky.clouds)) + 0.7f * sky.twilight * (1 - sky.clouds)).coerceAtMost(1f) * (1 - sky.fog) * (1 - sky.unknown)

    /** The colour of the sky at this [place], which is measured in widths of the page, when the sun is as bright as it gets. */
    private fun DrawScope.sunlit(sky: Sky, place: Offset): Color {
        val down = (place.y * size.width / size.height / MIDDLE).coerceIn(0f, 1f)
        val strength = sunshine(sky)
        val light = colors.sunlight(sky)
        val distance = (place - Offset(SUN_X, SUN_Y)).getDistance()
        val air = SUN.fold(lerp(stops.top, stops.middle, down)) { behind, (reach, most) ->
            val way = distance / reach
            val rays = strength * most * if (way < HALO) lerp(1f, IN_HALO, way / HALO) else IN_HALO * (1 - (way - HALO) / (1 - HALO)).coerceAtLeast(0f)
            fun screen(one: Float, other: Float) = 1 - (1 - one) * (1 - rays * other)
            Color(screen(behind.red, light.red), screen(behind.green, light.green), screen(behind.blue, light.blue))
        }
        return light.copy(alpha = strength * BEAMS * BEAMS_BEHIND_TEXT * exp(-distance * BEAMS_FADE)).compositeOver(air)
    }

    /** Its light spreads from beyond the upper right corner. It breathes slowly. */
    private fun DrawScope.sun(strength: Float, color: Color, seconds: Double) {
        val breath = 0.94f + 0.06f * sin(seconds * 0.5).toFloat()
        val center = Offset(SUN_X * size.width, SUN_Y * size.width)
        for ((reach, light) in SUN) {
            val radius = reach * size.width
            val rays = Brush.radialGradient(
                0f to color.copy(alpha = strength * light * breath), HALO to color.copy(alpha = strength * light * breath * IN_HALO), 1f to Color.Transparent,
                center = center, radius = radius,
            )
            drawCircle(rays, radius, center, blendMode = BlendMode.Screen)
        }
    }

    /**
     * They twinkle in groups. The lower ones are weaker, as in the haze above a city. So are those behind the texts: a bright one looks like a
     * full stop there, and makes the letter in front of it hard to read.
     */
    private fun DrawScope.stars(strength: Float, seconds: Double, front: InFront) {
        val points = room(2 * STARS_IN_GROUP)
        // They stand still while the page scrolls, so they keep away from every place where a text will be.
        texts.clear()
        front.addTexts(texts, everywhere = true)
        val (margin, reach) = BESIDE_TEXT.dp.toPx() to 1.dp.toPx()
        for (group in 0 until STAR_GROUPS) {
            val height = size.height * (0.35f + 0.5f * group / STAR_GROUPS)
            // The bright ones from the beginning of the list, the others from its end.
            var bright = 0
            var weak = 2 * STARS_IN_GROUP
            for (star in 0 until STARS_IN_GROUP) {
                val index = group * STARS_IN_GROUP + star
                val x = scatter(index, 31) * size.width
                val y = scatter(index, 32) * height
                val at = if (texts.nearness(x, y, x, y, margin, reach) > 0) { weak -= 2; weak } else { bright += 2; bright - 2 }
                points[at] = x
                points[at + 1] = y
            }
            val twinkle = 0.62f + 0.38f * sin(seconds * (0.7f + 0.23f * group) + group * 1.9f).toFloat()
            val light = strength * twinkle * (1 - 0.6f * group / STAR_GROUPS)
            pen.strokeWidth = (1f + 1.3f * scatter(group, 33)).dp.toPx()
            pen.color = colors.star.copy(alpha = light).toArgb()
            drawContext.canvas.nativeCanvas.drawPoints(points, 0, bright, pen)
            pen.color = colors.star.copy(alpha = minOf(BEHIND_TEXT * light, readableStar)).toArgb()
            drawContext.canvas.nativeCanvas.drawPoints(points, weak, 2 * STARS_IN_GROUP - weak, pen)
        }
    }

    private fun DrawScope.shootingStar(number: Int, way: Float, strength: Float) {
        val start = Offset((0.25f + 0.7f * scatter(number, 35)) * size.width, 0.22f * scatter(number, 36) * size.height)
        val whole = Offset(-0.42f, 0.2f + 0.12f * scatter(number, 37)) * size.width
        val head = start + whole * way
        val tail = start + whole * maxOf(0f, way - 0.35f)
        val light = strength * (1 - way) * minOf(1f, way * 6)
        val brush = Brush.linearGradient(listOf(Color.Transparent, colors.star.copy(alpha = light)), tail, head)
        besideTexts(BESIDE_TEXT) { drawLine(brush, tail, head, 1.8.dp.toPx(), StrokeCap.Round) }
    }

    /** For the few things that are too bright to be seen behind a text, or closer to it than [margin] in dp. */
    private inline fun DrawScope.besideTexts(margin: Float, draw: DrawScope.() -> Unit) {
        textArea.reset()
        texts.addTo(textArea, margin.dp.toPx())
        clipPath(textArea, ClipOp.Difference, draw)
    }

    /** The picture of the clouds is smaller than the page. */
    fun DrawScope.clouds(sky: Sky, seconds: Double, way: Double, front: InFront) {
        val sun = sunshine(sky)
        if (sky.clouds <= 0f && sky.fog <= 0f && sun <= 0f) return
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("seconds", seconds.toFloat())
        shader.setFloatUniform("cover", sky.clouds)
        shader.setFloatUniform("fog", sky.fog)
        shader.setFloatUniform("rain", veil(sky))
        shader.setFloatUniform("slant", slant(sky))
        shader.setFloatUniform("sun", sun)
        shader.setFloatUniform("sunAt", SUN_X, SUN_Y)
        shader.setFloatUniform("cloudWay", way.toFloat())
        shader.setFloatUniform("strength", if (sky.clouds <= 0f) 0f else strength(sky))
        shader.setFloatUniform("textEnd", front.textEnd / CLOUD_SCALE / size.height, front.textRight / CLOUD_SCALE / size.width)
        shader.setColorUniform("bright", colors.brightCloud(sky).toArgb())
        shader.setColorUniform("dark", colors.darkCloud(sky).toArgb())
        shader.setColorUniform("sunlight", colors.sunlight(sky).toArgb())
        drawRect(cloudBrush)
    }

    /** So that the texts on the sky can be read, also when a bright cloud is behind them. */
    fun DrawScope.shade(sky: Sky, front: InFront) {
        color(sky, front)
        if (shadeIsNeeded <= 0f || front.textEnd <= 0f) return
        val end = (front.textEnd / size.height).coerceIn(0f, 0.9f)
        val shade = colors.shade.copy(alpha = shadeIsNeeded)
        drawRect(Brush.verticalGradient(0f to shade, end to shade, minOf(1f, end + 0.3f) to colors.shade.copy(alpha = 0f)))
    }

    private fun slant(sky: Sky) = sky.wind * 0.35f

    /** Reads the time and what is in [front] only when it needs them. The page moves with every frame while it scrolls. */
    fun DrawScope.quick(sky: Sky, clock: SkyClock, front: InFront) {
        val stars = starlight(sky)
        val star = if (stars > 0) shootingStar(clock.fast) else null
        if (star == null && !sky.isQuick()) return
        color(sky, front)
        texts.clear()
        front.addTexts(texts, everywhere = false)
        star?.let { (number, way) -> shootingStar(number, way, stars) }
        if (sky.isQuick()) falling(sky, clock.fast, front.firstCard(size), mayFlash = clock.isRunning)
    }

    /**
     * Draws [count] flakes with two numbers each, or drops with four. The closer one is to a text, the weaker it is, and behind the text there
     * is none: where many of them meet, even very weak ones are too bright. In a few steps, because Android draws all that have the same colour
     * at once.
     */
    private fun DrawScope.drawCalmly(places: FloatArray, count: Int, numbersEach: Int, color: Color, alpha: Float) {
        if (levels.size < count) levels = IntArray(count + count / 2)
        if (sorted.size < places.size) sorted = FloatArray(places.size)
        val (margin, reach) = BESIDE_TEXT.dp.toPx() + pen.strokeWidth / 2 to CALM_REACH.dp.toPx()
        for (one in 0 until count) {
            val at = numbersEach * one
            val end = at + numbersEach - 2
            levels[one] = ceil(CALM_STEPS * texts.nearness(places[at], places[at + 1], places[end], places[end + 1], margin, reach)).toInt()
        }
        var from = 0
        for (level in 0 until CALM_STEPS) {
            var to = from
            for (one in 0 until count) if (levels[one] == level) {
                places.copyInto(sorted, to, numbersEach * one, numbersEach * (one + 1))
                to += numbersEach
            }
            if (to == from) continue
            pen.color = color.copy(alpha = alpha * (1 - level / CALM_STEPS.toFloat())).toArgb()
            with(drawContext.canvas.nativeCanvas) { if (numbersEach == 4) drawLines(sorted, from, to - from, pen) else drawPoints(sorted, from, to - from, pen) }
            from = to
        }
    }

    private fun DrawScope.falling(sky: Sky, seconds: Double, card: Rect, mayFlash: Boolean) {
        if (sky.thunder > 0.5f && mayFlash) lightning(seconds).let { if (it > 0) lightning(it, seconds) }
        val hasGround = !card.isEmpty && card.top > 0 && card.top < size.height
        if (sky.rain > 0) {
            for (layer in RAIN) {
                val count = layer.countOn(size.width / density, size.height / density, sky.rain, slant(sky))
                val lines = room(4 * count)
                // Drizzle has fine and slow drops.
                val force = 0.7f + 0.3f * sky.rain
                layer.rain(lines, count, seconds * force, size.width, size.height, density, slant(sky))
                pen.strokeWidth = layer.width * density * force
                // Lines without round ends are drawn all at once, the others one by one. Only the few near drops are so wide that one sees it.
                pen.strokeCap = if (layer === RAIN.last()) Paint.Cap.ROUND else Paint.Cap.BUTT
                drawCalmly(lines, count, numbersEach = 4, colors.rain, layer.alpha * force)
            }
            pen.strokeCap = Paint.Cap.ROUND
            if (hasGround) splashes(sky.rain, seconds, card)
        }
        if (sky.snow > 0) {
            for (layer in SNOW) {
                val count = layer.countOn(size.width / density, size.height / density, sky.snow, sky.wind * WIND_ON_SNOW)
                val points = room(2 * count)
                layer.snow(points, count, seconds, size.width, size.height, density, sky.wind)
                pen.strokeWidth = layer.width * density
                drawCalmly(points, count, numbersEach = 2, colors.snow, layer.alpha)
            }
            if (hasGround && sky.rain <= 0) snowCover(sky.snow, card)
        }
    }

    /** They fade below the texts, like the drops. */
    private fun DrawScope.splashes(strength: Float, seconds: Double, card: Rect) {
        val edge = 14.dp.toPx()
        pen.strokeWidth = 1.7.dp.toPx()
        val points = room(6)
        val (margin, reach) = BESIDE_TEXT.dp.toPx() + pen.strokeWidth / 2 to 4.dp.toPx()
        splashes((strength * 44).toInt(), seconds, card.width - 2 * edge) { splash ->
            val up = 4 * splash.age * (1 - splash.age) * splash.reach
            val x = card.left + edge + splash.x
            points[0] = x - splash.age * splash.reach * 8.dp.toPx()
            points[1] = card.top - up * 7.dp.toPx()
            points[2] = x + splash.age * splash.reach * 9.dp.toPx()
            points[3] = card.top - up * 6.dp.toPx()
            points[4] = x + splash.age * 2.dp.toPx()
            points[5] = card.top - up * 10.dp.toPx()
            val calm = 1 - texts.nearness(points[0], points[5], points[2], card.top, margin, reach)
            pen.color = colors.rain.copy(alpha = 0.75f * (1 - splash.age) * calm).toArgb()
            drawContext.canvas.nativeCanvas.drawPoints(points, 0, 6, pen)
        }
    }

    /** Snow that lies on the first card, and gets thinner where the corners fall away. Nothing of it is behind the card, which would show it. */
    private fun DrawScope.snowCover(strength: Float, card: Rect) {
        val corner = Dimens.cardCorner.toPx()
        // Half way down the round corners.
        val left = card.left + 0.293f * corner
        val step = (card.right - 0.293f * corner - left) / COVER_PARTS
        fun surface(x: Float): Float {
            val inCorner = corner - minOf(x - card.left, card.right - x)
            return if (inCorner <= 0) card.top else card.top + corner - sqrt(corner * corner - inCorner * inCorner)
        }
        cover.reset()
        var before = Offset(left, surface(left))
        cover.moveTo(before.x, before.y)
        for (part in 1..COVER_PARTS) {
            val fromEdge = minOf(part, COVER_PARTS - part) / 3f
            val height = (2 + 4.5f * strength) * (0.55f + 0.45f * scatter(part, 91)) * smooth(0f, 1f, fromEdge)
            val x = left + part * step
            val here = Offset(x, surface(x) - height.dp.toPx())
            val middle = (before + here) / 2f
            cover.quadraticTo(before.x, before.y, middle.x, middle.y)
            before = here
        }
        cover.lineTo(before.x, before.y)
        // Back along the edge of the card. Without half a pixel more, a thin line would stay between them.
        val low = card.top + 0.5f
        cover.arcTo(Rect(card.right - 2 * corner, low, card.right, low + 2 * corner), 315f, -45f, forceMoveTo = false)
        cover.arcTo(Rect(card.left, low, card.left + 2 * corner, low + 2 * corner), 270f, -45f, forceMoveTo = false)
        cover.close()
        drawPath(cover, colors.snow, alpha = 0.92f)
    }

    private fun DrawScope.lightning(flash: Float, seconds: Double) {
        drawRect(colors.lightning, alpha = flash * minOf(FLASH, readableFlash))
        val start = lastLightning(seconds)
        val age = (seconds - start).toFloat()
        if (age !in 0f..BOLT_SECONDS) return
        if (boltOf != start) {
            boltOf = start
            bolt(start.toInt())
        }
        val alpha = 1 - age / BOLT_SECONDS
        besideTexts(BESIDE_TEXT_FOR_BOLT) {
            for ((width, strength) in GLOW) {
                drawPath(bolt, colors.lightning, alpha * strength, Stroke(width.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawPath(branches, colors.lightning, 0.6f * alpha * strength, Stroke(0.6f * width.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }

    /** From the clouds down behind the cards, with a few thinner branches. */
    private fun DrawScope.bolt(seed: Int) {
        bolt.reset()
        branches.reset()
        val from = Offset(size.width * (0.5f + 0.4f * scatter(seed, 41)), -8.dp.toPx())
        val to = Offset(from.x + size.width * (scatter(seed, 42) - 0.62f) * 0.5f, size.height * 0.62f)
        val way = jagged(from, to, seed * 97)
        bolt.addLine(way)
        for (branch in 0 until BRANCHES) {
            val start = way[(way.size * (0.18f + 0.2f * branch + 0.1f * scatter(seed, 43 + branch))).toInt()]
            val side = if (scatter(seed, 47 + branch) < 0.5f) -1 else 1
            val end = start + Offset(side * size.width * (0.12f + 0.16f * scatter(seed, 51 + branch)), size.height * (0.08f + 0.1f * scatter(seed, 55 + branch)))
            branches.addLine(jagged(start, end, seed * 97 + branch + 1))
        }
    }

    private fun Path.addLine(points: List<Offset>) = points.forEachIndexed { index, point -> if (index == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y) }

    /** A line that goes a little astray again and again, at first far and then less and less. */
    private fun jagged(from: Offset, to: Offset, seed: Int): List<Offset> {
        var points = listOf(from, to)
        var astray = 0.13f * (to - from).getDistance()
        var number = 0
        while (points.size < 33) {
            points = points.zipWithNext().flatMap { (one, next) ->
                val middle = (one + next) / 2f
                listOf(one, middle + Offset((scatter(seed, 100 + number++) - 0.5f) * 2 * astray, (scatter(seed, 200 + number) - 0.5f) * 0.5f * astray))
            } + points.last()
            astray *= 0.52f
        }
        return points
    }

    private companion object {
        /** Where the sun is, in widths of the page. */
        const val SUN_X = 0.86f
        const val SUN_Y = -0.05f

        /** How far its light reaches in widths of the page, and how strong it is, from the haze to the core. */
        val SUN = listOf(1.4f to 0.24f, 0.55f to 0.34f, 0.22f to 0.7f)

        /** At this part of its way, the light has only this part of its strength. */
        const val HALO = 0.35f
        const val IN_HALO = 0.42f

        /** Where the middle colour of the sky is. */
        const val MIDDLE = 0.45f

        const val STAR_GROUPS = 7
        const val STARS_IN_GROUP = 24

        /** How much of a star is left behind a text. */
        const val BEHIND_TEXT = 0.3f

        /** So many dp around a text belong to it: nothing bright is there either. */
        const val BESIDE_TEXT = 5f

        /** Otherwise a short piece of it is seen between the last text and the first card. */
        const val BESIDE_TEXT_FOR_BOLT = 13f

        /** So many dp before that, a drop or a flake begins to fade, in so many steps. */
        const val CALM_REACH = 18f
        const val CALM_STEPS = 5

        /**
         * The luminance that the sky may have behind the texts, see [SkyColors.READABLE]. Smaller when something is added to it: a flash lights
         * up the whole sky.
         */
        const val DARK_ENOUGH = 0.155f
        const val DARK_ENOUGH_FOR_DROPS = 0.14f
        const val DARK_ENOUGH_FOR_LIGHTNING = 0.08f
        const val FLASH = 0.2f
        const val COVER_PARTS = 34
        const val BRANCHES = 3
        const val BOLT_SECONDS = 0.26f

        /** Widths in dp and how strong they are, from the glow to the core. */
        val GLOW = listOf(12f to 0.10f, 5f to 0.22f, 1.8f to 0.95f)
    }
}

/** Each pixel of the clouds is as large as so many of the screen, in both directions. */
private const val CLOUD_SCALE = 4
private const val LONGEST_FRAME_NANOS = 100_000_000L
