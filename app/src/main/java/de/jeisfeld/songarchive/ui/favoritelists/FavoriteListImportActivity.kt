package de.jeisfeld.songarchive.ui.favoritelists

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.lifecycle.ViewModelProvider
import de.jeisfeld.songarchive.db.FavoriteListViewModel
import de.jeisfeld.songarchive.ui.theme.AppTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import de.jeisfeld.songarchive.R
import de.jeisfeld.songarchive.db.FavoriteListEntryInput
import de.jeisfeld.songarchive.network.NearbyMessageCodec

class FavoriteListImportActivity: AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val link = intent.data
        val payload = if (link != null) FavoriteListLink.decode(link.fragment) else {
            val songIds = intent.getStringExtra("SONG_IDS")?.takeIf { it.isNotBlank() }?.split(',').orEmpty()
            FavoriteListImportData(
                intent.getStringExtra("LIST_NAME").orEmpty(),
                intent.getBooleanExtra("LIST_SORTED", false),
                NearbyMessageCodec.decodeFavoriteEntries(intent.getStringExtra("LIST_ENTRIES"))
                    ?: songIds.mapIndexed { index, songId -> FavoriteListEntryInput(songId, index) }
            )
        }
        val viewModel = ViewModelProvider(this)[FavoriteListViewModel::class.java]
        setContent {
            AppTheme {
                if (payload == null) {
                    AlertDialog(
                        onDismissRequest = ::finish,
                        title = { Text(stringResource(R.string.import_favorite_list)) },
                        text = { Text(stringResource(R.string.invalid_favorite_list_link)) },
                        confirmButton = { TextButton(onClick = ::finish) { Text(stringResource(R.string.ok)) } }
                    )
                } else {
                    ImportDialog(payload, viewModel, ::finish)
                }
            }
        }
    }
}

@Composable
private fun ImportDialog(payload: FavoriteListImportData, viewModel: FavoriteListViewModel, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val name = payload.name
    var missing by remember { mutableStateOf<List<String>?>(null) }
    var existingListId by remember { mutableStateOf<Int?>(null) }
    var existingListChecked by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }

    LaunchedEffect(name) {
        existingListId = viewModel.getListByName(name)?.id
        existingListChecked = true
    }

    if (missing != null) {
        AlertDialog(
            onDismissRequest = { missing = null; onClose() },
            title = { Text(stringResource(id = R.string.import_favorite_list)) },
            text = {
                Text(stringResource(R.string.missing_songs, missing.orEmpty().joinToString(", ")),
                    Modifier.verticalScroll(rememberScrollState()))
            },
            confirmButton = { TextButton(onClick = { missing = null; onClose() }) { Text(stringResource(id = R.string.ok)) } }
        )
    } else {
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(id = R.string.import_favorite_list)) },
            text = {
                val textRes = if (existingListChecked && existingListId != null) {
                    R.string.confirm_overwrite_import_list
                } else {
                    R.string.confirm_import_list
                }
                Text(stringResource(id = textRes, name), Modifier.verticalScroll(rememberScrollState()))
            },
            confirmButton = {
                TextButton(enabled = existingListChecked && !importing, onClick = {
                    importing = true
                    scope.launch {
                        val targetListId = existingListId
                        val missingIds = if (targetListId != null) {
                            viewModel.overwriteListWithEntries(targetListId, payload.ordered, payload.entries)
                        } else {
                            viewModel.addListWithEntries(name, payload.entries, payload.ordered)
                        }
                        val unavailable = missingIds + payload.unavailableIds
                        if (unavailable.isNotEmpty()) {
                            missing = unavailable
                        } else {
                            onClose()
                        }
                    }
                }) { Text(stringResource(id = R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = onClose) { Text(stringResource(id = R.string.cancel)) } }
        )
    }
}
