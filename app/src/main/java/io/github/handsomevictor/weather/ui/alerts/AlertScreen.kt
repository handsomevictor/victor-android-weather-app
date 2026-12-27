package io.github.handsomevictor.weather.ui.alerts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.data.repo.AlertDetails
import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.domain.alerts.OfficialText
import io.github.handsomevictor.weather.ui.components.FittingTitle
import io.github.handsomevictor.weather.ui.components.SettingsCard
import io.github.handsomevictor.weather.ui.components.SettingsPage
import io.github.handsomevictor.weather.ui.components.SettingsRow
import io.github.handsomevictor.weather.ui.components.WholeWords
import io.github.handsomevictor.weather.ui.components.openWebPage
import io.github.handsomevictor.weather.ui.components.withBreaksInLongNames
import io.github.handsomevictor.weather.ui.components.withWholeWords
import io.github.handsomevictor.weather.ui.theme.AlertColors
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import java.time.Instant
import java.time.ZoneId

/** Everything about one alert. A tap on its notification opens this page, also without a network. */
@Composable
fun AlertScreen(id: String, onBack: () -> Unit, model: AlertViewModel = hiltViewModel()) {
    val state by model.page(id).collectAsStateWithLifecycle()
    AlertScreen(state, onBack)
}

/** @param state null for a moment, until the database has answered. */
@Composable
fun AlertScreen(state: AlertPageState?, onBack: () -> Unit) {
    SettingsPage(stringResource(R.string.alert_page_title), onBack) {
        if (state == null) return@SettingsPage
        val details = state.details
        if (details == null) {
            Text(stringResource(R.string.alert_gone), color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.bodyMedium)
            return@SettingsPage
        }
        // The place can be deleted while its alert is still known.
        val zone = details.places.firstOrNull()?.zone ?: ZoneId.systemDefault()
        SummaryCard(details, state.now, zone)
        TimesCard(details, state.now, zone)
        if (!details.alert.isTest) {
            TextCard(LocalResources.current.officialText(details.alert))
            SourceCard(details.alert, state.now, zone)
        }
    }
}

/** What, where and until when: enough for somebody who has no time to read on. */
@Composable
private fun SummaryCard(details: AlertDetails, now: Instant, zone: ZoneId) {
    val resources = LocalResources.current
    val alert = details.alert
    val endedAt = details.endedAt
    // An alert that is over does not shout any more.
    val colors = if (endedAt == null) alert.level.colors else AlertColors(AppTheme.colors.surface, AppTheme.colors.textSecondary)
    val title = resources.alertTitle(alert)
    Row(
        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(colors.surface).padding(Dimens.cardPadding),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(painterResource(R.drawable.ic_warning), null, Modifier.padding(top = 3.dp).size(22.dp), tint = colors.text)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // With the largest font, "Thunderstorms" is wider than a small phone.
            FittingTitle(
                title.withWholeWords(), MaterialTheme.typography.titleMedium.copy(color = colors.text), smallest = 12.sp,
                Modifier.clearAndSetSemantics { text = AnnotatedString(title); heading() }, maxLines = 5,
            )
            if (details.places.isNotEmpty()) {
                val places = resources.names(details.places).withBreaksInLongNames()
                Text(places, color = colors.text, style = MaterialTheme.typography.bodyMedium)
            }
            val time = if (endedAt == null) {
                resources.alertTime(alert, now, zone)
            } else {
                resources.getString(R.string.alert_over, resources.moment(endedAt.atZone(zone), now.atZone(zone).toLocalDate()))
            }
            WholeWords(time, color = colors.text, style = MaterialTheme.typography.bodyMedium)
            if (alert.isTest) {
                Text(stringResource(R.string.alert_test_text), color = colors.text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** The levels one after the other. Those that are over already are grey. */
@Composable
private fun TimesCard(details: AlertDetails, now: Instant, zone: ZoneId) {
    val resources = LocalResources.current
    SettingsCard(stringResource(R.string.alert_when)) {
        for (period in details.alert.periods) {
            // The level goes below the time when there is no room beside it.
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.cardPadding, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                val color = if (period.end > now) AppTheme.colors.textPrimary else AppTheme.colors.textSecondary
                Text(
                    resources.periodTime(details.alert, period.start, period.end, now, zone), color = color,
                    style = MaterialTheme.typography.bodyMedium,
                )
                LevelBadge(period.level)
            }
        }
        val place = details.places.firstOrNull()
        // Only when the clock of the phone shows another time.
        if (place != null && zone.rules.getOffset(now) != ZoneId.systemDefault().rules.getOffset(now)) {
            Note(stringResource(R.string.alert_when_text, resources.name(place).withBreaksInLongNames()))
        }
    }
}

@Composable
internal fun LevelBadge(level: AlertLevel) {
    val colors = level.colors
    Text(
        stringResource(level.label),
        Modifier.clip(MaterialTheme.shapes.small).background(colors.surface).padding(horizontal = 10.dp, vertical = 4.dp),
        color = colors.text, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium,
    )
}

/** What the issuer has written, in its own words. The user can copy it, for example to translate it. */
@Composable
private fun TextCard(text: OfficialText?) {
    val language = text?.language.orEmpty()
    val parts = listOfNotNull(text?.headline, text?.description).filter { it.isNotBlank() }.distinct()
    val instruction = text?.instruction.orEmpty()
    if (parts.isNotEmpty() || instruction.isBlank()) {
        SettingsCard(stringResource(R.string.alert_official_text)) {
            if (parts.isEmpty()) Note(R.string.alert_no_text)
            SelectionContainer { Column { parts.forEach { Paragraph(it, language) } } }
        }
    }
    if (instruction.isNotBlank()) {
        SettingsCard(stringResource(R.string.alert_what_to_do)) { SelectionContainer { Paragraph(instruction, language) } }
    }
}

/** @param language for the voice of a screen reader. */
@Composable
private fun Paragraph(text: String, language: String) {
    val lines = remember(text) { text.asReadable() }
    val spoken = if (language.isBlank()) AnnotatedString(lines) else AnnotatedString(lines, SpanStyle(localeList = LocaleList(language)))
    Text(spoken, Modifier.padding(horizontal = Dimens.cardPadding, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun SourceCard(alert: Alert, now: Instant, zone: ZoneId) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val published = resources.moment(alert.sourceTime.atZone(zone), now.atZone(zone).toLocalDate())
    SettingsCard(stringResource(R.string.alert_source)) {
        SettingsRow(alert.issuerName.withBreaksInLongNames(), resources.getString(R.string.alert_published, published))
        if (alert.areaName.isNotBlank()) SettingsRow(alert.areaName.withBreaksInLongNames(), stringResource(R.string.alert_area_text))
        if (alert.isBestEffort) Note(R.string.alert_best_effort_text)
        // The address comes from outside. Only a page for the browser may open.
        val address = alert.link?.toUri()?.takeIf { it.scheme == "https" || it.scheme == "http" }
        if (address != null) {
            val host = address.host?.withBreaksInLongNames()
            SettingsRow(stringResource(R.string.alert_open_source), host, { context.openWebPage(address.toString()) }) { Chevron() }
        }
    }
}
