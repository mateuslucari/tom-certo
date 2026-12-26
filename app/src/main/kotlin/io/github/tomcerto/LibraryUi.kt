package io.github.tomcerto

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi

@UnstableApi
@Composable
fun LibraryScreen(viewModel: MainViewModel, state: UiState) {
    val library by viewModel.library.data.collectAsStateWithLifecycle()
    val playlist = library.playlists.firstOrNull { it.id == state.playlistId }
    if (playlist != null) {
        PlaylistScreen(viewModel, library, playlist)
        return
    }

    var choosingFor by remember { mutableStateOf<SavedVideo?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<SavedVideo?>(null) }
    var writingFor by remember { mutableStateOf<SavedVideo?>(null) }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Playlists", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = { creating = true }) { Text("+ Nova") }
            }
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
            ) {
                items(library.playlists, key = { it.id }) { item ->
                    val videos = library.videosOf(item)
                    Column(Modifier.width(160.dp).clickable { viewModel.openPlaylist(item.id) }) {
                        Cover(videos.firstOrNull()?.thumbnail, 0, Modifier.fillMaxWidth())
                        Text(
                            item.name,
                            Modifier.padding(top = 6.dp),
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (videos.size == 1) "1 vídeo" else "${videos.size} vídeos",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        item {
            Text("Vídeos salvos", Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
            if (library.videos.isEmpty()) {
                Text("Use o menu ⋮ de um vídeo e toque em “Salvar no app”.", Modifier.padding(horizontal = 16.dp))
            }
        }
        items(library.videos, key = { it.id }) { video ->
            VideoRow(
                title = video.title,
                detail = "${video.uploader} · tom ${tone(video.semitones)}",
                thumbnail = video.thumbnail,
                // Toca só este vídeo; para sequência, use uma playlist.
                onClick = { viewModel.playSaved(listOf(video), 0) },
            ) {
                Menu(
                    listOf(
                        "Adicionar à playlist" to { choosingFor = video },
                        "Baixar para a galeria (tom ${tone(video.semitones)})" to {
                            viewModel.export(video.id, video.title, video.thumbnail, video.semitones)
                        },
                        "Letra" to { writingFor = video },
                        "Excluir" to { deleting = video },
                    ),
                )
            }
        }
    }

    if (creating) PlaylistDialog(viewModel, null, "", null) { creating = false }
    choosingFor?.let { video ->
        PlaylistDialog(viewModel, video.id, video.title, video.thumbnail) { choosingFor = null }
    }
    writingFor?.let { video ->
        TextEditor("Letra", library.lyrics[video.id].orEmpty(), { writingFor = null }) {
            viewModel.library.setLyrics(video.id, it)
        }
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
    val store = viewModel.library
    var deleting by remember { mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(onClick = { viewModel.openPlaylist(null) }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
                }
                Cover(videos.firstOrNull()?.thumbnail, 0, Modifier.fillMaxWidth(), corner = 16)
                Text(playlist.name, style = MaterialTheme.typography.headlineSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { viewModel.playSaved(videos, 0) }, enabled = videos.isNotEmpty()) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                        Text("Tocar tudo")
                    }
                    TextButton(onClick = { deleting = true }) { Text("Excluir playlist") }
                }
                if (videos.isEmpty()) Text("Adicione vídeos pelo menu ⋮.")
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

@UnstableApi
@Composable
fun DownloadsScreen(viewModel: MainViewModel, tasks: kotlin.collections.List<DownloadTask>) {
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Downloads", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                if (tasks.any { !it.active }) {
                    TextButton(onClick = { viewModel.downloads.clearFinished() }) { Text("Limpar concluídos") }
                }
            }
            if (tasks.isEmpty()) Text("Nada na fila.", Modifier.padding(16.dp))
        }
        items(tasks, key = { it.id }) { task ->
            Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(task.thumbnail, 0, Modifier.width(112.dp), corner = 8)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(task.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val target = if (task.toGallery) "Galeria, tom ${tone(task.semitones)}" else "Salvar no app"
                    Text(
                        "$target · ${task.step}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (task.status == Status.FAILED) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    if (task.status == Status.RUNNING) {
                        LinearProgressIndicator(
                            progress = { task.progress },
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(4.dp),
                        )
                    }
                }
                if (task.status == Status.FAILED) {
                    IconButton(onClick = { viewModel.downloads.retry(task.id) }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Tentar de novo")
                    }
                }
                IconButton(onClick = { viewModel.downloads.remove(task.id) }) {
                    Icon(Icons.Filled.Close, contentDescription = "Remover")
                }
            }
        }
    }
}
