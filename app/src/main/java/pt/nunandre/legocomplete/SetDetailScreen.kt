package pt.nunandre.legocomplete

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetDetailScreen(vm: LegoViewModel, set: LegoSet) {
    var onlyMissing by rememberSaveable { mutableStateOf(true) }
    var showSpares by rememberSaveable { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current

    val model = vm.modelOf(set)
    var onlyModel by rememberSaveable(set.setNum) { mutableStateOf(true) }
    val parts = vm.partsFor(set, onlyModel)
    val total = parts.filter { !it.isSpare }.sumOf { it.quantity }
    val found = vm.foundTotal(set, parts)

    val visible = parts
        .filter { showSpares || !it.isSpare }
        .filter { !onlyMissing || vm.missing(set, it) > 0 }
    val byColor = visible.groupBy { it.colorName }.toSortedMap()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(set.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("#${set.shortNum} · $found de $total", style = MaterialTheme.typography.bodySmall)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { vm.close() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.openFind() }) {
                        Icon(Icons.Filled.Search, contentDescription = "Procurar no monte")
                    }
                    IconButton(onClick = { vm.openDiagnose() }) {
                        Icon(Icons.Filled.CameraAlt, contentDescription = "O que falta? (fotos)")
                    }
                    set.instructionsUrl?.let { url ->
                        IconButton(onClick = { uriHandler.openUri(url) }) {
                            Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = "Manual")
                        }
                    }
                    IconButton(onClick = { confirmReset = true }) {
                        Icon(Icons.Filled.RestartAlt, contentDescription = "Recomeçar")
                    }
                },
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            LinearProgressIndicator(
                progress = { if (total == 0) 0f else found.toFloat() / total },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                FilterChip(selected = onlyMissing, onClick = { onlyMissing = true }, label = { Text("Em falta") })
                FilterChip(selected = !onlyMissing, onClick = { onlyMissing = false }, label = { Text("Todas") })
                FilterChip(selected = showSpares, onClick = { showSpares = !showSpares }, label = { Text("Extras") })
            }
            if (model != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp),
                ) {
                    FilterChip(
                        selected = onlyModel,
                        onClick = { onlyModel = !onlyModel },
                        label = { Text("Só: ${model.name}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    TextButton(onClick = { vm.clearModel(set) }) { Text("Esquecer modelo") }
                }
            }
            Text(
                "Toca numa peça quando a encontrares. Toque longo para desfazer.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 12.dp),
            )

            if (visible.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (onlyMissing) "Não falta nenhuma peça! 🎉" else "Sem peças",
                        style = MaterialTheme.typography.headlineSmall,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 104.dp),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    byColor.forEach { (colorName, parts) ->
                        item(key = "h_$colorName", span = { GridItemSpan(maxLineSpan) }) {
                            ColorHeader(colorName, parts.first().colorRgb, parts.sumOf { vm.missing(set, it) })
                        }
                        items(parts, key = { it.key }) { part ->
                            PartCard(
                                part = part,
                                found = vm.foundCount(set, part),
                                onFound = { vm.add(set, part, +1) },
                                onUndo = { vm.add(set, part, -1) },
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Recomeçar este set?") },
            text = { Text("Todas as peças voltam a ficar por encontrar.") },
            confirmButton = {
                TextButton(onClick = { vm.reset(set); confirmReset = false }) { Text("Recomeçar") }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun ColorHeader(name: String, rgb: String, missing: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
        Box(
            Modifier.size(20.dp)
                .background(parseRgb(rgb), CircleShape)
                .border(1.dp, Color.Gray, CircleShape)
        )
        Spacer(Modifier.width(8.dp))
        Text(name, fontWeight = FontWeight.Bold)
        if (missing > 0) {
            Spacer(Modifier.width(6.dp))
            Text("· faltam $missing", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PartCard(part: SetPart, found: Int, onFound: () -> Unit, onUndo: () -> Unit) {
    val done = found >= part.quantity
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (done) Color(0xFFE6F4EA) else MaterialTheme.colorScheme.surfaceVariant
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.combinedClickable(onClick = onFound, onLongClick = onUndo),
    ) {
        Box {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(8.dp).alpha(if (done) 0.5f else 1f),
            ) {
                AsyncImage(
                    model = part.imageUrl,
                    contentDescription = part.name,
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                )
                Text(
                    part.name,
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                Text(
                    "$found / ${part.quantity}",
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                )
            }
            if (done) {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = "Encontrada",
                    tint = Color(0xFF1E8E3E),
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                )
            }
            if (part.isSpare) {
                Text(
                    "extra",
                    fontSize = 10.sp,
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
                )
            }
        }
    }
}

private fun parseRgb(rgb: String): Color =
    runCatching { Color(0xFF000000 or rgb.toLong(16)) }.getOrDefault(Color.Gray)
