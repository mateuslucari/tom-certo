package io.github.tomcerto

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView

@UnstableApi
class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Mantém a tela ligada durante o ensaio e a exportação.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) { Screen(viewModel) }
            }
        }
        if (savedInstanceState == null) handleShare(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) viewModel.player.pause()
    }

    private fun handleShare(intent: Intent) {
        if (intent.action == Intent.ACTION_SEND) {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let { viewModel.load(it) }
        }
    }
}

@UnstableApi
@Composable
private fun Screen(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Column(
        Modifier
            .safeDrawingPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        OutlinedTextField(
            value = state.link,
            onValueChange = viewModel::setLink,
            label = { Text("Link do YouTube") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = { viewModel.load() },
            enabled = !state.loading && state.exportStep == null && state.link.isNotBlank(),
        ) { Text("Abrir") }

        if (state.loading) CircularProgressIndicator()

        state.video?.let { video ->
            AndroidView(
                factory = { context -> PlayerView(context).apply { player = viewModel.player } },
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
            )
            Text(video.title, style = MaterialTheme.typography.titleMedium)

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val idle = state.exportStep == null
                FilledTonalButton(
                    onClick = { viewModel.setSemitones(state.semitones - 1) },
                    enabled = idle && state.semitones > -12,
                ) { Text("−1") }
                Text(
                    if (state.semitones > 0) "Tom +${state.semitones}" else "Tom ${state.semitones}",
                    style = MaterialTheme.typography.headlineMedium,
                )
                FilledTonalButton(
                    onClick = { viewModel.setSemitones(state.semitones + 1) },
                    enabled = idle && state.semitones < 12,
                ) { Text("+1") }
            }
            if (state.semitones != 0 && state.exportStep == null) {
                TextButton(onClick = { viewModel.setSemitones(0) }) { Text("Voltar ao tom original") }
            }

            val step = state.exportStep
            if (step == null) {
                Button(onClick = viewModel::download, modifier = Modifier.fillMaxWidth()) {
                    Text("Baixar vídeo (${video.quality})")
                }
            } else {
                Text("$step… ${(state.exportProgress * 100).toInt()}%")
                LinearProgressIndicator(progress = { state.exportProgress }, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = viewModel::cancelDownload) { Text("Cancelar") }
            }
        }

        state.message?.let { Text(it) }
    }
}
