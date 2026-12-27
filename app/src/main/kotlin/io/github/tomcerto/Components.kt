package io.github.tomcerto

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

fun duration(seconds: Long): String {
    if (seconds <= 0) return ""
    val minutes = seconds / 60
    val rest = (seconds % 60).toString().padStart(2, '0')
    return if (minutes < 60) "$minutes:$rest" else "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')}:$rest"
}

fun tone(semitones: Int) = if (semitones > 0) "+$semitones" else "$semitones"

fun detailOf(result: SearchResult) =
    listOf(result.uploader, duration(result.seconds)).filter { it.isNotEmpty() }.joinToString(" · ")

/** Miniatura 16:9 com a duração no canto. */
@Composable
fun Cover(url: String?, seconds: Long, modifier: Modifier, corner: Int = 12) {
    Box(modifier.aspectRatio(16f / 9f).clip(RoundedCornerShape(corner.dp))) {
        Thumbnail(url, Modifier.fillMaxSize())
        val length = duration(seconds)
        if (length.isNotEmpty()) {
            Text(
                length,
                Modifier.align(Alignment.BottomEnd).padding(6.dp)
                    .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

/** Cartão de vídeo; serve para a lista de uma coluna e para a grade. */
@Composable
fun VideoCard(result: SearchResult, compact: Boolean, onClick: () -> Unit, menu: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(if (compact) 6.dp else 12.dp)) {
        Cover(result.thumbnail, result.seconds, Modifier.fillMaxWidth())
        Row(Modifier.padding(top = 8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(
                    result.title,
                    style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    result.uploader,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            menu()
        }
    }
}

/** Linha compacta: miniatura à esquerda, texto e menu. */
@Composable
fun VideoRow(
    title: String,
    detail: String,
    thumbnail: String?,
    seconds: Long = 0,
    selected: Boolean = false,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    val background = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    Row(
        Modifier.fillMaxWidth().background(background).clickable(onClick = onClick)
            .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(thumbnail, seconds, Modifier.width(144.dp), corner = 8)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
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

/** Botão de três pontinhos. */
@Composable
fun Menu(options: kotlin.collections.List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Filled.MoreVert, contentDescription = "Mais opções")
        }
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

/** Menu de um vídeo da internet: salvar, baixar e adicionar à playlist. */
@Composable
fun ResultMenu(viewModel: MainViewModel, result: SearchResult) {
    var choosingPlaylist by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    Menu(
        listOf(
            "Salvar vídeo no app" to { viewModel.save(result.videoId, result.title, result.thumbnail) },
            "Salvar só a música no app" to {
                viewModel.save(result.videoId, result.title, result.thumbnail, audioOnly = true)
            },
            "Baixar para o celular" to { downloading = true },
            "Adicionar à playlist" to { choosingPlaylist = true },
        ),
    )
    if (choosingPlaylist) {
        PlaylistDialog(viewModel, result.videoId, result.title, result.thumbnail) { choosingPlaylist = false }
    }
    if (downloading) {
        DownloadDialog(onDismiss = { downloading = false }) { semitones, audioOnly ->
            viewModel.export(result.videoId, result.title, result.thumbnail, semitones, audioOnly)
        }
    }
}

/**
 * Marca e desmarca várias playlists sem fechar; também cria novas.
 * Vídeos ainda não salvos entram na fila de download. Com [videoId] nulo, apenas cria.
 */
@Composable
fun PlaylistDialog(
    viewModel: MainViewModel,
    videoId: String?,
    title: String,
    thumbnail: String?,
    onDismiss: () -> Unit,
) {
    val data by viewModel.library.data.collectAsState()
    val tasks by viewModel.downloads.tasks.collectAsState()
    var name by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("") }
    var audioOnly by remember { mutableStateOf(false) }
    val saved = videoId != null && data.video(videoId) != null
    val pending = tasks.firstOrNull { it.active && !it.toGallery && it.videoId == videoId }

    fun toggle(playlistId: String, checked: Boolean) {
        val id = videoId ?: return
        if (checked) {
            viewModel.save(id, title, thumbnail, audioOnly, playlistId)
        } else if (saved) {
            viewModel.library.removeFromPlaylist(playlistId, id)
        } else {
            viewModel.downloads.unqueuePlaylist(id, playlistId)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (videoId == null) "Nova playlist" else "Adicionar às playlists") },
        text = {
            Column {
                if (videoId != null) {
                    if (!saved && pending == null) {
                        Text("Salvar no app como:", style = MaterialTheme.typography.bodySmall)
                        FormatChips(audioOnly) { audioOnly = it }
                    }
                    if (data.playlists.isNotEmpty()) {
                        OutlinedTextField(
                            filter,
                            { filter = it },
                            placeholder = { Text("Pesquisar playlist") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Column(Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
                        data.playlists.filter { it.name.contains(filter.trim(), ignoreCase = true) }.forEach { playlist ->
                            val checked = if (saved) {
                                videoId in playlist.videoIds
                            } else {
                                playlist.id in pending?.playlistIds.orEmpty()
                            }
                            Row(
                                Modifier.fillMaxWidth().clickable { toggle(playlist.id, !checked) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked, onCheckedChange = { toggle(playlist.id, it) })
                                Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                OutlinedTextField(
                    name,
                    { name = it },
                    label = { Text("Nome da nova playlist") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                TextButton(
                    onClick = {
                        val id = viewModel.library.createPlaylist(name.trim())
                        name = ""
                        filter = ""
                        if (videoId == null) onDismiss() else toggle(id, true)
                    },
                    enabled = name.isNotBlank(),
                ) { Text("Criar playlist") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Concluir") } },
    )
}

@Composable
private fun FormatChips(audioOnly: Boolean, onChange: (Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = !audioOnly, onClick = { onChange(false) }, label = { Text("Vídeo") })
        FilterChip(selected = audioOnly, onClick = { onChange(true) }, label = { Text("Só a música") })
    }
}

/** Escolhe formato e tom antes de gravar na memória do celular. */
@Composable
fun DownloadDialog(
    initialTone: Int = 0,
    audioSource: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (Int, Boolean) -> Unit,
) {
    var semitones by remember { mutableIntStateOf(initialTone) }
    var audioOnly by remember { mutableStateOf(audioSource) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Baixar para o celular") },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!audioSource) FormatChips(audioOnly) { audioOnly = it }
                ToneStepper(semitones, Modifier.align(Alignment.CenterHorizontally)) { semitones = it }
                Text(
                    if (audioOnly) "Vai para a pasta Music/TomCerto (M4A)." else "Vai para a pasta Movies/TomCerto (MP4).",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(semitones, audioOnly)
                onDismiss()
            }) { Text("Baixar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Escolhe entre sequência, aleatório e repetição. */
@Composable
fun ModeChip(mode: PlayMode, onChange: (PlayMode) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        AssistChip(onClick = { open = true }, label = { Text("${mode.label} ▾") }, shape = RoundedCornerShape(20.dp))
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            PlayMode.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(if (option == mode) "✓ ${option.label}" else option.label) },
                    onClick = {
                        open = false
                        onChange(option)
                    },
                )
            }
        }
    }
}

/** Tocar no valor volta ao tom original. */
@Composable
fun ToneStepper(semitones: Int, modifier: Modifier = Modifier, onChange: (Int) -> Unit) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        FilledTonalButton(onClick = { onChange(semitones - 1) }, enabled = semitones > -12) { Text("−1") }
        Text(
            if (semitones == 0) "Original" else "Tom ${tone(semitones)}",
            Modifier.widthIn(min = 112.dp).clickable { onChange(0) }.padding(horizontal = 12.dp, vertical = 8.dp),
            style = MaterialTheme.typography.titleMedium,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        FilledTonalButton(onClick = { onChange(semitones + 1) }, enabled = semitones < 12) { Text("+1") }
    }
}

/** Editor em tela cheia para letra ou descrição. */
@Composable
fun TextEditor(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.systemBarsPadding().imePadding().padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss) { Text("Cancelar") }
                    Text(
                        title,
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    Button(onClick = {
                        onSave(text)
                        onDismiss()
                    }) { Text("Salvar") }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = { Text("Digite ou cole o texto aqui") },
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(top = 12.dp),
                )
            }
        }
    }
}
