package io.github.handsomevictor.weather.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator

/**
 * One back stack for each tab. Every tab keeps its pages and scroll positions while another one is
 * open. Back from the first page of a tab goes to the weather tab, and from there out of the app.
 */
class NavigationState(selected: MutableState<Tab>, private val stacks: Map<Tab, NavBackStack<NavKey>>) {
    var selectedTab: Tab by selected
        private set

    /** What the user has done last. It decides how the pages move. */
    var step = Step.Open
        private set

    fun select(tab: Tab) {
        // A second tap on the open tab goes back to its first page.
        if (tab == selectedTab) return openFirstPage(tab)
        step = Step.Tab
        selectedTab = tab
    }

    /** For a link from another tab. */
    fun openFirstPage(tab: Tab) {
        step = if (tab == selectedTab) Step.Back else Step.Tab
        stacks.getValue(tab).let { stack -> while (stack.size > 1) stack.removeAt(stack.lastIndex) }
        selectedTab = tab
    }

    fun open(route: NavKey) {
        val stack = stacks.getValue(selectedTab)
        if (stack.last() == route) return
        step = Step.Open
        stack.add(route)
    }

    fun back() {
        step = Step.Back
        val stack = stacks.getValue(selectedTab)
        if (stack.size > 1) stack.removeAt(stack.lastIndex) else selectedTab = Tab.Weather
    }

    @Composable
    fun entries(entryProvider: (NavKey) -> NavEntry<NavKey>): List<NavEntry<NavKey>> {
        val decorated = stacks.mapValues { (_, stack) ->
            rememberDecoratedNavEntries(
                backStack = stack,
                entryDecorators = listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator(),
                ),
                entryProvider = entryProvider,
            )
        }
        val weather = decorated.getValue(Tab.Weather)
        return if (selectedTab == Tab.Weather) weather else weather + decorated.getValue(selectedTab)
    }
}

@Composable
fun rememberNavigationState(): NavigationState {
    val selected = rememberSerializable { mutableStateOf(Tab.Weather) }
    val stacks = Tab.entries.associateWith { tab -> rememberSerializable(serializer = PagesSerializer(tab.route)) { NavBackStack(tab.route) } }
    return remember { NavigationState(selected, stacks) }
}
