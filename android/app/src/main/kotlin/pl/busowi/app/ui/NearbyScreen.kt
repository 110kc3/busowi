package pl.busowi.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import pl.busowi.app.R
import pl.busowi.app.data.LOCATION_PERMISSIONS
import pl.busowi.app.data.Timetable
import pl.busowi.app.data.currentLocation
import pl.busowi.app.data.hasLocationPermission
import pl.busowi.core.search.NearbyGroup

private sealed interface NearbyState {
    data object NeedsPermission : NearbyState
    data object Locating : NearbyState
    data object Unavailable : NearbyState
    data class Found(val groups: List<NearbyGroup>) : NearbyState
}

@Composable
fun NearbyScreen(timetable: Timetable, navigator: Navigator, modifier: Modifier) {
    val context = LocalContext.current
    var attempt by remember { mutableIntStateOf(0) }
    var state by remember {
        mutableStateOf(if (hasLocationPermission(context)) NearbyState.Locating else NearbyState.NeedsPermission)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        state = if (results.values.any { it }) NearbyState.Locating else NearbyState.NeedsPermission
        attempt += 1
    }
    LaunchedEffect(attempt, state == NearbyState.Locating) {
        if (state != NearbyState.Locating) return@LaunchedEffect
        val location = currentLocation(context)
        state = if (location == null) NearbyState.Unavailable
        else NearbyState.Found(timetable.search.nearby(location.latitude, location.longitude, limit = 30))
    }
    Column(modifier.fillMaxSize()) {
        BackTopBar({ TitleText(stringResource(R.string.nearby_stops)) }, navigator) {
            GlyphButton("⟳", stringResource(R.string.refresh)) {
                state = if (hasLocationPermission(context)) NearbyState.Locating else NearbyState.NeedsPermission
                attempt += 1
            }
        }
        when (val current = state) {
            NearbyState.NeedsPermission -> Column(Modifier.padding(16.dp)) {
                HintText(stringResource(R.string.location_needed))
                Button(onClick = { launcher.launch(LOCATION_PERMISSIONS) }) { Text(stringResource(R.string.allow_location)) }
            }
            NearbyState.Locating -> HintText(stringResource(R.string.locating))
            NearbyState.Unavailable -> HintText(stringResource(R.string.location_unavailable))
            is NearbyState.Found -> LazyColumn {
                items(current.groups, key = { it.group.name }) { nearby ->
                    StopRow(nearby.group, navigator, trailing = stringResource(R.string.metres, nearby.metres))
                }
            }
        }
    }
}
