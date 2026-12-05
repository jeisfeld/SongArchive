package de.jeisfeld.songarchive.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import de.jeisfeld.songarchive.R
import de.jeisfeld.songarchive.network.ClientMode
import de.jeisfeld.songarchive.network.PeerConnectionMode
import de.jeisfeld.songarchive.ui.theme.AppColors

@Composable
fun NetworkModeMenu(
    expanded: Boolean,
    context: Context,
    selectedNetworkMode: PeerConnectionMode,
    selectedClientMode: ClientMode,
    onModeSelected: (PeerConnectionMode, ClientMode) -> Unit,
    onDismiss: () -> Unit
) {
    val networkOptions = listOf(PeerConnectionMode.DISABLED, PeerConnectionMode.SERVER, PeerConnectionMode.CLIENT)
    var selectedNetworkOption by remember { mutableStateOf(selectedNetworkMode) }
    val clientOptions = listOf(
        ClientMode.LYRICS_DEFAULT, ClientMode.LYRICS_BS, ClientMode.LYRICS_BW, ClientMode.LYRICS_WB,
        ClientMode.CHORDS, ClientMode.CHORDS_NO_CAPO
    )
    var selectedClientOption by remember { mutableStateOf(selectedClientMode) }

    val verticalOffset = dimensionResource(R.dimen.network_menu_vertical_offset)
    val menuWidth = dimensionResource(R.dimen.network_menu_width)
    val rightMargin = dimensionResource(R.dimen.network_menu_right_margin)
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        offset = DpOffset(screenWidth - menuWidth - rightMargin, verticalOffset),
        modifier = Modifier.background(AppColors.BackgroundShaded)
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            tonalElevation = 4.dp,
            color = AppColors.BackgroundShaded,
            modifier = Modifier.width(menuWidth)
        ) {
            Column(Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) {
                Text(
                    text = stringResource(R.string.network_mode),
                    style = MaterialTheme.typography.headlineSmall,
                    color = AppColors.TextColor
                )

                Spacer(Modifier.height(4.dp))

                val networkLabels = stringArrayResource(R.array.network_modes)
                Column(Modifier.selectableGroup()) {
                    networkOptions.forEachIndexed { index, option ->
                        NetworkModeOption(networkLabels[index], selectedNetworkOption == option) {
                            selectedNetworkOption = option
                        }
                    }
                }

                if (selectedNetworkOption == PeerConnectionMode.CLIENT) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.client_type),
                        style = MaterialTheme.typography.titleMedium,
                        color = AppColors.TextColor
                    )
                    Spacer(Modifier.height(4.dp))

                    val clientLabels = stringArrayResource(R.array.client_modes)
                    Column(Modifier.selectableGroup()) {
                        clientOptions.forEachIndexed { index, option ->
                            NetworkModeOption(clientLabels[index], selectedClientOption == option) {
                                selectedClientOption = option
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(context.getString(R.string.cancel))
                    }
                    Spacer(modifier = Modifier.width(dimensionResource(R.dimen.spacing_medium)))
                    TextButton(onClick = {
                        onModeSelected(selectedNetworkOption, selectedClientOption)
                    }) {
                        Text(context.getString(R.string.ok))
                    }
                }

            }
        }
    }
}

@Composable
private fun NetworkModeOption(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 36.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(
                selectedColor = AppColors.TextColor,
                unselectedColor = AppColors.TextColorLight
            )
        )
        Text(
            text = label,
            modifier = Modifier.padding(start = dimensionResource(R.dimen.spacing_medium), top = 4.dp, bottom = 4.dp),
            color = AppColors.TextColor
        )
    }
}
