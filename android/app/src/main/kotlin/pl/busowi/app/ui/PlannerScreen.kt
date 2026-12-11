package pl.busowi.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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

@Composable
fun PlannerScreen(timetable: Timetable, liveFeed: LiveFeed, modifier: Modifier) {
    KeepLiveDataFresh(liveFeed)
    val liveState by liveFeed.state.collectAsStateWithLifecycle()
    val now by rememberNow()
    var originName by rememberSaveable { mutableStateOf<String?>(null) }
    var targetName by rememberSaveable { mutableStateOf<String?>(null) }
    var journeys by remember { mutableStateOf<List<Journey>?>(null) }
    var planning by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val snapshot = liveState.usableSnapshot(now)

    LazyColumn(modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
        item {
            StopPicker(stringResource(R.string.from), originName, timetable) { originName = it; journeys = null }
            StopPicker(stringResource(R.string.to), targetName, timetable) { targetName = it; journeys = null }
            Button(
                enabled = !planning && originName != null && targetName != null && originName != targetName,
                onClick = {
                    val origin = timetable.search.group(originName!!) ?: return@Button
                    val target = timetable.search.group(targetName!!) ?: return@Button
                    planning = true
                    scope.launch {
                        journeys = withContext(Dispatchers.Default) {
                            timetable.planner.plan(origin.stopIds, target.stopIds, Instant.now())
                        }
                        planning = false
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            ) { Text(stringResource(if (planning) R.string.planning else R.string.plan)) }
            LiveBanner(liveState, now)
        }
        val results = journeys
        if (results != null && results.isEmpty()) item { HintText(stringResource(R.string.no_journeys)) }
        items(results.orEmpty()) { journey -> JourneyCard(journey, snapshot) }
    }
}

@Composable
private fun StopPicker(label: String, selected: String?, timetable: Timetable, onSelected: (String) -> Unit) {
    var query by rememberSaveable(selected) { mutableStateOf(selected.orEmpty()) }
    val suggestions = remember(query, selected) {
        if (query == selected) emptyList() else timetable.search.search(query, limit = 6)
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
private fun JourneyCard(journey: Journey, snapshot: RealtimeSnapshot?) {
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
                    is RideLeg -> RideLegRow(leg, snapshot)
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
private fun RideLegRow(leg: RideLeg, snapshot: RealtimeSnapshot?) {
    val status = if (snapshot == null) LiveStatus.Scheduled
    else DelayResolver.statusAt(leg.realtimeTripId?.let { snapshot.trips[it] }, leg.boardingSequence)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        RouteBadge(leg.route)
        Column(Modifier.weight(1f)) {
            Text("${clock(leg.departure)} ${leg.from.name} (${leg.from.code})", fontWeight = FontWeight.Medium)
            Text("${clock(leg.arrival)} ${leg.to.name}", style = MaterialTheme.typography.bodySmall)
            Text("→ ${leg.headsign}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        StatusLabel(status)
    }
}
