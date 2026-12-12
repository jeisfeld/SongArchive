package de.jeisfeld.songarchive.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import de.jeisfeld.songarchive.R
import de.jeisfeld.songarchive.audio.RepetitionDuration
import java.math.BigDecimal
import java.text.DecimalFormatSymbols

@Composable
internal fun localizedRepetitionMinutes(minutes: BigDecimal): String {
    val locale = LocalConfiguration.current.locales[0]
    val separator = remember(locale) {
        if (DecimalFormatSymbols.getInstance(locale).decimalSeparator == ',') ',' else '.'
    }
    return minutes.stripTrailingZeros().toPlainString().replace('.', separator)
}

@Composable
internal fun RepetitionDurationDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val currentMinutes = remember(context) { RepetitionDuration.load(context) }
    val initialText = currentMinutes?.let { localizedRepetitionMinutes(it) }.orEmpty()
    var infinite by rememberSaveable { mutableStateOf(currentMinutes == null) }
    var input by rememberSaveable { mutableStateOf(initialText) }
    val minutes = RepetitionDuration.parseMinutes(input)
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
                        onValueChange = { input = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.audio_repetition_minutes)) },
                        supportingText = { Text(stringResource(R.string.audio_repetition_minutes_help)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        isError = input.isNotEmpty() && minutes == null
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = infinite || minutes != null,
                onClick = {
                    RepetitionDuration.save(context, if (infinite) null else requireNotNull(minutes))
                    onDismiss()
                }
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}
