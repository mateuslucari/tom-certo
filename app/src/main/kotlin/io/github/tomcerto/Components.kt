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
    var choosingTone by remember { mutableStateOf(false) }
    Menu(
        listOf(
            "Salvar no app" to { viewModel.save(result.videoId, result.title, result.thumbnail) },
            "Baixar para a galeria" to { choosingTone = true },
            "Adicionar à playlist" to { choosingPlaylist = true },
        ),
    )
    if (choosingPlaylist) {
        PlaylistDialog(viewModel, result.videoId, result.title, result.thumbnail) { choosingPlaylist = false }
    }
    if (choosingTone) {
        ToneDialog(
            onDismiss = { choosingTone = false },
            onConfirm = { viewModel.export(result.videoId, result.title, result.thumbnail, it) },
        )
    }
}

/**
 * Escolhe ou cria uma playlist. Vídeos ainda não salvos entram na fila de download antes.
 * Com [videoId] nulo, apenas cria.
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
                                viewModel.save(videoId, title, thumbnail, playlist.id)
                                onDismiss()
                            },
                            enabled = !added,
                        ) { Text(if (added) "✓ ${playlist.name}" else playlist.name) }
                    }
                    if (data.video(videoId) == null) {
                        Text(
                            "O vídeo será salvo no app para entrar na playlist.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
                OutlinedTextField(name, { name = it }, label = { Text("Nome da nova playlist") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val id = viewModel.library.createPlaylist(name.trim())
                    if (videoId != null) viewModel.save(videoId, title, thumbnail, id)
                    onDismiss()
                },
                enabled = name.isNotBlank(),
            ) { Text("Criar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Fechar") } },
    )
}

@Composable
fun ToneDialog(onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    var semitones by remember { mutableIntStateOf(0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Baixar em qual tom?") },
        text = {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                ToneStepper(semitones) { semitones = it }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(semitones)
                onDismiss()
            }) { Text("Baixar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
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
