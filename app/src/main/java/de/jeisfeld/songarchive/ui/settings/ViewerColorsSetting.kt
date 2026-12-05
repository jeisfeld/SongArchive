package de.jeisfeld.songarchive.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import de.jeisfeld.songarchive.R
import de.jeisfeld.songarchive.ui.theme.ViewerColorSetting
import de.jeisfeld.songarchive.ui.theme.ViewerColors
import de.jeisfeld.songarchive.ui.theme.currentViewerColors
import de.jeisfeld.songarchive.ui.theme.parseViewerHex
import de.jeisfeld.songarchive.ui.theme.toViewerHex

@Composable
internal fun ViewerColorsSetting() {
    var showColors by rememberSaveable { mutableStateOf(false) }
    var setting by rememberSaveable { mutableStateOf<ViewerColorSetting?>(null) }
    val title = stringResource(R.string.viewer_colors)
    TextButton(onClick = { showColors = true }) { Text(title) }

    if (showColors) {
        val colors = currentViewerColors()
        val scrollState = rememberScrollState()
        val selected = setting
        if (selected == null) {
            AlertDialog(
                onDismissRequest = { showColors = false },
                title = { Text(title) },
                text = {
                    Column(Modifier.verticalScroll(scrollState)) {
                        ViewerColorGroup(R.string.viewer_colors_lyrics, lyricSettings, colors) { setting = it }
                        Spacer(Modifier.height(16.dp))
                        ViewerColorGroup(R.string.viewer_colors_chords, chordSettings, colors) { setting = it }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showColors = false }) { Text(stringResource(R.string.close)) }
                }
            )
        } else {
            val context = LocalContext.current
            ViewerColorEditor(selected, colors[selected], onDismiss = { setting = null }) { color ->
                selected.save(context, color)
                setting = null
            }
        }
    }
}

@Composable
private fun ViewerColorGroup(
    headingLabel: Int,
    settings: List<ViewerColorSetting>,
    colors: ViewerColors,
    onSelect: (ViewerColorSetting) -> Unit
) {
    Text(
        stringResource(headingLabel),
        modifier = Modifier.padding(top = 4.dp, bottom = 12.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall
    )
    settings.forEach { setting ->
        Row(
            Modifier.fillMaxWidth().heightIn(min = 36.dp).clickable(role = Role.Button) { onSelect(setting) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(stringResource(setting.label), Modifier.weight(1f))
            ColorSwatch(colors[setting])
        }
    }
}

@Composable
private fun ViewerColorEditor(
    setting: ViewerColorSetting,
    initial: Color,
    onDismiss: () -> Unit,
    onSave: (Color?) -> Unit
) {
    var input by rememberSaveable(setting) { mutableStateOf(initial.toViewerHex()) }
    var selection by rememberSaveable(setting, stateSaver = SpectrumColor.Saver) {
        mutableStateOf(SpectrumColor.fromRgb(initial))
    }
    val updateHex: (String) -> Unit = { value ->
        input = value
        parseViewerHex(value)?.let { selection = SpectrumColor.fromRgb(it, selection) }
    }
    val color = parseViewerHex(input)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(setting.label)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ColorSpectrumPicker(selection) {
                    selection = it
                    input = it.rgb.toViewerHex()
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = updateHex,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.viewer_color_hex)) },
                    placeholder = { Text("#RRGGBB") },
                    trailingIcon = { if (color != null) ColorSwatch(color) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false)
                )
                presetColors.chunked(4).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        row.forEach { preset ->
                            val label = preset.toViewerHex()
                            Box(
                                Modifier.weight(1f).heightIn(min = 48.dp)
                                    .semantics { contentDescription = label }
                                    .clickable(role = Role.Button) { updateHex(label) },
                                contentAlignment = Alignment.Center
                            ) { ColorSwatch(preset) }
                        }
                    }
                }
                TextButton(onClick = { onSave(null) }) { Text(stringResource(R.string.viewer_color_reset)) }
            }
        },
        confirmButton = {
            TextButton(onClick = { color?.let(onSave) }, enabled = color != null) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

@Composable
private fun ColorSwatch(color: Color) {
    Box(Modifier.size(24.dp).background(color, CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
}

private val lyricSettings = listOf(ViewerColorSetting.LYRICS_TEXT, ViewerColorSetting.LYRICS_BACKGROUND)
private val chordSettings = listOf(
    ViewerColorSetting.CHORD_LYRICS, ViewerColorSetting.CHORD_BACKGROUND, ViewerColorSetting.CHORDS,
    ViewerColorSetting.CHORD_COMMENTS, ViewerColorSetting.CHORD_DETAILS, ViewerColorSetting.CHORD_PITCH
)
private val presetColors = listOf(
    Color.Black, Color.White, Color(0xFF757575), Color(0xFFFFF1D6),
    Color(0xFFA61B1B), Color(0xFF16704B), Color(0xFF00649E), Color(0xFFFFCB66)
)
