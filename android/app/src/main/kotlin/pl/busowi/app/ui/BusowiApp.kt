package pl.busowi.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.busowi.app.R
import pl.busowi.app.data.DataState
import pl.busowi.app.data.Favourites
import pl.busowi.app.data.LiveFeed
import pl.busowi.app.data.TimetableHolder

private enum class Tab(val label: Int, val glyph: String) {
    STOPS(R.string.tab_stops, "🚏"),
    PLANNER(R.string.tab_planner, "🧭"),
    ABOUT(R.string.tab_about, "ℹ"),
}

@Composable
fun BusowiApp(holder: TimetableHolder, liveFeed: LiveFeed, favourites: Favourites) {
    val state by holder.state.collectAsStateWithLifecycle()
    when (val current = state) {
        is DataState.Ready -> MainTabs(current, holder, liveFeed, favourites)
        DataState.Loading -> CenteredMessage(stringResource(R.string.loading_data), progress = true)
        DataState.Downloading -> CenteredMessage(stringResource(R.string.downloading_data), progress = true)
        is DataState.Failed -> CenteredMessage(
            stringResource(R.string.data_failed, current.message),
            action = stringResource(R.string.retry) to holder::refreshNow,
        )
    }
}

@Composable
private fun MainTabs(state: DataState.Ready, holder: TimetableHolder, liveFeed: LiveFeed, favourites: Favourites) {
    var tab by rememberSaveable { mutableStateOf(Tab.STOPS) }
    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { entry ->
                    NavigationBarItem(
                        selected = tab == entry,
                        onClick = { tab = entry },
                        icon = { Text(entry.glyph) },
                        label = { Text(stringResource(entry.label)) },
                    )
                }
            }
        },
    ) { padding ->
        val modifier = Modifier.padding(padding)
        when (tab) {
            Tab.STOPS -> StopsScreen(state.timetable, liveFeed, favourites, modifier)
            Tab.PLANNER -> PlannerScreen(state.timetable, liveFeed, modifier)
            Tab.ABOUT -> AboutScreen(state, holder, modifier)
        }
    }
}

@Composable
private fun CenteredMessage(message: String, progress: Boolean = false, action: Pair<String, () -> Unit>? = null) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (progress) CircularProgressIndicator()
        Text(message)
        action?.let { (label, onClick) -> Button(onClick = onClick) { Text(label) } }
    }
}
