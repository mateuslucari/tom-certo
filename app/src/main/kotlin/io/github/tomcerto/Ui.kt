package io.github.tomcerto

import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView

@UnstableApi
@Composable
fun App(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val library by viewModel.playback.library.data.collectAsStateWithLifecycle()
    val now by viewModel.playback.now.collectAsStateWithLifecycle()
    // Fica aqui para a posição da busca não se perder ao abrir o player.
    val searchList = remember(state.searchId) { LazyListState() }

    val fullscreen = state.fullscreen && state.playerOpen
    BackHandler(state.playerOpen) { viewModel.showPlayer(false) }
    BackHandler(!state.playerOpen && state.playlistId != null) { viewModel.openPlaylist(null) }
    BackHandler(fullscreen) { viewModel.setFullscreen(false) }

    if (fullscreen) {
        FullscreenPlayer(viewModel, now)
        return
    }

    Scaffold(
        bottomBar = {
            Column {
                state.transfer?.let { TransferBar(it, viewModel::cancelTransfer) }
                state.message?.let { message ->
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
                        Text(message, Modifier.fillMaxWidth().clickable { viewModel.clearMessage() }.padding(12.dp))
                    }
                }
                val current = now
                if (current != null && !state.playerOpen) MiniPlayer(viewModel, current)
                NavigationBar {
                    NavigationBarItem(
                        selected = state.tab == 0,
                        onClick = { viewModel.selectTab(0); viewModel.showPlayer(false) },
                        icon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        label = { Text("Buscar") },
                    )
                    NavigationBarItem(
                        selected = state.tab == 1,
                        onClick = { viewModel.selectTab(1); viewModel.showPlayer(false) },
                        icon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null) },
                        label = { Text("Salvos") },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                state.playerOpen -> PlayerScreen(viewModel, state, library, now)
                state.tab == 0 -> SearchScreen(viewModel, state, searchList)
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
    val player = viewModel.playback.player
    var playing by remember { mutableStateOf(player.isPlaying) }
    DisposableEffect(player) {
        playing = player.isPlaying
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    Surface(tonalElevation = 6.dp) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                now.title,
                Modifier.weight(1f).clickable { viewModel.showPlayer(true) }.padding(vertical = 16.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClick = { if (player.isPlaying) player.pause() else player.play() }) {
                if (playing) {
                    Icon(painterResource(R.drawable.ic_pause), contentDescription = "Pausar")
                } else {
                    Icon(Icons.Filled.PlayArrow, contentDescription = "Tocar")
                }
            }
            IconButton(onClick = viewModel::closePlayer) { Icon(Icons.Filled.Close, contentDescription = "Fechar") }
        }
    }
}

private fun duration(seconds: Long): String {
    if (seconds <= 0) return ""
    val minutes = seconds / 60
    val rest = (seconds % 60).toString().padStart(2, '0')
    return if (minutes < 60) "$minutes:$rest" else "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')}:$rest"
}

private fun tone(semitones: Int) = if (semitones > 0) "+$semitones" else "$semitones"

/** Cartão grande, usado nos resultados da busca. */
@Composable
private fun VideoCard(result: SearchResult, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Box {
            Thumbnail(result.thumbnail, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)))
            val length = duration(result.seconds)
            if (length.isNotEmpty()) {
                Text(
                    length,
                    Modifier.align(Alignment.BottomEnd).padding(8.dp)
                        .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        Text(
            result.title,
            Modifier.padding(top = 8.dp),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            result.uploader,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Linha compacta, usada em recomendações e vídeos salvos. */
@Composable
private fun VideoRow(
    title: String,
    detail: String,
    thumbnail: String?,
    onClick: () -> Unit,
    selected: Boolean = false,
    trailing: @Composable () -> Unit = {},
) {
    val background = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    Row(
        Modifier.fillMaxWidth().background(background).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumbnail(thumbnail, Modifier.size(width = 136.dp, height = 77.dp).clip(RoundedCornerShape(8.dp)))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        trailing()
    }
}

private fun detailOf(result: SearchResult) =
    listOf(result.uploader, duration(result.seconds)).filter { it.isNotEmpty() }.joinToString(" · ")

@UnstableApi
@Composable
private fun SearchScreen(viewModel: MainViewModel, state: UiState, list: LazyListState) {
    val focus = LocalFocusManager.current
    val nearEnd by remember(list) {
        derivedStateOf {
            val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= list.layoutInfo.totalItemsCount - 5
        }
    }
    LaunchedEffect(nearEnd, state.results.size) {
        if (nearEnd && state.results.isNotEmpty()) viewModel.loadMore()
    }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = state.query,
            onValueChange = viewModel::setQuery,
            placeholder = { Text("Buscar no YouTube ou colar link") },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                focus.clearFocus()
                viewModel.search()
            }),
            trailingIcon = {
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = { viewModel.setQuery("") }) {
                        Icon(Icons.Filled.Close, contentDescription = "Limpar")
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().padding(12.dp),
        )
        if (state.searching) {
            CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(24.dp))
        }
        LazyColumn(Modifier.fillMaxSize(), state = list) {
            items(state.results, key = { it.url }) { result ->
                VideoCard(result) { viewModel.open(result.url) }
            }
            if (state.nextPage != null) {
                item {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        if (state.loadingMore) {
                            CircularProgressIndicator()
                        } else {
                            TextButton(onClick = viewModel::loadMore) { Text("Carregar mais") }
                        }
                    }
                }
            }
        }
    }
}

@UnstableApi
@Composable
private fun Video(
    viewModel: MainViewModel,
    fullscreen: Boolean,
    modifier: Modifier,
    onControls: (Boolean) -> Unit = {},
) {
    val queue by viewModel.playback.queue.collectAsStateWithLifecycle()
    AndroidView(
        factory = { context ->
            PlayerView(context).apply {
                player = viewModel.playback.player
                keepScreenOn = true
                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                setFullscreenButtonClickListener { viewModel.setFullscreen(!fullscreen) }
                setFullscreenButtonState(fullscreen)
                setControllerVisibilityListener(
                    PlayerView.ControllerVisibilityListener { onControls(it == android.view.View.VISIBLE) },
                )
            }
        },
        update = {
            it.setShowPreviousButton(queue.size > 1)
            it.setShowNextButton(queue.size > 1)
        },
        onRelease = { it.player = null },
        modifier = modifier,
    )
}

@UnstableApi
@Composable
private fun FullscreenPlayer(viewModel: MainViewModel, now: NowPlaying?) {
    val activity = LocalActivity.current
    var controls by remember { mutableStateOf(false) }

    DisposableEffect(activity) {
        val window = activity?.window
        val insets = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val size = viewModel.playback.player.videoSize
        // Vídeos verticais continuam em pé.
        activity?.requestedOrientation = if (size.height > size.width) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        insets?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insets?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            insets?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Video(viewModel, true, Modifier.fillMaxSize()) { controls = it }
        if (controls && now != null) {
            Surface(
                Modifier.align(Alignment.TopCenter).padding(12.dp),
                shape = RoundedCornerShape(28.dp),
                color = Color.Black.copy(alpha = 0.7f),
                contentColor = Color.White,
            ) {
                ToneControls(viewModel, now.semitones, Modifier.padding(4.dp))
            }
        }
    }
}

@UnstableApi
@Composable
private fun ToneControls(viewModel: MainViewModel, semitones: Int, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        FilledTonalButton(
            onClick = { viewModel.playback.setSemitones(semitones - 1) },
            enabled = semitones > -12,
        ) { Text("−1") }
        // Tocar no valor volta ao tom original.
        Text(
            "Tom ${tone(semitones)}",
            Modifier.clickable { viewModel.playback.setSemitones(0) }.padding(horizontal = 20.dp, vertical = 8.dp),
            style = MaterialTheme.typography.titleLarge,
        )
        FilledTonalButton(
            onClick = { viewModel.playback.setSemitones(semitones + 1) },
            enabled = semitones < 12,
        ) { Text("+1") }
    }
}

@UnstableApi
@Composable
private fun PlayerScreen(viewModel: MainViewModel, state: UiState, library: LibraryData, now: NowPlaying?) {
    val error by viewModel.playback.error.collectAsStateWithLifecycle()
    val queue by viewModel.playback.queue.collectAsStateWithLifecycle()
    var choosing by remember { mutableStateOf(false) }
    val related = state.online?.related.orEmpty()

    Column(Modifier.fillMaxSize()) {
        IconButton(onClick = { viewModel.showPlayer(false) }) {
            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Minimizar")
        }
        // O vídeo fica fixo no topo enquanto o restante rola.
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black), contentAlignment = Alignment.Center) {
            if (now != null) Video(viewModel, false, Modifier.fillMaxSize())
            if (state.opening != null) CircularProgressIndicator()
        }
        LazyColumn(Modifier.fillMaxSize()) {
            state.opening?.let { text ->
                item {
                    Column(Modifier.padding(16.dp)) {
                        Text(text)
                        TextButton(onClick = viewModel::closePlayer) { Text("Cancelar") }
                    }
                }
            }
            if (now != null) {
                item {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(now.title, style = MaterialTheme.typography.titleLarge)
                        state.online?.takeIf { it.id == now.id }?.let {
                            Text(it.uploader, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        error?.let { Text(it.message, color = MaterialTheme.colorScheme.error) }
                        Card(Modifier.fillMaxWidth()) {
                            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                                ToneControls(viewModel, now.semitones)
                            }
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
                        OutlinedButton(
                            onClick = viewModel::exportCurrent,
                            enabled = idle,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Baixar para a galeria no tom ${tone(now.semitones)}") }
                    }
                    HorizontalDivider()
                }
            }
            if (queue.size > 1) {
                item { Text("Nesta fila", Modifier.padding(12.dp), style = MaterialTheme.typography.titleMedium) }
                itemsIndexed(queue) { index, video ->
                    VideoRow(
                        title = video.title,
                        detail = video.uploader,
                        thumbnail = video.thumbnail,
                        selected = video.id == now?.id,
                        onClick = { viewModel.playback.playAt(index) },
                    )
                }
            }
            if (related.isNotEmpty()) {
                item { Text("Recomendados", Modifier.padding(12.dp), style = MaterialTheme.typography.titleMedium) }
                items(related) { result ->
                    VideoRow(
                        title = result.title,
                        detail = detailOf(result),
                        thumbnail = result.thumbnail,
                        onClick = { viewModel.open(result.url) },
                    )
                }
            }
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
private fun Menu(options: kotlin.collections.List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Mais opções") }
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
            Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                Row(
                    Modifier.clickable { viewModel.openPlaylist(item.id) }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.AutoMirrored.Filled.List, contentDescription = null)
                    Spacer(Modifier.width(12.dp))
                    Text(item.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text("${library.videosOf(item).size}")
                }
            }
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
                TextButton(onClick = { viewModel.openPlaylist(null) }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Salvos")
                }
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
