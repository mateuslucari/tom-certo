package io.github.tomcerto

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
    var downloading by remember { mutableStateOf<SavedVideo?>(null) }
    var showFolder by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
    Row(Modifier.padding(start = 16.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = !showFolder, onClick = { showFolder = false }, label = { Text("No app") })
        FilterChip(selected = showFolder, onClick = { showFolder = true }, label = { Text("Pasta do celular") })
    }
    if (showFolder) FolderList(viewModel, library) else LazyColumn(Modifier.fillMaxSize()) {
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
            Text("Salvos", Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
            if (library.videos.isNotEmpty()) PlayButtons(viewModel, library.videos.map(viewModel::track))
            if (library.videos.isEmpty()) {
                Text("Use o menu ⋮ de um vídeo e toque em “Salvar no app”.", Modifier.padding(horizontal = 16.dp))
            }
        }
        items(library.videos, key = { it.id }) { video ->
            VideoRow(
                title = video.title,
                detail = "${if (video.audioOnly) "♪ " else ""}${video.uploader} · tom ${tone(video.semitones)}",
                thumbnail = video.thumbnail,
                // A fila é a lista inteira; o modo de reprodução decide o que vem depois.
                onClick = { viewModel.playSaved(library.videos, library.videos.indexOf(video)) },
            ) {
                Menu(
                    listOf(
                        "Adicionar à playlist" to { choosingFor = video },
                        "Baixar para o celular" to { downloading = video },
                        "Letra" to { writingFor = video },
                        "Excluir" to { deleting = video },
                    ),
                )
            }
        }
    }
    }

    downloading?.let { video ->
        DownloadDialog(video.semitones, video.audioOnly, { downloading = null }) { semitones, audioOnly ->
            viewModel.export(video.id, video.title, video.thumbnail, semitones, audioOnly)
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
                    PlayButtons(viewModel, videos.map(viewModel::track), horizontal = 0)
                }
                Row {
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
private fun PlayButtons(viewModel: MainViewModel, tracks: kotlin.collections.List<Track>, horizontal: Int = 16) {
    Row(Modifier.padding(horizontal = horizontal.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { viewModel.playAll(tracks, shuffle = false) }, enabled = tracks.isNotEmpty()) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null)
            Text("Tocar tudo")
        }
        FilledTonalButton(onClick = { viewModel.playAll(tracks, shuffle = true) }, enabled = tracks.isNotEmpty()) {
            Text("Aleatório")
        }
    }
}

/** Músicas e vídeos de uma pasta do celular, escolhida pelo seletor do Android. */
@UnstableApi
@Composable
private fun FolderList(viewModel: MainViewModel, library: LibraryData) {
    val context = LocalContext.current
    var reload by remember { mutableIntStateOf(0) }
    var filter by rememberSaveable { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            // Mantém o acesso à pasta depois que o app é fechado.
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            viewModel.library.setFolder(uri.toString())
            reload++
        }
    }
    // Nulo enquanto a pasta está sendo lida.
    val files by produceState<kotlin.collections.List<Track>?>(null, library.folder, reload) {
        value = null
        val folder = library.folder
        value = if (folder == null) emptyList() else scanFolder(context, Uri.parse(folder))
    }
    val shown = files.orEmpty().filter { it.title.contains(filter.trim(), ignoreCase = true) }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { runCatching { picker.launch(null) } }) {
                    Text(if (library.folder == null) "Selecionar pasta" else "Trocar pasta")
                }
                if (files == null) CircularProgressIndicator()
                if (library.folder != null && files?.isEmpty() == true) Text("Nenhuma música ou vídeo nesta pasta.")
                if (!files.isNullOrEmpty()) {
                    OutlinedTextField(
                        filter,
                        { filter = it },
                        placeholder = { Text("Pesquisar na pasta") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    PlayButtons(viewModel, shown, horizontal = 0)
                }
            }
        }
        itemsIndexed(shown, key = { _, track -> track.id }) { index, track ->
            Row(
                Modifier.fillMaxWidth().clickable { viewModel.playTracks(shown, index) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (track.audioOnly) "♪" else "▶", Modifier.width(32.dp), color = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    Text(track.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val semitones = library.tones[track.id] ?: 0
                    if (semitones != 0) Text("tom ${tone(semitones)}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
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
                    val kind = if (task.audioOnly) "Música" else "Vídeo"
                    val target = if (task.toGallery) "$kind no celular, tom ${tone(task.semitones)}" else "$kind no app"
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
