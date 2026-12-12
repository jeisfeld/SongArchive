package de.jeisfeld.songarchive.ui.settings

import android.text.format.DateFormat
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import de.jeisfeld.songarchive.R
import de.jeisfeld.songarchive.network.DefaultNetworkConnection
import de.jeisfeld.songarchive.audio.AudioInterruptionMode
import de.jeisfeld.songarchive.audio.AudioSyncStatus
import de.jeisfeld.songarchive.audio.OfflineAudio
import de.jeisfeld.songarchive.audio.PlaybackMode
import de.jeisfeld.songarchive.audio.RepetitionDuration
import de.jeisfeld.songarchive.ui.theme.AppColors
import de.jeisfeld.songarchive.utils.LanguageUtil
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: SettingsViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val selectedLanguage by viewModel.language.collectAsState()
    val selectedDefaultConnection by viewModel.defaultNetworkConnection.collectAsState()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(id = R.string.settings)) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = AppColors.Background,
                    titleContentColor = AppColors.TextColor
                ),
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_close),
                            contentDescription = "Close",
                            modifier = Modifier.padding(dimensionResource(id = R.dimen.spacing_small))
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AppColors.Background)
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = dimensionResource(id = R.dimen.spacing_medium))
        ) {
            Text(
                text = stringResource(id = R.string.settings),
                style = MaterialTheme.typography.headlineSmall
            )
            Spacer(modifier = Modifier.padding(dimensionResource(id = R.dimen.spacing_small)))

            val options = listOf("system", "en", "de")
            val optionTexts = stringArrayResource(id = R.array.app_language_options)
            var showDialog by remember { mutableStateOf(false) }
            val selectedText = optionTexts[options.indexOf(selectedLanguage)]

            TextButton(onClick = { showDialog = true }) {
                Text(stringResource(id = R.string.app_language) + ": " + selectedText)
            }

            if (showDialog) {
                AlertDialog(
                    onDismissRequest = { showDialog = false },
                    title = { Text(stringResource(id = R.string.app_language)) },
                    text = {
                        Column {
                            options.forEachIndexed { index, option ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            viewModel.setLanguage(option)
                                            LanguageUtil.applyAppLanguage(option)
                                            showDialog = false
                                        }
                                ) {
                                    RadioButton(
                                        selected = selectedLanguage == option,
                                        onClick = {
                                            viewModel.setLanguage(option)
                                            LanguageUtil.applyAppLanguage(option)
                                            showDialog = false
                                        },
                                        colors = RadioButtonDefaults.colors(
                                            selectedColor = AppColors.TextColor,
                                            unselectedColor = AppColors.TextColorLight
                                        )
                                    )
                                    Text(
                                        text = optionTexts[index],
                                        modifier = Modifier.padding(start = dimensionResource(id = R.dimen.spacing_medium)),
                                        color = AppColors.TextColor
                                    )
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showDialog = false }) { Text(stringResource(id = R.string.cancel)) }
                    }
                )
            }

            Spacer(modifier = Modifier.padding(dimensionResource(id = R.dimen.spacing_small)))

            var showConnectionDialog by remember { mutableStateOf(false) }
            val selectedConnection = DefaultNetworkConnection.fromId(selectedDefaultConnection)
            val selectedConnectionText = stringResource(selectedConnection.label)

            TextButton(onClick = { showConnectionDialog = true }) {
                Text(stringResource(id = R.string.default_network_connection) + ": " + selectedConnectionText)
            }

            if (showConnectionDialog) {
                AlertDialog(
                    onDismissRequest = { showConnectionDialog = false },
                    title = { Text(stringResource(id = R.string.default_network_connection)) },
                    text = {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            DefaultNetworkConnection.entries.forEach { option ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            viewModel.setDefaultNetworkConnection(option.id)
                                            showConnectionDialog = false
                                        }
                                ) {
                                    RadioButton(
                                        selected = selectedConnection == option,
                                        onClick = {
                                            viewModel.setDefaultNetworkConnection(option.id)
                                            showConnectionDialog = false
                                        },
                                        colors = RadioButtonDefaults.colors(
                                            selectedColor = AppColors.TextColor,
                                            unselectedColor = AppColors.TextColorLight
                                        )
                                    )
                                    Text(
                                        text = stringResource(option.label),
                                        modifier = Modifier.padding(start = dimensionResource(id = R.dimen.spacing_medium)),
                                        color = AppColors.TextColor
                                    )
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showConnectionDialog = false }) { Text(stringResource(id = R.string.cancel)) }
                    }
                )
            }

            Spacer(modifier = Modifier.padding(dimensionResource(id = R.dimen.spacing_small)))

            TextButton(onClick = {
                val appName = context.getString(R.string.app_name)
                val hint = when (openBatteryOptimizationSettings(context.packageName, context::startActivity)) {
                    BatterySettingsPage.APP_BATTERY_USAGE -> null
                    BatterySettingsPage.APP_INFO -> context.getString(R.string.battery_settings_app_info_hint)
                    BatterySettingsPage.OPTIMIZATION_LIST -> context.getString(R.string.battery_settings_list_hint, appName)
                    null -> context.getString(R.string.battery_settings_manual_hint, appName)
                }
                if (hint != null) Toast.makeText(context, hint, Toast.LENGTH_LONG).show()
            }) {
                Text(stringResource(id = R.string.configure_battery_optimizations))
            }

            Spacer(modifier = Modifier.padding(dimensionResource(id = R.dimen.spacing_small)))
            ViewerColorsSetting()
            PlaybackModeSetting()
            AudioInterruptionSetting()
            Spacer(modifier = Modifier.padding(dimensionResource(id = R.dimen.spacing_small)))
            var showOfflineAudioDialog by rememberSaveable { mutableStateOf(false) }
            TextButton(onClick = { showOfflineAudioDialog = true }) {
                Text(stringResource(R.string.offline_audio))
            }
            if (showOfflineAudioDialog) {
                OfflineAudioSettingsDialog(OfflineAudio.get(context)) { showOfflineAudioDialog = false }
            }
        }
    }
}

@Composable
private fun PlaybackModeSetting() {
    val context = LocalContext.current
    val mode by remember(context) { PlaybackMode.observe(context) }
        .collectAsState(initial = PlaybackMode.load(context))
    var showDialog by rememberSaveable { mutableStateOf(false) }
    var showDuration by rememberSaveable { mutableStateOf(false) }
    val duration by remember(context) { RepetitionDuration.observe(context) }
        .collectAsState(initial = RepetitionDuration.load(context))
    val label = stringResource(R.string.audio_playback_mode)
    TextButton(onClick = { showDialog = true }) {
        Text("$label: ${stringResource(mode.label)}")
    }

    if (showDuration) {
        RepetitionDurationDialog(duration, onDismiss = { showDuration = false }) {
            RepetitionDuration.save(context, it)
            showDuration = false
        }
    } else if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text(label) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Column(modifier = Modifier.selectableGroup()) {
                        PlaybackMode.entries.forEach { option ->
                            Row(
                                modifier = Modifier.fillMaxWidth().selectable(
                                    selected = mode == option,
                                    role = Role.RadioButton,
                                    onClick = {
                                        option.save(context)
                                        showDialog = false
                                    }
                                ).heightIn(min = dimensionResource(R.dimen.icon_size_large)),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = mode == option,
                                    onClick = null,
                                    colors = RadioButtonDefaults.colors(
                                        selectedColor = AppColors.TextColor,
                                        unselectedColor = AppColors.TextColorLight
                                    )
                                )
                                Text(
                                    text = stringResource(option.label),
                                    modifier = Modifier.padding(start = dimensionResource(R.dimen.spacing_medium)),
                                    color = AppColors.TextColor
                                )
                            }
                        }
                    }
                    val durationText = if (duration == RepetitionDuration.INFINITE) {
                        stringResource(R.string.audio_repetition_infinite)
                    } else {
                        stringResource(R.string.audio_repetition_minutes_value, duration)
                    }
                    TextButton(onClick = { showDuration = true }) {
                        Text(stringResource(R.string.audio_repetition_duration_value, durationText))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDialog = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@Composable
private fun RepetitionDurationDialog(currentMinutes: Int, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var infinite by rememberSaveable { mutableStateOf(currentMinutes == RepetitionDuration.INFINITE) }
    var input by rememberSaveable {
        mutableStateOf(currentMinutes.takeIf { it != RepetitionDuration.INFINITE }?.toString().orEmpty())
    }
    val minutes = input.toIntOrNull()?.takeIf { it in RepetitionDuration.finiteMinutes }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.audio_repetition_duration)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Row(
                    modifier = Modifier.fillMaxWidth().toggleable(
                        value = infinite,
                        role = Role.Switch,
                        onValueChange = { infinite = it }
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(stringResource(R.string.audio_repetition_infinite))
                    Switch(checked = infinite, onCheckedChange = null)
                }
                if (!infinite) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { if (it.length <= 2 && it.all(Char::isDigit)) input = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.audio_repetition_minutes)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        isError = input.isNotEmpty() && minutes == null
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = infinite || minutes != null,
                onClick = { onSave(if (infinite) RepetitionDuration.INFINITE else requireNotNull(minutes)) }
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

@Composable
private fun AudioInterruptionSetting() {
    val context = LocalContext.current
    val mode by remember(context) { AudioInterruptionMode.observe(context) }
        .collectAsState(initial = AudioInterruptionMode.load(context))
    var showDialog by rememberSaveable { mutableStateOf(false) }
    val label = stringResource(R.string.audio_interruption)
    TextButton(onClick = { showDialog = true }) {
        Text(stringResource(R.string.audio_interruption_summary, stringResource(mode.label)))
    }

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text(label) },
            text = {
                Column(modifier = Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                    AudioInterruptionMode.entries.forEach { option ->
                        Row(
                            modifier = Modifier.fillMaxWidth().selectable(
                                selected = mode == option,
                                role = Role.RadioButton,
                                onClick = {
                                    option.save(context)
                                    showDialog = false
                                }
                            ).heightIn(min = dimensionResource(R.dimen.icon_size_large)),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = mode == option,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = AppColors.TextColor,
                                    unselectedColor = AppColors.TextColorLight
                                )
                            )
                            Text(
                                text = stringResource(option.label),
                                modifier = Modifier.padding(start = dimensionResource(R.dimen.spacing_medium)),
                                color = AppColors.TextColor
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDialog = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@Composable
private fun OfflineAudioSettingsDialog(audio: OfflineAudio, onClose: () -> Unit) {
    val context = LocalContext.current
    val settings by audio.settings.collectAsState()
    val downloads by audio.downloads.collectAsState()
    val progress by audio.progress.collectAsState()
    val lastSync by audio.lastSync.collectAsState()
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val deleting = progress.status == AudioSyncStatus.DELETING

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.offline_audio)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.spacing_small))
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.offline_audio_enable), modifier = Modifier.weight(1f))
                    Switch(
                        checked = settings.enabled,
                        onCheckedChange = { audio.configure(enabled = it) },
                        enabled = !deleting
                    )
                }
                if (settings.enabled) {
                    Text(stringResource(R.string.offline_audio_network), style = MaterialTheme.typography.bodyMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = settings.wifiOnly, onClick = { audio.configure(wifiOnly = true) })
                        Text(stringResource(R.string.offline_audio_wifi), Modifier.clickable { audio.configure(wifiOnly = true) })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = !settings.wifiOnly, onClick = { audio.configure(wifiOnly = false) })
                        Text(stringResource(R.string.offline_audio_any_network), Modifier.clickable { audio.configure(wifiOnly = false) })
                    }
                }

                val size = Formatter.formatFileSize(context, downloads.values.sum())
                Text(stringResource(R.string.offline_audio_downloaded, downloads.size, size))
                if (lastSync > 0) {
                    val date = Date(lastSync)
                    val formatted = "${DateFormat.getDateFormat(context).format(date)} ${DateFormat.getTimeFormat(context).format(date)}"
                    Text(stringResource(R.string.offline_audio_last_sync, formatted))
                }
                when (progress.status) {
                    AudioSyncStatus.IDLE -> Unit
                    AudioSyncStatus.QUEUED -> Text(stringResource(R.string.offline_audio_queued))
                    AudioSyncStatus.RETRYING -> Text(stringResource(R.string.offline_audio_retry))
                    AudioSyncStatus.DELETING -> Text(stringResource(R.string.offline_audio_deleting))
                    AudioSyncStatus.DELETE_FAILED -> Text(stringResource(R.string.offline_audio_delete_failed))
                    AudioSyncStatus.RUNNING -> {
                        if (progress.total > 0) {
                            Text(stringResource(R.string.offline_audio_progress, progress.checked, progress.total))
                            LinearProgressIndicator(
                                progress = { progress.checked.toFloat() / progress.total },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Text(stringResource(R.string.offline_audio_checking))
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }

                if (settings.enabled) {
                    TextButton(
                        onClick = audio::syncNow,
                        enabled = progress.status != AudioSyncStatus.RUNNING && progress.status != AudioSyncStatus.QUEUED
                    ) { Text(stringResource(R.string.offline_audio_sync_now)) }
                }
                TextButton(
                    onClick = { confirmDelete = true },
                    enabled = !deleting && (downloads.isNotEmpty() || progress.status == AudioSyncStatus.DELETE_FAILED)
                ) { Text(stringResource(R.string.offline_audio_delete)) }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
        }
    )

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.offline_audio_delete)) },
            text = {
                Text(
                    stringResource(
                        if (settings.enabled) R.string.offline_audio_delete_and_disable
                        else R.string.offline_audio_delete_confirm
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    audio.deleteDownloads()
                }) { Text(stringResource(R.string.offline_audio_delete_action)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}
