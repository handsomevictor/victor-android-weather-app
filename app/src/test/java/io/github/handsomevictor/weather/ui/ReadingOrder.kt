package io.github.handsomevictor.weather.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.os.Bundle
import android.view.accessibility.AccessibilityManager
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onLast
import org.junit.Assert.assertTrue
import org.robolectric.Shadows.shadowOf

/** Compose only sorts a page when somebody listens. Call it before the page is there. */
fun listen(context: Context) = shadowOf(context.getSystemService(AccessibilityManager::class.java)).run {
    setEnabledAccessibilityServiceList(listOf(AccessibilityServiceInfo()))
    setEnabled(true)
    setTouchExplorationEnabled(true)
}

/**
 * What a screen reader says when somebody swipes through the page from its beginning to its end. Compose sorts the page by the
 * positions, and tells every node which one comes after it.
 */
fun ComposeTestRule.readingOrder(): List<String> {
    waitForIdle()
    val root = onAllNodes(isRoot()).onLast().fetchSemanticsNode()
    val provider = (root.root as ViewRootForTest).view.accessibilityNodeProvider
    fun after(id: Int): Int? {
        val info = provider.createAccessibilityNodeInfo(id) ?: return null
        provider.addExtraDataToAccessibilityNodeInfo(id, info, BEFORE, Bundle())
        return info.extras.getInt(BEFORE, NONE).takeIf { it != NONE }
    }
    val nodes = root.withChildren().associateBy { it.id }
    val next = nodes.keys.mapNotNull { id -> after(id)?.let { id to it } }.toMap()
    val first = (next.keys - next.values.toSet()).single()
    // Compose leaves these out of its order, but TalkBack finds them.
    val silent = nodes.values.filter { it.isOnlyForTheOrder() && it.parent?.isList() == true }.map { "${it.boundsInRoot} ${it.config}" }
    assertTrue("A screen reader stops at something that has nothing to say: $silent", silent.isEmpty())
    return generateSequence(first) { next[it] }.mapNotNull { nodes[it]?.spoken() }.filter { it.isNotBlank() }.toList()
}

/** A group without words. TalkBack passes it by, but not when it lies directly in a pager or in a list. */
private fun SemanticsNode.isOnlyForTheOrder(): Boolean =
    spoken().isBlank() && !isList() && (SemanticsProperties.IsTraversalGroup in config || SemanticsProperties.TraversalIndex in config)

private fun SemanticsNode.isList(): Boolean =
    listOf(SemanticsProperties.CollectionInfo, SemanticsProperties.HorizontalScrollAxisRange, SemanticsProperties.VerticalScrollAxisRange)
        .any { it in config }

private fun SemanticsNode.withChildren(): List<SemanticsNode> = listOf(this) + children.flatMap { it.withChildren() }

private const val BEFORE = "android.view.accessibility.extra.EXTRA_DATA_TEST_TRAVERSALBEFORE_VAL"
private const val NONE = -1
