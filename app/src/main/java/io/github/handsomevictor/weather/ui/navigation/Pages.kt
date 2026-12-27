package io.github.handsomevictor.weather.ui.navigation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.rememberLifecycleOwner
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.scene.rememberSceneState
import io.github.handsomevictor.weather.ui.theme.AppTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/** How the user gets from one page to the next. */
enum class Step {
    /** The new page slides over the old one. */
    Open,

    /** The old page slides away. The new one was below it all the time. */
    Back,

    /** The tabs are beside each other, not above each other. So nothing slides. */
    Tab,
}

/** The page below moves as well, but less. This makes it look farther away. */
private const val PARALLAX = 0.25f

/** The page below is so much darker when the page above has only begun to leave. */
internal const val DIMMED = 0.12f

/** Between two tabs: quick, but not a flash. */
internal val FADE = spring<Float>(Spring.DampingRatioNoBouncy, stiffness = 1600f)

/**
 * Shows the last one of [entries], and moves the pages when it changes.
 *
 * This does the work of `NavDisplay` of Navigation 3. That one gives an animation a duration and moves along its time line, so a page
 * begins from a standstill when the finger lets it go. And it only knows the position that Android smooths. Everything else is still
 * Navigation 3: the entries, their state, their view models and their life cycles.
 *
 * @param step how the last entry became the last one.
 * @param pageModifier for the content of every page that is not [ToTheEdges]. The background always reaches to the edges.
 */
@Composable
internal fun Pages(
    entries: List<NavEntry<NavKey>>,
    step: () -> Step,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    pageModifier: Modifier = Modifier,
) {
    val onePage = remember { listOf(SinglePaneSceneStrategy<NavKey>()) }
    val scenes = rememberSceneState(entries, onePage, onBack = onBack)
    val scope = rememberCoroutineScope()
    val stack = remember { PageStack(scope, scenes.currentScene) }
    val endSide = LocalLayoutDirection.current.endSide
    val keyboard = LocalSoftwareKeyboardController.current
    var width by remember { mutableIntStateOf(0) }

    SideEffect { stack.update(scenes.previousScenes + scenes.currentScene) }
    LaunchedEffect(scenes.currentScene.key) {
        // The keyboard leaves together with its page, and not when that page is already out.
        if (step() == Step.Back) keyboard?.hide()
        stack.show(scenes.currentScene, step(), endSide)
    }

    // Before the pages, so that a page can go back in itself first.
    val below = scenes.previousScenes.lastOrNull()
    BackSwipe(
        enabled = below != null,
        width = { width },
        onStart = { below?.let(stack::lift) },
        onCancel = stack::putBack,
        onBack = { side ->
            // A button lifts nothing before. The page below would come one frame later, and without animations the screen is empty until then.
            below?.let(stack::lift)
            stack.leave(side)
            onBack()
        },
    )

    Box(modifier.clipToBounds().onSizeChanged { width = it.width }) {
        val pages = stack.pages
        pages.forEachIndexed { index, page ->
            key(page.scene.key) {
                val above = pages.getOrNull(index + 1)
                Page(page, above, isAlone = pages.size == 1, pageModifier)
                if (above != null) Box(Modifier.fillMaxSize().graphicsLayer { alpha = DIMMED * above.lifted }.background(MaterialTheme.colorScheme.scrim))
            }
        }
    }
}

/** Nothing here is read while composing, except that the page is there. */
@Composable
private fun Page(page: Page, above: Page?, isAlone: Boolean, modifier: Modifier) {
    // As in NavDisplay: a page is only resumed when it stands still.
    val owner = rememberLifecycleOwner(if (isAlone) Lifecycle.State.RESUMED else Lifecycle.State.STARTED)
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer {
                val pushed = if (above == null) 0f else -PARALLAX * above.lifted * above.slide.value.sign
                translationX = size.width * (page.slide.value + pushed)
                alpha = page.alpha.value
            }
            .edge(page.slide, AppTheme.colors.divider)
            .background(AppTheme.colors.background)
            .then(if (page.scene.entries.last().metadata == ToTheEdges) Modifier else modifier),
    ) {
        CompositionLocalProvider(LocalLifecycleOwner provides owner) { page.scene.content() }
    }
}

/** For an entry that draws behind the camera and the system buttons, and keeps its content away from them itself. */
internal val ToTheEdges = mapOf<String, Any>("toTheEdges" to true)

/** A page on the screen. */
@Stable
internal class Page(scene: Scene<NavKey>, scope: CoroutineScope, from: Float = 0f, alpha: Float = 1f) {
    /** A page that is closed stays as it was, until it is out. */
    var scene by mutableStateOf(scene)
    val slide = Slide(scope, from)
    val alpha = Animatable(alpha)
    var isLeaving = false

    /** 1 when this page has just begun to leave the page below, 0 when it is gone or covers everything. */
    val lifted: Float get() = if (slide.value == 0f) 0f else 1 - abs(slide.value)

    val isInPlace: Boolean get() = slide.value == 0f && alpha.value == 1f
}

/** The pages on the screen, the highest one last. As long as nothing moves, it is only one. */
@Stable
internal class PageStack(private val scope: CoroutineScope, first: Scene<NavKey>) {
    val pages = mutableStateListOf(Page(first, scope))

    /** The page that the user has chosen. Pages above it are on their way out. */
    private var current = pages.single()

    fun update(scenes: List<Scene<NavKey>>) {
        for (page in pages) scenes.find { it.key == page.scene.key }?.let { page.scene = it }
    }

    fun show(scene: Scene<NavKey>, step: Step, endSide: Float) {
        if (scene.key == current.scene.key) return
        val page = pages.find { it.scene.key == scene.key } ?: when (step) {
            Step.Open -> Page(scene, scope, from = endSide).also(pages::add)
            Step.Back -> below(scene)
            Step.Tab -> Page(scene, scope, alpha = 0f).also(pages::add)
        }
        current = page
        page.isLeaving = false
        page.slide.comeBack(::tidy)
        page.fade(1f)
        for (above in pages.drop(pages.indexOf(page) + 1)) {
            if (above.isLeaving) continue
            above.isLeaving = true
            if (step == Step.Tab) above.fade(0f) else above.slide.leave(endSide, ::tidy)
        }
    }

    /** A finger begins to pull the page away from the one [below] it. */
    fun lift(below: Scene<NavKey>): Slide {
        if (pages.none { it.scene.key == below.key }) below(below)
        return current.slide
    }

    fun putBack() = current.slide.comeBack(::tidy)

    /** At once, and not when the next page is chosen: that is a frame later, and the page would stop for a moment. */
    fun leave(side: Float) {
        current.isLeaving = true
        current.slide.leave(side, ::tidy)
    }

    private fun below(scene: Scene<NavKey>) = Page(scene, scope).also { pages.add(pages.indexOf(current), it) }

    private fun Page.fade(target: Float) {
        scope.launch {
            alpha.animateTo(target, FADE)
            tidy()
        }
    }

    /** Takes away the pages that nobody sees any more. */
    private fun tidy() {
        pages.removeAll { it.isLeaving && it !== current && (abs(it.slide.value) == 1f || it.alpha.value == 0f) }
        if (current.isInPlace && !current.isLeaving) pages.removeRange(0, pages.indexOf(current))
    }
}
