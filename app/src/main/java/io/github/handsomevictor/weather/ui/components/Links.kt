package io.github.handsomevictor.weather.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens

/** Opens a page in the browser. On a phone without one it says so, and the address stays readable in the app. */
fun Context.openLink(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, R.string.link_no_browser, Toast.LENGTH_LONG).show()
    }
}

/** A line of a settings card that opens a page in the browser. It shows where it leads. */
@Composable
fun LinkRow(title: String, url: String) {
    val context = LocalContext.current
    SettingsRow(title, url.toShow(), onClick = { context.openLink(url) }) { OpenIcon() }
}

/** The licence of the weather data asks for this link next to the data. */
@Composable
fun OpenMeteoLink(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Row(
        modifier.fillMaxWidth().heightIn(min = Dimens.touchTarget).clip(MaterialTheme.shapes.small)
            .clickable(role = Role.Button) { context.openLink("https://open-meteo.com/") }.padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.weather_source), Modifier.weight(1f, fill = false), AppTheme.colors.textSecondary,
            textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium,
        )
        OpenIcon()
    }
}

@Composable
private fun OpenIcon() = Icon(
    painterResource(R.drawable.ic_open), stringResource(R.string.link_opens), Modifier.size(18.dp), tint = AppTheme.colors.textSecondary,
)

/**
 * A line may end after a slash or a hyphen, or before a dot. Without a hint for that, Android breaks a long address
 * inside of a word.
 */
private fun String.toShow() = removePrefix("https://").removePrefix("www.").removeSuffix("/")
    .replace(Regex("[/-]"), "$0\u200B").replace(".", "\u200B.")
