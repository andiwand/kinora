package at.stefl.kinora.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import at.stefl.kinora.R
import at.stefl.kinora.core.Advice
import at.stefl.kinora.core.Away
import at.stefl.kinora.core.NightSign
import at.stefl.kinora.core.Readiness
import at.stefl.kinora.core.Unusual
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.palette
import java.time.LocalDate
import kotlinx.coroutines.launch

/** What to do with the day, in one sentence. */
@Composable
fun adviceOf(readiness: Readiness): String =
    stringResource(
        when {
            readiness.unwell -> R.string.advice_unwell
            readiness.unusual == Unusual.CLEARLY -> R.string.advice_rest
            readiness.unusual == Unusual.ONCE -> R.string.advice_unusual
            readiness.advice == Advice.EASY -> R.string.advice_easy
            readiness.advice == Advice.NORMAL && readiness.signs.any { it.strain >= 2 } ->
                R.string.advice_one
            readiness.advice == Advice.NORMAL && (readiness.score ?: 0) < 50 ->
                R.string.advice_below
            readiness.advice == Advice.NORMAL -> R.string.advice_normal
            else -> R.string.advice_go
        }
    )

@Composable
private fun colorOf(readiness: Readiness) =
    when (readiness.advice) {
        Advice.REST -> palette.heart
        Advice.EASY -> palette.sun
        Advice.NORMAL -> palette.lake
        Advice.GO -> palette.moss
    }

/** On the first page. Also without a value for today: it leads to where one says how one feels. */
@Composable
fun ReadinessCard(library: Library, onClick: () -> Unit) {
    val today = LocalDate.now()
    val all by remember(today) { library.watchReadiness(today) }.collectAsState(null)
    val known = all ?: return
    val now = known[today]
    Card(Modifier.fillMaxWidth(), onClick) {
        Quiet(stringResource(R.string.readiness))
        now?.score?.let { Number("$it", color = colorOf(now)) }
        Text(
            if (now == null) stringResource(R.string.readiness_none) else adviceOf(now),
            Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
fun ReadinessScreen(library: Library, open: (Route) -> Unit, onBack: () -> Unit) {
    val today = LocalDate.now()
    val scope = rememberCoroutineScope()
    val all by remember(today) { library.watchReadiness(today.minusDays(29)) }.collectAsState(null)
    val known = all
    Page(stringResource(R.string.readiness), onBack) {
        if (known == null) return@Page
        val now = known[today]
        if (now == null)
            Empty(
                stringResource(R.string.readiness_none),
                stringResource(R.string.readiness_none_hint),
            )
        else {
            Card(Modifier.fillMaxWidth()) {
                now.score?.let {
                    Text("$it", style = Type.huge, color = colorOf(now))
                }
                Text(adviceOf(now), style = Type.sentence)
            }
            if (now.signs.isNotEmpty() || now.shortBy > 60)
                Card(Modifier.fillMaxWidth()) {
                    CardTitle(stringResource(R.string.last_night))
                    for (away in now.signs) Sign(away) { open(Route.Follow(trendOf(away.sign))) }
                    if (now.shortBy > 60)
                        Quiet(
                            stringResource(R.string.slept_less, hoursText(now.shortBy)),
                            Modifier.padding(top = 10.dp),
                        )
                }
        }
        val unwell = now?.unwell == true
        Pill(
            stringResource(if (unwell) R.string.feel_well else R.string.feel_unwell),
            Modifier.fillMaxWidth(),
        ) {
            scope.launch { library.sayUnwell(today, !unwell) }
        }
        if (known.values.any { it.score != null })
            Card(Modifier.fillMaxWidth(), { open(Route.Follow(Trend.READINESS)) }) {
                CardTitle(stringResource(R.string.month))
                Spark(
                    known.toSortedMap().values.mapNotNull { it.score?.toDouble() },
                    palette.lake,
                    Modifier.padding(top = 14.dp),
                )
            }
        Card(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.how_worked_out), style = Type.title)
            Quiet(stringResource(R.string.what_readiness), Modifier.padding(top = 6.dp))
            Quiet(stringResource(R.string.readiness_unusual), Modifier.padding(top = 10.dp))
        }
        Quiet(stringResource(R.string.not_medical), Modifier.padding(horizontal = 12.dp))
    }
}

private fun trendOf(sign: NightSign) =
    when (sign) {
        NightSign.VARIABILITY -> Trend.VARIABILITY
        NightSign.RESTING -> Trend.RESTING
        NightSign.BREATHING -> Trend.BREATHING
        NightSign.TEMPERATURE -> Trend.SKIN
        NightSign.OXYGEN -> Trend.OXYGEN
    }

@Composable
private fun Sign(away: Away, onClick: () -> Unit) {
    val trend = trendOf(away.sign)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(trend.title))
            Quiet(
                stringResource(
                    // Which way it went, not only that it is worse.
                    when {
                        away.strain in -1.0..1.0 -> R.string.sign_usual
                        away.value > away.usual -> R.string.sign_above
                        else -> R.string.sign_below
                    },
                    trend.text(away.usual),
                ),
                color = if (away.strain >= 2) palette.heart else palette.quiet,
            )
        }
        Number(trend.text(away.value), stringResource(trend.unit), small = true)
    }
}
