package pl.busowi.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Update
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.busowi.app.BuildConfig
import pl.busowi.app.R
import pl.busowi.app.data.DataState
import pl.busowi.app.data.Favourites
import pl.busowi.app.data.OfflineMapState
import pl.busowi.app.data.OfflineMaps
import pl.busowi.app.data.TimetableHolder

private const val OFFLINE_MAP_MEGABYTES = 137

@Composable
fun AboutScreen(state: DataState.Ready, holder: TimetableHolder, offlineMaps: OfflineMaps, favourites: Favourites, modifier: Modifier) {
    val info = state.timetable.info
    val offline by offlineMaps.state.collectAsStateWithLifecycle()
    val widgetStop by favourites.widgetStop.collectAsStateWithLifecycle()
    val favouriteNames by favourites.names.collectAsStateWithLifecycle()
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            IconBubble(Icons.Filled.DirectionsBus, 56.dp)
            Column {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodySmall)
            }
        }
        Text(stringResource(R.string.about_unofficial))
        InfoCard(Icons.Filled.Update, stringResource(R.string.timetable)) {
            Text(stringResource(R.string.about_package, info.feedVersion, info.firstDate.toString(), info.lastDate.toString()))
            if (state.appUpdateRequired) Text(stringResource(R.string.app_update_required), color = MaterialTheme.colorScheme.error)
            OutlinedButton(onClick = holder::refreshNow) { Text(stringResource(R.string.check_update)) }
        }
        InfoCard(Icons.Filled.Map, stringResource(R.string.offline_map)) {
            when (val current = offline) {
                OfflineMapState.Missing -> {
                    Text(stringResource(R.string.offline_map_info, OFFLINE_MAP_MEGABYTES))
                    Button(onClick = offlineMaps::download) { Text(stringResource(R.string.offline_map_download)) }
                }
                is OfflineMapState.Downloading -> {
                    val fraction = if (current.totalBytes > 0) current.downloadedBytes.toFloat() / current.totalBytes else 0f
                    Text(stringResource(R.string.offline_map_progress, (fraction * 100).toInt()))
                    LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                    OutlinedButton(onClick = offlineMaps::delete) { Text(stringResource(R.string.cancel)) }
                }
                is OfflineMapState.Ready -> {
                    Text(stringResource(R.string.offline_map_ready, (current.file.length() / 1_000_000).toInt()))
                    OutlinedButton(onClick = offlineMaps::delete) { Text(stringResource(R.string.offline_map_delete)) }
                }
                is OfflineMapState.Failed -> {
                    Text(stringResource(R.string.offline_map_failed, current.message), color = MaterialTheme.colorScheme.error)
                    Button(onClick = offlineMaps::download) { Text(stringResource(R.string.retry)) }
                }
            }
        }
        InfoCard(Icons.Filled.Widgets, stringResource(R.string.widget_name)) {
            val stop = widgetStop ?: favouriteNames.firstOrNull()
            Text(if (stop != null) stringResource(R.string.widget_shows, stop) else stringResource(R.string.widget_empty))
            Text(stringResource(R.string.widget_how), style = MaterialTheme.typography.bodySmall)
        }
        InfoCard(Icons.Filled.CloudDownload, stringResource(R.string.sources)) {
            Text(stringResource(R.string.about_data), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.about_map), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.about_licence), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun InfoCard(icon: ImageVector, title: String, content: @Composable () -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconBubble(icon, 32.dp)
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            content()
        }
    }
}
