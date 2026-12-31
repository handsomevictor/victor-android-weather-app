package io.github.handsomevictor.weather.ui.globe

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.ui.components.WholeWords
import io.github.handsomevictor.weather.ui.globe.GlobeDownload.Phase
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens

/** All days at once. How much that is stands on the button, so nobody has to be asked first. It is equally high in every phase. */
@Composable
internal fun DownloadRow(download: GlobeDownload, onDownload: () -> Unit, onStop: () -> Unit) {
    val colors = AppTheme.colors
    val size = stringResource(R.string.globe_download_size, download.megabytes)
    when (download.phase) {
        Phase.Possible -> Entry(R.drawable.ic_download, stringResource(R.string.globe_download), colors.rain, size, colors.textSecondary, onDownload)
        Phase.Done -> Entry(R.drawable.ic_check, stringResource(R.string.globe_download_done), colors.textSecondary)
        Phase.Incomplete -> Entry(
            null, stringResource(R.string.globe_download_incomplete, download.missing), colors.textPrimary, stringResource(R.string.problem_retry), colors.rain, onDownload,
        )
        Phase.Running, Phase.Waiting -> Box(contentAlignment = Alignment.BottomCenter) {
            val done = download.total - download.missing
            val text = when (download.phase) {
                Phase.Running -> stringResource(R.string.globe_download_running, done, download.total)
                else -> stringResource(R.string.globe_download_waiting)
            }
            Entry(null, text, colors.textPrimary, stringResource(R.string.globe_download_stop), colors.rain, onStop)
            Bar(done / download.total.toFloat())
        }
    }
}

/** @param action stands at the right. The whole row can be tapped. */
@Composable
private fun Entry(@DrawableRes icon: Int?, text: String, color: Color, action: String? = null, actionColor: Color = color, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Dimens.touchTarget).clip(MaterialTheme.shapes.small)
            .then(if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)).padding(vertical = 4.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        icon?.let { Icon(painterResource(it), contentDescription = null, Modifier.size(18.dp), color) }
        val style = MaterialTheme.typography.labelMedium
        WholeWords(text, Modifier.weight(1f), color, style = if (icon == R.drawable.ic_download) style.copy(fontWeight = FontWeight.SemiBold) else style)
        action?.let { Text(it, color = actionColor, style = if (actionColor == AppTheme.colors.rain) style.copy(fontWeight = FontWeight.SemiBold) else style, maxLines = 1) }
    }
}

@Composable
private fun Bar(part: Float) {
    val color = AppTheme.colors.rain
    Box(
        Modifier.padding(bottom = 6.dp).fillMaxWidth().height(3.dp).background(AppTheme.colors.divider, CircleShape)
            .drawBehind { drawRoundRect(color, size = Size(size.width * part, size.height), cornerRadius = CornerRadius(size.height / 2)) },
    )
}
