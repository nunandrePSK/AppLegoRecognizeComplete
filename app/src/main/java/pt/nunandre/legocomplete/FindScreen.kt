package pt.nunandre.legocomplete

import android.content.ClipboardManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import coil.request.ImageRequest

private val MarkColors = listOf(
    Color(0xFFFFEB3B), Color(0xFF00E5FF), Color(0xFFFF4081), Color(0xFF76FF03),
    Color(0xFFFF9100), Color(0xFFE040FB),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FindScreen(vm: LegoViewModel, set: LegoSet) {
    val context = LocalContext.current
    val toFind = vm.partsToFind(set)
    val result = vm.pileResult
    @Suppress("UNUSED_VARIABLE") val tick = vm.pileVersion
    val hasPile = vm.hasPile(set) && vm.pileSendFile(set).exists()

    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) vm.pileTaken(set)
    }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) vm.importPilePhoto(set, uri)
    }
    // Hits already picked up from the table (index in result.found).
    val picked = remember(result) { mutableStateMapOf<Int, Boolean>() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Procurar no monte")
                        Text("#${set.shortNum} · faltam ${toFind.sumOf { vm.missing(set, it) }} peças", style = MaterialTheme.typography.bodySmall)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { vm.close() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
                    }
                },
            )
        }
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            item {
                Text(
                    "Espalha as peças numa mesa, sem montes por cima umas das outras, e tira a foto de cima.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", vm.pileFile(set))
                        takePhoto.launch(uri)
                    }) { Text(if (hasPile) "Nova foto" else "Tirar foto") }
                    OutlinedButton(onClick = {
                        pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) { Text("Da galeria") }
                }
            }

            if (hasPile) {
                item {
                    PileImage(vm, set, result, picked)
                }
                item {
                    Button(
                        onClick = {
                            ShareToClaude.share(context, listOf(vm.pileSendFile(set)), vm.pilePrompt(set))
                        },
                        enabled = toFind.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Perguntar ao Claude onde estão") }
                    OutlinedButton(
                        onClick = {
                            val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
                            val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                            val error = if (text.isNullOrBlank()) "Copia primeiro a resposta do Claude." else vm.importResult(text, set)
                            Toast.makeText(context, error ?: "Peças marcadas na foto!", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Colar a resposta do Claude") }
                }
            }

            if (result != null) {
                item {
                    Text(
                        "Encontrou ${result.found.size}. Toca numa quando a apanhares. Dois dedos para fazer zoom na foto.",
                        fontWeight = FontWeight.Bold,
                    )
                }
                itemsIndexed(result.found) { i, hit ->
                    val part = set.parts.firstOrNull { it.key == hit.key }
                        ?: set.parts.firstOrNull { it.partNum == hit.partNum }
                    HitRow(i, hit, part, picked[i] == true) {
                        val now = picked[i] != true
                        picked[i] = now
                        if (part != null) vm.add(set, part, if (now) +1 else -1)
                    }
                }
                val notFound = result.notFound.mapNotNull { k -> set.parts.firstOrNull { it.key == k } }
                if (notFound.isNotEmpty()) {
                    item {
                        Text("Não estão nesta foto:", fontWeight = FontWeight.Bold)
                        notFound.forEach { Text("• ${it.name} (${it.colorName})", style = MaterialTheme.typography.bodySmall) }
                    }
                }
            } else if (toFind.isNotEmpty()) {
                item {
                    Text("Vou procurar:", fontWeight = FontWeight.Bold)
                    toFind.forEach {
                        Text("• ${vm.missing(set, it)}× ${it.name} (${it.colorName})", style = MaterialTheme.typography.bodySmall)
                    }
                }
            } else {
                item { Text("Não falta nenhuma peça neste set. 🎉") }
            }
        }
    }
}

@Composable
private fun PileImage(vm: LegoViewModel, set: LegoSet, result: PileResult?, picked: Map<Int, Boolean>) {
    val context = LocalContext.current
    val file = vm.pileSendFile(set)
    val bounds = remember(vm.pileVersion) {
        android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            .also { android.graphics.BitmapFactory.decodeFile(file.path, it) }
    }
    if (bounds.outWidth <= 0) return
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(bounds.outWidth.toFloat() / bounds.outHeight)
            .clipToBounds()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 6f)
                    offset = if (scale == 1f) Offset.Zero else offset + pan
                }
            }
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y)
        ) {
            AsyncImage(
                model = ImageRequest.Builder(context).data(file)
                    .memoryCacheKey("${file.path}#${vm.pileVersion}")
                    .diskCacheKey("${file.path}#${vm.pileVersion}").build(),
                contentDescription = "Foto das peças",
                modifier = Modifier.fillMaxSize(),
            )
            if (result != null) {
                Canvas(Modifier.fillMaxSize()) {
                    // Coordinates come in pixels of the image that was sent.
                    val refW = (if (result.width > 0) result.width else bounds.outWidth).toFloat()
                    val refH = (if (result.height > 0) result.height else bounds.outHeight).toFloat()
                    val sx = size.width / refW
                    val sy = size.height / refH
                    val paint = android.graphics.Paint().apply {
                        textSize = 34f / scale.coerceAtLeast(1f)
                        isFakeBoldText = true
                        isAntiAlias = true
                    }
                    result.found.forEachIndexed { i, hit ->
                        val color = if (picked[i] == true) Color.Gray else MarkColors[i % MarkColors.size]
                        val w = maxOf(hit.w * sx, 24f)
                        val h = maxOf(hit.h * sy, 24f)
                        val topLeft = Offset(hit.x * sx - w / 2, hit.y * sy - h / 2)
                        val stroke = Stroke(width = (if (hit.confidence == "baixa") 3f else 6f) / scale)
                        drawRect(Color.Black, topLeft, Size(w, h), style = Stroke(width = stroke.width + 3f / scale))
                        drawRect(color, topLeft, Size(w, h), style = stroke)
                        paint.color = android.graphics.Color.BLACK
                        drawContext.canvas.nativeCanvas.drawText("${i + 1}", topLeft.x + 2f, topLeft.y - 4f, paint.apply { style = android.graphics.Paint.Style.STROKE; strokeWidth = 6f / scale })
                        paint.color = android.graphics.Color.argb(255, (color.red * 255).toInt(), (color.green * 255).toInt(), (color.blue * 255).toInt())
                        drawContext.canvas.nativeCanvas.drawText("${i + 1}", topLeft.x + 2f, topLeft.y - 4f, paint.apply { style = android.graphics.Paint.Style.FILL })
                    }
                }
            }
        }
    }
}

@Composable
private fun HitRow(index: Int, hit: PileHit, part: SetPart?, picked: Boolean, onClick: () -> Unit) {
    val color = if (picked) Color.Gray else MarkColors[index % MarkColors.size]
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (picked) Color(0xFFE6F4EA) else MaterialTheme.colorScheme.surfaceVariant
        ),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(32.dp).padding(2.dp),
            ) {
                Canvas(Modifier.fillMaxSize()) { drawCircle(color) }
                Text("${index + 1}", fontWeight = FontWeight.Bold, color = Color.Black)
            }
            Spacer(Modifier.width(8.dp))
            AsyncImage(model = part?.imageUrl, contentDescription = hit.name, modifier = Modifier.size(48.dp))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(part?.name ?: hit.name.ifBlank { hit.partNum }, fontWeight = FontWeight.Bold)
                Text(listOfNotNull(part?.colorName, hit.note.ifBlank { null }).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                if (hit.confidence == "baixa") {
                    Text("(não é certo)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
            }
            if (picked) Text("apanhada ✓")
        }
    }
    Spacer(Modifier.height(0.dp))
}
