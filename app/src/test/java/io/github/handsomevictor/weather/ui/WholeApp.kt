package io.github.handsomevictor.weather.ui

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.MainActivity
import io.github.handsomevictor.weather.guard.end
import org.junit.rules.ExternalResource

/**
 * For tests that open the real app. It has to be the outermost rule.
 *
 * The app goes on in the background when its window is closed. This waits until all of that is over: when Robolectric takes the phone
 * away before, a query meets a database without its tables.
 *
 * The app also asks for the weather, the climate and the pictures of the globe. A test must not depend on what the internet answers, so
 * every connection goes to a port of this computer where nobody listens.
 */
class WholeApp : ExternalResource() {
    private val opened = mutableSetOf<MainActivity>()
    private val windows = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) {
            if (activity is MainActivity) opened += activity
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    override fun before() {
        PROXY.forEach { (name, value) -> System.setProperty(name, value) }
        ApplicationProvider.getApplicationContext<Application>().registerActivityLifecycleCallbacks(windows)
    }

    override fun after() {
        // Ends the view models, also when the test has left the window open.
        opened.forEach { it.viewModelStore.clear() }
        end(opened.map { it.scope })
        PROXY.keys.forEach(System::clearProperty)
    }

    private companion object {
        val PROXY = listOf("http", "https").flatMap { listOf("$it.proxyHost" to "127.0.0.1", "$it.proxyPort" to "1") }.toMap()
    }
}
