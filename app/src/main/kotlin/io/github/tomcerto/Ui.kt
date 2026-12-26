package io.github.tomcerto

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView

@UnstableApi
@Composable
fun App(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val library by viewModel.playback.library.data.collectAsStateWithLifecycle()
    val now by viewModel.playback.now.collectAsStateWithLifecycle()

    BackHandler(state.playerOpen) { viewModel.showPlayer(false) }
    BackHandler(!state.playerOpen && state.playlistId != null) { viewModel.openPlaylist(null) }

    Scaffold(
        bottomBar = {
            Column {
                state.transfer?.let { TransferBar(it, viewModel::cancelTransfer) }
                state.message?.let { message ->
                    Surface(tonalElevation = 6.dp) {
                        Text(message, Modifier.fillMaxWidth().clickable { viewModel.clearMessage() }.padding(12.dp))
                    }
                }
                val current = now
                if (current != null && !state.playerOpen) MiniPlayer(viewModel, current)
                NavigationBar {
                    NavigationBarItem(
                        selected = state.tab == 0,
                        onClick = { viewModel.selectTab(0); viewModel.showPlayer(false) },
                        icon = { Text("🔍") },
                        label = { Text("Buscar") },
                    )
                    NavigationBarItem(
                        selected = state.tab == 1,
                        onClick = { viewModel.selectTab(1); viewModel.showPlayer(false) },
                        icon = { Text("📁") },
                        label = { Text("Salvos") },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                state.playerOpen -> PlayerScreen(viewModel, state, library, now)
                state.tab == 0 -> SearchScreen(viewModel, state)
                else -> LibraryScreen(viewModel, state, library)
            }
        }
    }
}

@Composable
private fun TransferBar(transfer: Transfer, onCancel: () -> Unit) {
    Surface(tonalElevation = 3.dp) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(transfer.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${transfer.step}… ${(transfer.progress * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                TextButton(onClick = onCancel) { Text("Cancelar") }
            }
            LinearProgressIndicator(progress = { transfer.progress }, modifier = Modifier.fillMaxWidth())
        }
    }
}

@UnstableApi
@Composable
private fun MiniPlayer(viewModel: MainViewModel, now: NowPlaying) {
    Surface(tonalElevation = 6.dp) {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                now.title,
                Modifier.weight(1f).clickable { viewModel.showPlayer(true) }.padding(vertical = 16.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            TextButton(onClick = {
                val player = viewModel.playback.player
                if (player.isPlaying) player.pause() else player.play()
            }) { Text("⏯") }
            TextButton(onClick = viewModel::closePlayer) { Text("✕") }
        }
    }
}

@Composable
private fun VideoRow(
    title: String,
    detail: String,
    thumbnail: String?,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumbnail(thumbnail, Modifier.size(width = 112.dp, height = 63.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(detail, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

private fun duration(seconds: Long): String {
    if (seconds <= 0) return ""
    val minutes = seconds / 60
    val rest = (seconds % 60).toString().padStart(2, '0')
    return if (minutes < 60) "$minutes:$rest" else "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')}:$rest"
}

private fun tone(semitones: Int) = if (semitones > 0) "+$semitones" else "$semitones"

@UnstableApi
@Composable
private fun SearchScreen(viewModel: MainViewModel, state: UiState) {
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = state.query,
            onValueChange = viewModel::setQuery,
            label = { Text("Buscar no YouTube ou colar link") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                focus.clearFocus()
                viewModel.search()
            }),
            trailingIcon = {
                if (state.query.isNotEmpty()) TextButton(onClick = { viewModel.setQuery("") }) { Text("✕") }
            },
            modifier = Modifier.fillMaxWidth().padding(12.dp),
        )
        if (state.searching) {
            CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(24.dp))
        }
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(state.results) { _, result ->
                VideoRow(
                    title = result.title,
                    detail = listOf(result.uploader, duration(result.seconds)).filter { it.isNotEmpty() }
                        .joinToString(" · "),
                    thumbnail = result.thumbnail,
                    onClick = { viewModel.open(result.url) },
                )
            }
        }
    }
}

@UnstableApi
@Composable
private fun PlayerScreen(viewModel: MainViewModel, state: UiState, library: LibraryData, now: NowPlaying?) {
    val error by viewModel.playback.error.collectAsStateWithLifecycle()
    var choosing by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TextButton(onClick = { viewModel.showPlayer(false) }) { Text("‹ Voltar") }
        state.opening?.let {
            CircularProgressIndicator()
            Text(it)
            TextButton(onClick = viewModel::closePlayer) { Text("Cancelar") }
        }
        if (now == null) return@Column

        AndroidView(
            factory = { context ->
                PlayerView(context).apply {
                    player = viewModel.playback.player
                    keepScreenOn = true
                }
            },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
        )
        Text(now.title, style = MaterialTheme.typography.titleMedium)
        error?.let { Text(it.message, color = MaterialTheme.colorScheme.error) }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalButton(
                onClick = { viewModel.playback.setSemitones(now.semitones - 1) },
                enabled = now.semitones > -12,
            ) { Text("−1") }
            Text("Tom ${tone(now.semitones)}", style = MaterialTheme.typography.headlineMedium)
            FilledTonalButton(
                onClick = { viewModel.playback.setSemitones(now.semitones + 1) },
                enabled = now.semitones < 12,
            ) { Text("+1") }
        }
        if (now.semitones != 0) {
            TextButton(onClick = { viewModel.playback.setSemitones(0) }) { Text("Voltar ao tom original") }
        }

        val idle = state.transfer == null
        if (now.saved) {
            Button(onClick = { choosing = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Adicionar à playlist")
            }
        } else {
            state.online?.let { video ->
                Button(
                    onClick = { viewModel.saveOriginal(video) },
                    enabled = idle,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Salvar no app (${video.quality})") }
            }
        }
        OutlinedButton(onClick = viewModel::exportCurrent, enabled = idle, modifier = Modifier.fillMaxWidth()) {
            Text("Baixar para a galeria no tom ${tone(now.semitones)}")
        }
    }

    if (choosing && now != null) {
        PlaylistDialog(viewModel.playback.library, library, now.id) { choosing = false }
    }
}

/** Escolhe ou cria uma playlist. Com [videoId] nulo, apenas cria. */
@Composable
private fun PlaylistDialog(store: Library, data: LibraryData, videoId: String?, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (videoId == null) "Nova playlist" else "Adicionar à playlist") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (videoId != null) {
                    data.playlists.forEach { playlist ->
                        val added = videoId in playlist.videoIds
                        TextButton(
                            onClick = {
                                store.addToPlaylist(playlist.id, videoId)
                                onDismiss()
                            },
                            enabled = !added,
                        ) { Text(if (added) "✓ ${playlist.name}" else playlist.name) }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                OutlinedTextField(name, { name = it }, label = { Text("Nome da nova playlist") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    store.createPlaylist(name.trim(), videoId)
                    onDismiss()
                },
                enabled = name.isNotBlank(),
            ) { Text("Criar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Fechar") } },
    )
}

@Composable
private fun Menu(options: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) { Text("⋮") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (label, action) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        open = false
                        action()
                    },
                )
            }
        }
    }
}

@UnstableApi
@Composable
private fun LibraryScreen(viewModel: MainViewModel, state: UiState, library: LibraryData) {
    val playlist = library.playlists.firstOrNull { it.id == state.playlistId }
    if (playlist != null) {
        PlaylistScreen(viewModel, library, playlist)
        return
    }

    var choosingFor by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<SavedVideo?>(null) }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Playlists", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = { creating = true }) { Text("+ Nova") }
            }
        }
        itemsIndexed(library.playlists) { _, item ->
            Text(
                "${item.name} (${library.videosOf(item).size})",
                Modifier.fillMaxWidth().clickable { viewModel.openPlaylist(item.id) }.padding(16.dp),
            )
        }
        item {
            Text("Vídeos salvos", Modifier.padding(12.dp), style = MaterialTheme.typography.titleLarge)
            if (library.videos.isEmpty()) {
                Text("Abra um vídeo na busca e toque em “Salvar no app”.", Modifier.padding(horizontal = 12.dp))
            }
        }
        itemsIndexed(library.videos) { index, video ->
            VideoRow(
                title = video.title,
                detail = "${video.uploader} · tom ${tone(video.semitones)}",
                thumbnail = video.thumbnail,
                // Toca só este vídeo; para sequência, use uma playlist.
                onClick = { viewModel.playSaved(listOf(library.videos[index]), 0) },
            ) {
                Menu(
                    listOf(
                        "Adicionar à playlist" to { choosingFor = video.id },
                        "Excluir" to { deleting = video },
                    ),
                )
            }
        }
    }

    if (creating) PlaylistDialog(viewModel.playback.library, library, null) { creating = false }
    choosingFor?.let { id ->
        PlaylistDialog(viewModel.playback.library, library, id) { choosingFor = null }
    }
    deleting?.let { video ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Excluir vídeo?") },
            text = { Text(video.title) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.delete(video.id)
                    deleting = null
                }) { Text("Excluir") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Manter") } },
        )
    }
}

@UnstableApi
@Composable
private fun PlaylistScreen(viewModel: MainViewModel, library: LibraryData, playlist: Playlist) {
    val videos = library.videosOf(playlist)
    val store = viewModel.playback.library
    var deleting by remember { mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(12.dp)) {
                TextButton(onClick = { viewModel.openPlaylist(null) }) { Text("‹ Salvos") }
                Text(playlist.name, style = MaterialTheme.typography.titleLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { viewModel.playSaved(videos, 0) }, enabled = videos.isNotEmpty()) {
                        Text("Tocar tudo")
                    }
                    TextButton(onClick = { deleting = true }) { Text("Excluir playlist") }
                }
                if (videos.isEmpty()) Text("Adicione vídeos pelo menu ⋮ na aba Salvos.")
            }
        }
        itemsIndexed(videos) { index, video ->
            VideoRow(
                title = video.title,
                detail = "tom ${tone(video.semitones)}",
                thumbnail = video.thumbnail,
                onClick = { viewModel.playSaved(videos, index) },
            ) {
                Menu(
                    listOf(
                        "Mover para cima" to { store.moveUp(playlist.id, video.id) },
                        "Remover da playlist" to { store.removeFromPlaylist(playlist.id, video.id) },
                    ),
                )
            }
        }
    }

    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Excluir a playlist?") },
            text = { Text("Os vídeos continuam salvos.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    viewModel.openPlaylist(null)
                    store.deletePlaylist(playlist.id)
                }) { Text("Excluir") }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Manter") } },
        )
    }
}
