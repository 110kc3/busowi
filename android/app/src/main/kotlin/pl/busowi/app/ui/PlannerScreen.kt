package pl.busowi.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.busowi.app.R
import pl.busowi.app.data.LiveFeed
import pl.busowi.app.data.Timetable
import pl.busowi.core.realtime.DelayResolver
import pl.busowi.core.realtime.LiveStatus
import pl.busowi.core.realtime.RealtimeSnapshot
import pl.busowi.core.routing.Journey
import pl.busowi.core.routing.RideLeg
import pl.busowi.core.routing.WalkLeg
import pl.busowi.core.routing.duration
import java.time.Duration
import java.time.Instant

class PlannerState {
    var originName by mutableStateOf<String?>(null)
    var targetName by mutableStateOf<String?>(null)
    var departAt by mutableStateOf<Instant?>(null)
    var journeys by mutableStateOf<List<Journey>?>(null)
    var planning by mutableStateOf(false)

    fun swap() {
        val origin = originName
        originName = targetName
        targetName = origin
        journeys = null
    }
}

private const val SEARCH_ALTERNATIVES = 4
private val EARLIER_LOOKBACK: Duration = Duration.ofMinutes(90)

@Composable
fun PlannerScreen(timetable: Timetable, liveFeed: LiveFeed, state: PlannerState, navigator: Navigator, modifier: Modifier) {
    KeepLiveDataFresh(liveFeed)
    val liveState by liveFeed.state.collectAsStateWithLifecycle()
    val now by rememberNow()
    val scope = rememberCoroutineScope()
    val snapshot = liveState.usableSnapshot(now)
    val origin = state.originName?.let(timetable.search::group)
    val target = state.targetName?.let(timetable.search::group)

    fun search(from: Instant, merge: (List<Journey>, List<Journey>) -> List<Journey>) {
        if (origin == null || target == null || state.planning) return
        state.planning = true
        scope.launch {
            val found = withContext(Dispatchers.Default) {
                timetable.planner.plan(origin.stopIds, target.stopIds, from, SEARCH_ALTERNATIVES)
            }
            state.journeys = merge(state.journeys.orEmpty(), found)
            state.planning = false
        }
    }

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    StopPicker(stringResource(R.string.from), state.originName, timetable) { state.originName = it; state.journeys = null }
                    StopPicker(stringResource(R.string.to), state.targetName, timetable) { state.targetName = it; state.journeys = null }
                }
                GlyphButton("⇅", stringResource(R.string.swap)) { state.swap() }
            }
            Row(
                modifier = Modifier.padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DateTimeChip(state.departAt) { state.departAt = it; state.journeys = null }
            }
            Button(
                enabled = !state.planning && origin != null && target != null && origin.name != target.name,
                onClick = { search(state.departAt ?: Instant.now()) { _, found -> found } },
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            ) { Text(stringResource(if (state.planning) R.string.planning else R.string.plan)) }
            LiveBanner(liveState, now)
        }
        val results = state.journeys
        if (results != null && results.isEmpty()) item { HintText(stringResource(R.string.no_journeys)) }
        if (!results.isNullOrEmpty()) {
            item {
                TextButton(
                    enabled = !state.planning,
                    onClick = {
                        val first = results.first().departure
                        search(first.minus(EARLIER_LOOKBACK)) { existing, found ->
                            mergeJourneys(found.filter { it.departure < first }.takeLast(3), existing)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("↑ " + stringResource(R.string.earlier_journeys)) }
            }
        }
        items(results.orEmpty()) { journey ->
            JourneyCard(journey, snapshot) { leg ->
                navigator.push(Screen.Trip(leg.tripId, leg.serviceDate, leg.boardingSequence))
            }
        }
        if (!results.isNullOrEmpty()) {
            item {
                TextButton(
                    enabled = !state.planning,
                    onClick = {
                        val last = results.last().departure
                        search(last.plusSeconds(60)) { existing, found ->
                            mergeJourneys(existing, found.filter { it.departure > last })
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("↓ " + stringResource(R.string.later_journeys)) }
            }
        }
    }
}

private fun mergeJourneys(first: List<Journey>, second: List<Journey>): List<Journey> =
    (first + second).distinctBy { it.legs }.sortedBy { it.departure }

@Composable
private fun StopPicker(label: String, selected: String?, timetable: Timetable, onSelected: (String) -> Unit) {
    var query by rememberSaveable(selected) { mutableStateOf(selected.orEmpty()) }
    val suggestions = remember(query, selected) {
        if (query == selected) emptyList() else timetable.search.search(query, limit = 10)
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(label) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        suggestions.forEach { group ->
            ListItem(
                headlineContent = { Text(group.name) },
                modifier = Modifier.clickable {
                    query = group.name
                    onSelected(group.name)
                },
            )
        }
    }
}

@Composable
private fun JourneyCard(journey: Journey, snapshot: RealtimeSnapshot?, onOpenRide: (RideLeg) -> Unit) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${clock(journey.departure)} → ${clock(journey.arrival)}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.duration_minutes, journey.duration().toMinutes().toInt()))
                val changes = (journey.rides.size - 1).coerceAtLeast(0)
                Text(
                    if (changes == 0) stringResource(R.string.direct) else stringResource(R.string.changes, changes),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider()
            journey.legs.forEach { leg ->
                when (leg) {
                    is RideLeg -> RideLegRow(leg, snapshot) { onOpenRide(leg) }
                    is WalkLeg -> Text(
                        stringResource(R.string.walk_to, leg.to.name, Duration.between(leg.departure, leg.arrival).toMinutes().toInt().coerceAtLeast(1)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun RideLegRow(leg: RideLeg, snapshot: RealtimeSnapshot?, onClick: () -> Unit) {
    val status = if (snapshot == null) LiveStatus.Scheduled
    else DelayResolver.statusAt(leg.realtimeTripId?.let { snapshot.trips[it] }, leg.boardingSequence)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
    ) {
        RouteBadge(leg.route)
        Column(Modifier.weight(1f)) {
            Text("${clock(leg.departure)} ${leg.from.name} (${leg.from.code})", fontWeight = FontWeight.Medium)
            Text("${clock(leg.arrival)} ${leg.to.name}", style = MaterialTheme.typography.bodySmall)
            Text("→ ${leg.headsign}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        StatusLabel(status)
    }
}
