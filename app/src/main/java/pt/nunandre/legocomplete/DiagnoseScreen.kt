package pt.nunandre.legocomplete

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.content.ClipboardManager
import android.widget.Toast
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import coil.request.ImageRequest

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnoseScreen(vm: LegoViewModel, set: LegoSet) {
    val context = LocalContext.current
    var note by rememberSaveable { mutableStateOf("") }
    var pendingSlot by remember { mutableIntStateOf(-1) }

    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok && pendingSlot >= 0) vm.photoTaken(pendingSlot)
        pendingSlot = -1
    }
    val pickManual = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) vm.importManual(set, uri)
    }

    val pickPhotos = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = PhotoSlots.size)
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) vm.importPhotos(set, uris)
    }

    fun shoot(slot: Int) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", vm.photoFile(set, slot))
        pendingSlot = slot
        takePhoto.launch(uri)
    }

    @Suppress("UNUSED_VARIABLE") val manualTick = vm.manualVersion
    val hasManual = vm.hasManual(set)
    val photoCount = PhotoSlots.indices.count { vm.photoVersions[it] >= 0 && vm.hasPhoto(set, it) }
    val state = vm.diagnoseState

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("O que falta?")
                        Text("#${set.shortNum} · ${set.name}", style = MaterialTheme.typography.bodySmall)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { vm.close() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.clearPhotos(set) }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Apagar fotos")
                    }
                },
            )
        }
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            item {
                Text("1. Manual", fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (hasManual) "Manual guardado ✓" else "Escolhe o PDF do manual (lego.com)",
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(onClick = { pickManual.launch(arrayOf("application/pdf")) }) {
                        Text(if (hasManual) "Trocar" else "Escolher")
                    }
                }
                if (set.instructionsUrl != null) {
                    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
                    Text(
                        "Abrir página dos manuais na LEGO",
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.clickable { uriHandler.openUri(set.instructionsUrl) },
                    )
                }
            }

            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("2. Fotos do modelo (3 ou 4 lados)", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = {
                        pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) {
                        Text("Da galeria")
                    }
                }
                Text(
                    "Toca num quadrado para tirar a foto, ou escolhe fotos já tiradas.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PhotoSlots.forEachIndexed { i, label ->
                        PhotoSlot(
                            label = label,
                            file = vm.photoFile(set, i),
                            present = vm.hasPhoto(set, i),
                            version = vm.photoVersions[i],
                            modifier = Modifier.weight(1f),
                        ) { shoot(i) }
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Nota (opcional), ex.: é o jipe") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            item {
                val ready = hasManual && photoCount >= 1 && vm.apiKey.isNotBlank() && state != DiagnoseState.Running
                val canShare = hasManual && photoCount >= 1
                Button(
                    onClick = {
                        val photos = PhotoSlots.indices.filter { vm.hasPhoto(set, it) }.map { vm.photoFile(set, it) }
                        ShareToClaude.share(context, vm.manualFile(set), photos, ClaudeDiagnosis.chatPrompt(set, note))
                    },
                    enabled = canShare,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Perguntar ao Claude (app)")
                }
                Text(
                    "Abre a app do Claude com o manual, as fotos e o pedido. Só tens de enviar.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
                        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                        val error = if (text.isNullOrBlank()) "Copia primeiro a resposta do Claude." else vm.importResult(text, set)
                        Toast.makeText(context, error ?: "Peças marcadas!", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Colar a resposta do Claude")
                }
                Text(
                    "Na app do Claude, copia a resposta toda (ou partilha-a com esta app). As peças montadas ficam marcadas e só ficam as que faltam.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (vm.apiKey.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { vm.runDiagnosis(set, note) }, enabled = ready, modifier = Modifier.fillMaxWidth()) {
                        Text("Ver o que falta aqui (chave da API)")
                    }
                }
            }

            when (state) {
                DiagnoseState.Idle -> Unit
                DiagnoseState.Running -> item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("A comparar com o manual… pode levar um ou dois minutos.")
                    }
                }
                is DiagnoseState.Failed -> item {
                    Text("Não deu: ${state.message}", color = MaterialTheme.colorScheme.error)
                }
                is DiagnoseState.Done -> {
                    val r = state.result
                    item {
                        Text(r.model.ifBlank { "Resultado" }, style = MaterialTheme.typography.titleMedium)
                        if (r.stepReached.isNotBlank()) Text("Montado até ao passo ${r.stepReached}")
                        if (r.summary.isNotBlank()) Text(r.summary, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Faltam ${r.missing.sumOf { it.quantity }} peças. Toca numa quando a encontrares.",
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    itemsIndexed(r.missing) { i, m ->
                        MissingRow(
                            missing = m,
                            part = vm.partFor(set, m),
                            picked = vm.picked[i] == true,
                        ) { vm.picked[i] = vm.picked[i] != true }
                    }
                    if (r.swapped.isNotEmpty()) {
                        item { Text("Trocadas (montou outra peça no lugar):", fontWeight = FontWeight.Bold) }
                        itemsIndexed(r.swapped) { _, sw ->
                            val accepted = sw.key != null && vm.modelOf(set)?.acceptedSwaps?.contains(sw.key) == true
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AsyncImage(
                                    model = set.parts.firstOrNull { it.key == sw.key }?.imageUrl,
                                    contentDescription = sw.name,
                                    modifier = Modifier.size(48.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("${sw.quantity}× ${sw.name.ifBlank { sw.partNum }}")
                                    if (sw.usedInstead.isNotBlank()) {
                                        Text("No lugar: ${sw.usedInstead}", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                if (accepted) Text("aceite ✓")
                                else OutlinedButton(onClick = { vm.acceptSwap(set, sw) }) { Text("Aceitar") }
                            }
                        }
                    }
                    item {
                        Button(onClick = { vm.openFind() }, modifier = Modifier.fillMaxWidth()) {
                            Text("Procurar estas peças no monte")
                        }
                        OutlinedButton(onClick = { vm.close() }, modifier = Modifier.fillMaxWidth()) {
                            Text("Ver a lista do modelo")
                        }
                    }
                    if (r.uncertain.isNotEmpty()) {
                        item {
                            Text("Não deu para confirmar:", fontWeight = FontWeight.Bold)
                            r.uncertain.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoSlot(
    label: String,
    file: java.io.File,
    present: Boolean,
    version: Int,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.75f)
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
                .clickable(onClick = onClick),
        ) {
            if (present) {
                AsyncImage(
                    model = ImageRequest.Builder(context).data(file).memoryCacheKey("${file.path}#$version")
                        .diskCacheKey("${file.path}#$version").build(),
                    contentDescription = label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(Icons.Filled.AddAPhoto, contentDescription = "Tirar foto: $label")
            }
        }
        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 2)
    }
}

@Composable
private fun MissingRow(missing: MissingPart, part: SetPart?, picked: Boolean, onClick: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (picked) Color(0xFFE6F4EA) else MaterialTheme.colorScheme.surfaceVariant
        ),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(10.dp).alpha(if (picked) 0.6f else 1f)) {
            AsyncImage(
                model = part?.imageUrl,
                contentDescription = missing.name,
                modifier = Modifier.size(64.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("${missing.quantity}× ${missing.name.ifBlank { part?.name ?: missing.partNum }}", fontWeight = FontWeight.Bold)
                Text("${missing.colorName.ifBlank { part?.colorName ?: "" }} · ${missing.partNum}", style = MaterialTheme.typography.bodySmall)
                val stepInfo = listOfNotNull(
                    missing.step?.let { "passo $it" },
                    missing.page?.let { "pág. $it" },
                ).joinToString(", ")
                if (stepInfo.isNotBlank() || missing.where.isNotBlank()) {
                    Text(listOf(stepInfo, missing.where).filter { it.isNotBlank() }.joinToString(": "), style = MaterialTheme.typography.bodySmall)
                }
                if (missing.confidence.equals("baixa", true)) {
                    Text("(não é certo)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
            }
            if (picked) Icon(Icons.Filled.CheckCircle, contentDescription = "Encontrada", tint = Color(0xFF1E8E3E))
        }
    }
}
