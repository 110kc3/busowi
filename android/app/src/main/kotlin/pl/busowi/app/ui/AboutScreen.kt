package pl.busowi.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import pl.busowi.app.R
import pl.busowi.app.data.DataState
import pl.busowi.app.data.TimetableHolder

@Composable
fun AboutScreen(state: DataState.Ready, holder: TimetableHolder, modifier: Modifier) {
    val info = state.timetable.info
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.about_unofficial))
        Text(stringResource(R.string.about_package, info.feedVersion, info.firstDate.toString(), info.lastDate.toString()))
        if (state.appUpdateRequired) Text(stringResource(R.string.app_update_required), color = MaterialTheme.colorScheme.error)
        OutlinedButton(onClick = holder::refreshNow) { Text(stringResource(R.string.check_update)) }
        Text(stringResource(R.string.about_data), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.about_licence), style = MaterialTheme.typography.bodySmall)
    }
}
