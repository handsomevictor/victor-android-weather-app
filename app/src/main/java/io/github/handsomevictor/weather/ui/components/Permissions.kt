package io.github.handsomevictor.weather.ui.components

import android.app.Activity
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.app.ActivityCompat
import androidx.core.net.toUri

/**
 * Asks for a [permission]. After the second no, Android does not show its question any more and says no by itself. Then its [settings] open
 * instead, because nothing else helps. But somebody who has just seen the question and closed it stays in the app.
 *
 * Android does not say whether it has shown the question. After the first no it wants an explanation, so then it has. What is left are a
 * question that was closed and one that was never there, and nobody can read and close it as fast as Android answers by itself.
 */
@Composable
fun rememberPermissionQuestion(permission: String, settings: Activity.() -> Intent = Activity::appSettings, onAnswer: (Boolean) -> Unit): () -> Unit {
    val activity = LocalActivity.current
    // Kept when Android has to make the page again behind its question.
    var asked by rememberSaveable { mutableLongStateOf(0L) }
    var hadOneNo by rememberSaveable { mutableStateOf(false) }
    fun hasOneNo() = activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
    val question = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
        onAnswer(isGranted)
        val wasShown = hadOneNo || hasOneNo() || SystemClock.elapsedRealtime() - asked > FASTEST_ANSWER_MILLIS
        if (!isGranted && !wasShown) activity?.startActivity(activity.settings())
    }
    return {
        asked = SystemClock.elapsedRealtime()
        hadOneNo = hasOneNo()
        question.launch(permission)
    }
}

private fun Activity.appSettings() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())

/** From the tap until the app is back. On a slow phone, Android needs up to 0.8 seconds for its own no. */
private const val FASTEST_ANSWER_MILLIS = 1_000L
