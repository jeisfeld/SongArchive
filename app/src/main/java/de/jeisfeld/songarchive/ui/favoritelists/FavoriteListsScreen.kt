package de.jeisfeld.songarchive.ui.favoritelists

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import de.jeisfeld.songarchive.R
import de.jeisfeld.songarchive.db.FavoriteList
import de.jeisfeld.songarchive.db.FavoriteListViewModel
import de.jeisfeld.songarchive.network.PeerConnectionAction
import de.jeisfeld.songarchive.network.NearbyMessageCodec
import de.jeisfeld.songarchive.network.PeerConnectionMode
import de.jeisfeld.songarchive.network.PeerConnectionService
import de.jeisfeld.songarchive.network.PeerConnectionViewModel
import de.jeisfeld.songarchive.ui.theme.AppColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoriteListsScreen(viewModel: FavoriteListViewModel, onClose: () -> Unit) {
    var showAdd by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<FavoriteList?>(null) }
    var deleteTarget by remember { mutableStateOf<FavoriteList?>(null) }

    val lists by viewModel.lists.collectAsState()
    val context = LocalContext.current

    val orderedLists = remember { mutableStateListOf<FavoriteList>() }
    LaunchedEffect(lists) {
        orderedLists.clear()
        orderedLists.addAll(lists)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(id = R.string.favorite_lists)) },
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
                },
                actions = {
                    IconButton(onClick = { showAdd = true }) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_add),
                            contentDescription = stringResource(id = R.string.add_favorite_list)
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
                .padding(horizontal = dimensionResource(id = R.dimen.spacing_medium))
        ) {
            ReorderableFavoriteList(
                rows = orderedLists,
                rowKey = { it.id },
                modifier = Modifier.fillMaxSize(),
                onMove = { from, to ->
                    orderedLists.add(to, orderedLists.removeAt(from))
                    viewModel.updateListPositions(orderedLists.map { it.id })
                }
            ) { _, list ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = dimensionResource(id = R.dimen.spacing_vertical_medium))
                        .clickable {
                            val intent = Intent(context, FavoriteListSongsActivity::class.java).apply {
                                putExtra("LIST_ID", list.id)
                                putExtra("LIST_NAME", list.name)
                            }
                            context.startActivity(intent)
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(
                        dimensionResource(id = R.dimen.spacing_medium),
                        Alignment.End
                    )
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_drag_handle),
                        contentDescription = stringResource(id = R.string.drag_to_reorder),
                        tint = AppColors.TextColor
                    )
                    Text(text = list.name, color = AppColors.TextColor, modifier = Modifier.weight(1f))
                    ShareFavoriteListButton(list, viewModel)
                    IconButton(
                        onClick = { renameTarget = list },
                        modifier = Modifier.size(dimensionResource(id = R.dimen.icon_size_small))
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_edit),
                            contentDescription = stringResource(id = R.string.rename_favorite_list)
                        )
                    }
                    IconButton(
                        onClick = { deleteTarget = list },
                        modifier = Modifier.size(dimensionResource(id = R.dimen.icon_size_small))
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_delete),
                            contentDescription = stringResource(id = R.string.delete_favorite_list)
                        )
                    }
                }
            }
        }
    }

    if (showAdd) {
        var name by remember { mutableStateOf("") }
        var sorted by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text(stringResource(id = R.string.add_favorite_list)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(dimensionResource(id = R.dimen.spacing_small))) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        placeholder = { Text(stringResource(id = R.string.list_name)) }
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = sorted, onCheckedChange = { sorted = it })
                        Column {
                            Text(text = stringResource(id = R.string.sorted_list), color = AppColors.TextColor)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (name.isNotBlank()) viewModel.addList(name.trim(), sorted)
                    showAdd = false
                }) { Text(stringResource(id = R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text(stringResource(id = R.string.cancel)) } }
        )
    }

    renameTarget?.let { list ->
        var name by remember { mutableStateOf(list.name) }
        var sorted by remember { mutableStateOf(list.isSorted) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(stringResource(id = R.string.rename_favorite_list)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(dimensionResource(id = R.dimen.spacing_small))) {
                    OutlinedTextField(value = name, onValueChange = { name = it })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = sorted, onCheckedChange = { sorted = it })
                        Column {
                            Text(text = stringResource(id = R.string.sorted_list), color = AppColors.TextColor)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (name.isNotBlank()) viewModel.rename(list, name.trim(), sorted)
                    renameTarget = null
                }) { Text(stringResource(id = R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text(stringResource(id = R.string.cancel)) } }
        )
    }

    deleteTarget?.let { list ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(id = R.string.delete_favorite_list)) },
            text = { Text(stringResource(id = R.string.confirm_delete_list, list.name)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.delete(list)
                    deleteTarget = null
                }) { Text(stringResource(id = R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(stringResource(id = R.string.cancel)) } }
        )
    }
}

@Composable
private fun ShareFavoriteListButton(list: FavoriteList, viewModel: FavoriteListViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    val canSendNearby = PeerConnectionViewModel.peerConnectionMode == PeerConnectionMode.SERVER &&
        PeerConnectionViewModel.connectedDevices > 0
    val shareLink: () -> Unit = {
        expanded = false
        scope.launch {
            val link = withContext(Dispatchers.IO) {
                FavoriteListLink.create(list, viewModel.getSongEntries(list.id).map { it.entry })
            }
            if (link == null) {
                Toast.makeText(context, R.string.favorite_list_link_too_long, Toast.LENGTH_LONG).show()
            } else {
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, link)
                }
                context.startActivity(Intent.createChooser(share, null))
            }
        }
    }
    Box {
        IconButton(
            onClick = { if (canSendNearby) expanded = true else shareLink() },
            modifier = Modifier.size(dimensionResource(id = R.dimen.icon_size_small))
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_send),
                contentDescription = stringResource(id = R.string.share_favorite_list)
            )
        }
        DropdownMenu(expanded = expanded && canSendNearby, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.share_favorite_list_link)) }, onClick = shareLink)
            DropdownMenuItem(text = { Text(stringResource(R.string.send_favorite_list_nearby)) }, onClick = {
                expanded = false
                scope.launch {
                    val entries = withContext(Dispatchers.IO) { viewModel.getSongEntries(list.id).map { it.entry } }
                    val intent = Intent(context, PeerConnectionService::class.java).apply {
                        setAction(PeerConnectionAction.SHARE_FAVORITE_LIST.toString())
                        putExtra("ACTION", PeerConnectionAction.SHARE_FAVORITE_LIST)
                        putExtra("LIST_NAME", list.name)
                        putExtra("SONG_IDS", entries.joinToString(",") { it.songId })
                        putExtra("LIST_SORTED", list.isSorted)
                        putExtra("LIST_ENTRIES", NearbyMessageCodec.encodeFavoriteEntries(entries))
                    }
                    context.startService(intent)
                }
            })
        }
    }
}
