package io.github.tomcerto

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.delay

@UnstableApi
@Composable
fun App(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val now by viewModel.playback.now.collectAsStateWithLifecycle()
    val tasks by viewModel.downloads.tasks.collectAsStateWithLifecycle()
    // Ficam aqui para a posição não se perder ao abrir o player.
    val resultsList = remember(state.searchId) { LazyListState() }
    val suggestionsGrid = remember { LazyGridState() }
    val snackbar = remember { SnackbarHostState() }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(tasks.isNotEmpty()) {
        // A notificação mostra o andamento com o app fechado.
        if (tasks.isNotEmpty() && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(message, duration = SnackbarDuration.Short)
        viewModel.clearMessage()
    }

    val fullscreen = state.fullscreen && state.playerOpen
    BackHandler(!state.playerOpen && state.tab == 0 && state.searched) { viewModel.clearSearch() }
    BackHandler(!state.playerOpen && state.tab != 0) { viewModel.selectTab(0) }
    BackHandler(!state.playerOpen && state.playlistId != null) { viewModel.openPlaylist(null) }
    BackHandler(state.playerOpen) { viewModel.showPlayer(false) }
    BackHandler(fullscreen) { viewModel.setFullscreen(false) }

    if (fullscreen) {
        FullscreenPlayer(viewModel, now)
        return
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            bottomBar = {
                Column {
                    val current = now
                    if (current != null) MiniPlayer(viewModel, current)
                    NavigationBar {
                        NavigationBarItem(
                            selected = state.tab == 0,
                            onClick = { if (state.tab == 0) viewModel.clearSearch() else viewModel.selectTab(0) },
                            icon = { Icon(Icons.Filled.Home, contentDescription = null) },
                            label = { Text("Início") },
                        )
                        NavigationBarItem(
                            selected = state.tab == 1,
                            onClick = { viewModel.selectTab(1) },
                            icon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null) },
                            label = { Text("Salvos") },
                        )
                        NavigationBarItem(
                            selected = state.tab == 2,
                            onClick = { viewModel.selectTab(2) },
                            icon = {
                                val active = tasks.count { it.active }
                                BadgedBox(badge = { if (active > 0) Badge { Text("$active") } }) {
                                    Icon(painterResource(R.drawable.ic_download), contentDescription = null)
                                }
                            },
                            label = { Text("Downloads") },
                        )
                    }
                }
            },
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                when (state.tab) {
                    0 -> HomeScreen(viewModel, state, resultsList, suggestionsGrid)
                    1 -> LibraryScreen(viewModel, state)
                    else -> DownloadsScreen(viewModel, tasks)
                }
            }
        }

        AnimatedVisibility(
            visible = state.playerOpen,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            PlayerScreen(viewModel, state, now)
        }

        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 88.dp))
    }
}

@UnstableApi
@Composable
private fun MiniPlayer(viewModel: MainViewModel, now: NowPlaying) {
    val player = viewModel.playback.player
    var playing by remember { mutableStateOf(player.isPlaying) }
    var progress by remember { mutableFloatStateOf(0f) }
    DisposableEffect(player) {
        playing = player.isPlaying
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(player) {
        while (true) {
            val total = player.duration
            progress = if (total > 0) (player.currentPosition.toFloat() / total).coerceIn(0f, 1f) else 0f
            delay(500)
        }
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column {
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(2.dp))
            Row(
                Modifier.clickable { viewModel.showPlayer(true) }.padding(start = 8.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Thumbnail(now.thumbnail, Modifier.size(width = 80.dp, height = 45.dp).clip(RoundedCornerShape(6.dp)))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Text(now.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (now.semitones == 0) now.uploader else "Tom ${tone(now.semitones)} · ${now.uploader}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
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
}
