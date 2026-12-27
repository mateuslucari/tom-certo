package io.github.tomcerto

import android.content.pm.ActivityInfo
import android.view.LayoutInflater
import android.view.View
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import kotlin.math.abs

/**
 * Arrasto vertical iniciado nos primeiros [height] pixels. Observa o toque antes do player,
 * que continua recebendo os toques simples.
 */
private fun Modifier.verticalSwipe(
    height: () -> Float,
    onDrag: (Float) -> Unit,
    onRelease: (Float) -> Unit,
) = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (down.position.y > height()) return@awaitEachGesture
        var dragging = false
        var distance = 0f
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                if (dragging) change.consume()
                break
            }
            val moved = change.position - down.position
            if (!dragging && abs(moved.y) > viewConfiguration.touchSlop && abs(moved.y) > abs(moved.x) * 1.5f) {
                dragging = true
            }
            if (dragging) {
                distance = moved.y
                change.consume()
                onDrag(distance)
            }
        }
        if (dragging) onRelease(distance)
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
    val now by viewModel.playback.now.collectAsStateWithLifecycle()
    val audioOnly = now?.audioOnly == true
    AndroidView(
        factory = { context ->
            (LayoutInflater.from(context).inflate(R.layout.player_view, null) as PlayerView).apply {
                player = viewModel.playback.player
                keepScreenOn = true
                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                // O ícone é definido antes do aviso: na ordem contrária, o próprio ajuste
                // dispara o aviso e a tela cheia fecha assim que abre.
                setFullscreenButtonState(fullscreen)
                setFullscreenButtonClickListener { viewModel.setFullscreen(it) }
                setControllerVisibilityListener(
                    PlayerView.ControllerVisibilityListener { onControls(it == View.VISIBLE) },
                )
            }
        },
        update = {
            it.setShowPreviousButton(queue.size > 1)
            it.setShowNextButton(queue.size > 1)
            // Sem imagem, deixa a capa desenhada atrás aparecer.
            it.setShutterBackgroundColor(if (audioOnly) 0 else android.graphics.Color.BLACK)
        },
        onRelease = { it.player = null },
        modifier = modifier,
    )
}

/** Capa mostrada quando há só a música. */
@Composable
private fun Artwork(thumbnail: String?, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        if (thumbnail == null) {
            Text("♪", color = Color.White, style = MaterialTheme.typography.displayLarge)
        } else {
            Thumbnail(thumbnail, Modifier.fillMaxSize())
        }
    }
}

@UnstableApi
@Composable
fun FullscreenPlayer(viewModel: MainViewModel, now: NowPlaying?) {
    val activity = LocalActivity.current
    var controls by remember { mutableStateOf(false) }
    val threshold = with(LocalDensity.current) { 80.dp.toPx() }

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

    Box(
        Modifier.fillMaxSize().background(Color.Black).verticalSwipe(
            height = { Float.MAX_VALUE },
            onDrag = {},
            onRelease = { if (it > threshold) viewModel.setFullscreen(false) },
        ),
    ) {
        if (now?.audioOnly == true) Artwork(now.thumbnail, Modifier.fillMaxSize())
        Video(viewModel, true, Modifier.fillMaxSize()) { controls = it }
        if (controls && now != null) {
            Surface(
                Modifier.align(Alignment.TopCenter).padding(12.dp),
                shape = RoundedCornerShape(28.dp),
                color = Color.Black.copy(alpha = 0.7f),
                contentColor = Color.White,
            ) {
                ToneStepper(now.semitones, Modifier.padding(4.dp)) { viewModel.playback.setSemitones(it) }
            }
        }
    }
}

@UnstableApi
@Composable
fun PlayerScreen(viewModel: MainViewModel, state: UiState, now: NowPlaying?) {
    val error by viewModel.playback.error.collectAsStateWithLifecycle()
    val queue by viewModel.playback.queue.collectAsStateWithLifecycle()
    val library by viewModel.library.data.collectAsStateWithLifecycle()
    val history by viewModel.history.data.collectAsStateWithLifecycle()
    var controls by remember { mutableStateOf(false) }
    var drag by remember { mutableFloatStateOf(0f) }

    val density = LocalDensity.current
    val top = WindowInsets.statusBars.getTop(density)
    val width = LocalConfiguration.current.screenWidthDp
    // O detector de gesto é criado uma vez só: precisa ler sempre os valores atuais.
    val videoBottom by rememberUpdatedState(top + with(density) { (width * 9 / 16).dp.toPx() })
    val playing by rememberUpdatedState(now != null)
    val threshold = with(density) { 80.dp.toPx() }

    Box(
        Modifier.fillMaxSize().verticalSwipe(
            height = { videoBottom },
            // Para baixo a tela acompanha o dedo; para cima abre em tela cheia ao soltar.
            onDrag = { drag = it.coerceAtLeast(0f) },
            onRelease = {
                drag = 0f
                if (it > threshold) viewModel.showPlayer(false)
                if (it < -threshold / 2 && playing) viewModel.setFullscreen(true)
            },
        ),
    ) {
        Surface(Modifier.fillMaxSize().graphicsLayer { translationY = drag }) {
            Column {
                // O vídeo fica fixo no topo enquanto o restante rola.
                Box(Modifier.fillMaxWidth().background(Color.Black).statusBarsPadding()) {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f), contentAlignment = Alignment.Center) {
                        if (now?.audioOnly == true) Artwork(now.thumbnail, Modifier.fillMaxSize())
                        if (now != null) Video(viewModel, false, Modifier.fillMaxSize()) { controls = it }
                        if (state.opening != null) CircularProgressIndicator()
                        if (controls || now == null) {
                            IconButton(
                                onClick = { viewModel.showPlayer(false) },
                                modifier = Modifier.align(Alignment.TopStart),
                            ) {
                                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Minimizar", tint = Color.White)
                            }
                        }
                    }
                }
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = WindowInsets.navigationBars.asPaddingValues(),
                ) {
                    state.opening?.let { text ->
                        item {
                            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(text, Modifier.weight(1f))
                                TextButton(onClick = viewModel::closePlayer) { Text("Cancelar") }
                            }
                        }
                    }
                    if (now != null) {
                        item(key = "details-${now.id}") {
                            val online = state.online?.takeIf { it.id == now.id }
                            val original = online?.description
                                ?: library.video(now.id)?.description?.ifEmpty { null }
                                ?: history.watched(now.id)?.description
                            Details(viewModel, now, library, original.orEmpty(), error?.message)
                        }
                    }
                    if (queue.size > 1) {
                        item { SectionTitle("Nesta fila") }
                        itemsIndexed(queue) { index, video ->
                            VideoRow(
                                title = video.title,
                                detail = video.artist,
                                thumbnail = video.thumbnail,
                                selected = video.id == now?.id,
                                onClick = { viewModel.playback.playAt(index) },
                            )
                        }
                    }
                    val related = now?.let { current ->
                        state.online?.takeIf { it.id == current.id }?.related ?: history.watched(current.id)?.related
                    }.orEmpty()
                    if (related.isNotEmpty()) {
                        item { SectionTitle("Recomendados") }
                        items(related) { result ->
                            VideoRow(
                                title = result.title,
                                detail = result.uploader,
                                thumbnail = result.thumbnail,
                                seconds = result.seconds,
                                onClick = { viewModel.open(result.url) },
                            ) { ResultMenu(viewModel, result) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
        style = MaterialTheme.typography.titleMedium,
    )
}

/** Título, ações, tom, descrição e letra do vídeo atual. */
@UnstableApi
@Composable
private fun Details(
    viewModel: MainViewModel,
    now: NowPlaying,
    library: LibraryData,
    original: String,
    error: String?,
) {
    var expanded by remember { mutableStateOf(false) }
    var lyricsOpen by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    var editingLyrics by remember { mutableStateOf(false) }
    var editingDescription by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val mode by viewModel.playback.mode.collectAsStateWithLifecycle()
    val written = library.descriptions[now.id]
    val description = written ?: original
    val lyrics = library.lyrics[now.id]

    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.fillMaxWidth().clickable { expanded = !expanded }) {
            Text(
                now.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = if (expanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOf(now.uploader, if (expanded) "mostrar menos" else "ver descrição")
                    .filter { it.isNotEmpty() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (expanded) {
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    SelectionContainer {
                        Text(description.ifEmpty { "Sem descrição." }, style = MaterialTheme.typography.bodySmall)
                    }
                    if (original.isEmpty() || written != null) {
                        TextButton(onClick = { editingDescription = true }) {
                            Text(if (written == null) "Adicionar descrição" else "Editar descrição")
                        }
                    }
                }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModeChip(mode) { viewModel.playback.setMode(it) }
            if (!now.device) {
                Box {
                    Action(if (now.saved) R.drawable.ic_saved else R.drawable.ic_save, if (now.saved) "Salvo" else "Salvar") {
                        if (!now.saved) saving = true
                    }
                    DropdownMenu(expanded = saving, onDismissRequest = { saving = false }) {
                        listOf("Vídeo" to false, "Só a música" to true).forEach { (label, audioOnly) ->
                            DropdownMenuItem(
                                text = { Text(label) },
                                onClick = {
                                    saving = false
                                    viewModel.save(now.id, now.title, now.thumbnail, audioOnly)
                                },
                            )
                        }
                    }
                }
            }
            Action(R.drawable.ic_download, "Baixar") { downloading = true }
            if (!now.device) Action(R.drawable.ic_playlist_add, "Playlist") { choosing = true }
            Action(R.drawable.ic_lyrics, if (lyrics == null) "Adicionar letra" else "Editar letra") {
                editingLyrics = true
            }
        }

        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                ToneStepper(now.semitones) { viewModel.playback.setSemitones(it) }
            }
        }

        if (lyrics != null) {
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(Modifier.fillMaxWidth().clickable { lyricsOpen = !lyricsOpen }.padding(16.dp)) {
                    Text("Letra", style = MaterialTheme.typography.titleMedium)
                    Text(
                        lyrics,
                        Modifier.padding(top = 8.dp),
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = if (lyricsOpen) Int.MAX_VALUE else 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (lyricsOpen) "Recolher" else "Ver letra completa",
                        Modifier.padding(top = 8.dp),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }

    if (downloading) {
        DownloadDialog(now.semitones, now.audioOnly, { downloading = false }) { semitones, audioOnly ->
            val source = if (now.device) now.id else null
            viewModel.export(now.id, now.title, now.thumbnail, semitones, audioOnly, source)
        }
    }
    if (choosing) {
        PlaylistDialog(viewModel, now.id, now.title, now.thumbnail) { choosing = false }
    }
    if (editingLyrics) {
        TextEditor("Letra", lyrics.orEmpty(), { editingLyrics = false }) { viewModel.library.setLyrics(now.id, it) }
    }
    if (editingDescription) {
        TextEditor("Descrição", written.orEmpty(), { editingDescription = false }) {
            viewModel.library.setDescription(now.id, it)
        }
    }
}

@Composable
private fun Action(icon: Int, label: String, onClick: () -> Unit) {
    AssistChip(
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = { Icon(painterResource(icon), contentDescription = null, Modifier.size(18.dp)) },
        shape = RoundedCornerShape(20.dp),
    )
}
