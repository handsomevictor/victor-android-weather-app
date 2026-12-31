package io.github.handsomevictor.weather.core

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged

/** Whether the user can see the app. Only for something that a page asks for, because it begins with true. */
fun Context.isAppOpen(): Flow<Boolean> = callbackFlow {
    val app = applicationContext as Application
    val callbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) {
            trySend(true)
        }

        override fun onActivityStopped(activity: Activity) {
            // It is only replaced by itself, for example when the phone is turned.
            if (!activity.isChangingConfigurations) trySend(false)
        }

        override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }
    trySend(true)
    app.registerActivityLifecycleCallbacks(callbacks)
    awaitClose { app.unregisterActivityLifecycleCallbacks(callbacks) }
}.conflate().distinctUntilChanged()
