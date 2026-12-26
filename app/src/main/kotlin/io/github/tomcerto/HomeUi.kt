package io.github.tomcerto

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi

@UnstableApi
@Composable
fun HomeScreen(viewModel: MainViewModel, state: UiState, resultsList: LazyListState, grid: LazyGridState) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(32.dp).background(BrandGradient, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) { Text("♪", color = Color.White, style = MaterialTheme.typography.titleLarge) }
            Spacer(Modifier.width(10.dp))
            Text("Tom Certo", style = MaterialTheme.typography.titleLarge)
        }
        SearchField(viewModel, state)
        if (state.searched) {
            Results(viewModel, state, resultsList)
        } else {
            Suggestions(viewModel, grid)
        }
    }
}

@UnstableApi
@Composable
private fun SearchField(viewModel: MainViewModel, state: UiState) {
    val focus = LocalFocusManager.current
    TextField(
        value = state.query,
        onValueChange = viewModel::setQuery,
        placeholder = { Text("Buscar no YouTube ou colar link") },
        singleLine = true,
        shape = RoundedCornerShape(28.dp),
        colors = TextFieldDefaults.colors(
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {
            focus.clearFocus()
            viewModel.search()
        }),
        trailingIcon = {
            if (state.query.isNotEmpty() || state.searched) {
                IconButton(onClick = {
                    focus.clearFocus()
                    viewModel.clearSearch()
                }) { Icon(Icons.Filled.Close, contentDescription = "Limpar") }
            }
        },
        modifier = Modifier.fillMaxWidth().padding(12.dp),
    )
}

@UnstableApi
@Composable
private fun Results(viewModel: MainViewModel, state: UiState, list: LazyListState) {
    val nearEnd by remember(list) {
        derivedStateOf {
            val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= list.layoutInfo.totalItemsCount - 5
        }
    }
    LaunchedEffect(nearEnd, state.results.size) {
        if (nearEnd && state.results.isNotEmpty()) viewModel.loadMore()
    }
    if (state.searching) {
        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    }
    LazyColumn(Modifier.fillMaxSize(), state = list) {
        items(state.results, key = { it.url }) { result ->
            VideoCard(result, compact = false, onClick = { viewModel.open(result.url) }) {
                ResultMenu(viewModel, result)
            }
        }
        if (state.nextPage != null) {
            item {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    if (state.loadingMore) {
                        CircularProgressIndicator()
                    } else {
                        TextButton(onClick = { viewModel.loadMore() }) { Text("Carregar mais") }
                    }
                }
            }
        }
    }
}

/** Grade inicial montada a partir do que já foi assistido neste aparelho. */
@UnstableApi
@Composable
private fun Suggestions(viewModel: MainViewModel, grid: LazyGridState) {
    val history by viewModel.history.data.collectAsStateWithLifecycle()
    var seed by remember { mutableIntStateOf(0) }
    val suggestions = remember(history.watched, seed) { history.suggestions(seed) }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(160.dp),
        state = grid,
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (history.searches.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 6.dp)) {
                    items(history.searches) { query ->
                        SuggestionChip(onClick = { viewModel.search(query) }, label = { Text(query) })
                    }
                }
            }
        }
        if (suggestions.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    "Assista a alguns vídeos e as sugestões aparecem aqui.",
                    Modifier.fillMaxWidth().padding(32.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Sugestões para você", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = { seed++ }) { Icon(Icons.Filled.Refresh, contentDescription = "Misturar") }
                }
            }
            items(suggestions, key = { it.videoId }) { result ->
                VideoCard(result, compact = true, onClick = { viewModel.open(result.url) }) {
                    ResultMenu(viewModel, result)
                }
            }
        }
        if (history.watched.isNotEmpty() || history.searches.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                TextButton(onClick = viewModel.history::clear) { Text("Limpar histórico") }
            }
        }
    }
}
