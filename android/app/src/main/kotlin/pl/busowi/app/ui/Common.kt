package pl.busowi.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import pl.busowi.app.R
import pl.busowi.core.data.Stop
import pl.busowi.core.time.TRANSIT_ZONE
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dayFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d.MM", Locale.getDefault()).withZone(TRANSIT_ZONE)
private val dateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d.MM.yyyy", Locale.getDefault())

fun dayAndClock(instant: Instant): String = "${dayFormat.format(instant)} ${clock(instant)}"

fun longDate(date: LocalDate): String = dateFormat.format(date)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackTopBar(
    title: @Composable () -> Unit,
    navigator: Navigator,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        title = title,
        navigationIcon = {
            IconButton(onClick = navigator::pop) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
            }
        },
        actions = actions,
        windowInsets = WindowInsets(0, 0, 0, 0),
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
    )
}

@Composable
fun TitleText(text: String) = Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)

@Composable
fun ActionIcon(icon: ImageVector, description: String, tint: androidx.compose.ui.graphics.Color? = null, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        if (tint == null) Icon(icon, contentDescription = description) else Icon(icon, contentDescription = description, tint = tint)
    }
}

@Composable
fun SearchField(value: String, onValueChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text(placeholder) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = if (value.isNotEmpty()) {
            { ActionIcon(Icons.Filled.Clear, stringResource(R.string.clear)) { onValueChange("") } }
        } else null,
        singleLine = true,
        shape = MaterialTheme.shapes.large,
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
        ),
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

fun openInMaps(context: Context, stop: Stop) {
    val label = Uri.encode(stop.name)
    val uri = Uri.parse("geo:${stop.lat},${stop.lon}?q=${stop.lat},${stop.lon}($label)")
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.no_maps_app, Toast.LENGTH_SHORT).show()
    }
}

private enum class PickerStep { NONE, DATE, TIME }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateTimeChip(value: Instant?, onChange: (Instant?) -> Unit) {
    var step by remember { mutableStateOf(PickerStep.NONE) }
    var chosenDate by remember { mutableStateOf<LocalDate?>(null) }
    AssistChip(
        onClick = { step = PickerStep.DATE },
        label = { Text(value?.let(::dayAndClock) ?: stringResource(R.string.now)) },
        leadingIcon = { Icon(Icons.Filled.Schedule, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize)) },
    )
    if (value != null) AssistChip(onClick = { onChange(null) }, label = { Text(stringResource(R.string.now)) })
    val base = (value ?: Instant.now()).atZone(TRANSIT_ZONE)
    when (step) {
        PickerStep.NONE -> Unit
        PickerStep.DATE -> {
            val initialMillis = base.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            val dateState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
            DatePickerDialog(
                onDismissRequest = { step = PickerStep.NONE },
                confirmButton = {
                    TextButton(onClick = {
                        chosenDate = dateState.selectedDateMillis
                            ?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                            ?: base.toLocalDate()
                        step = PickerStep.TIME
                    }) { Text(stringResource(R.string.ok)) }
                },
                dismissButton = { TextButton(onClick = { step = PickerStep.NONE }) { Text(stringResource(R.string.cancel)) } },
            ) { DatePicker(state = dateState) }
        }
        PickerStep.TIME -> {
            val timeState = rememberTimePickerState(initialHour = base.hour, initialMinute = base.minute, is24Hour = true)
            AlertDialog(
                onDismissRequest = { step = PickerStep.NONE },
                confirmButton = {
                    TextButton(onClick = {
                        val date = chosenDate ?: base.toLocalDate()
                        onChange(LocalDateTime.of(date, LocalTime.of(timeState.hour, timeState.minute)).atZone(TRANSIT_ZONE).toInstant())
                        step = PickerStep.NONE
                    }) { Text(stringResource(R.string.ok)) }
                },
                dismissButton = { TextButton(onClick = { step = PickerStep.NONE }) { Text(stringResource(R.string.cancel)) } },
                text = { TimePicker(state = timeState) },
            )
        }
    }
}
