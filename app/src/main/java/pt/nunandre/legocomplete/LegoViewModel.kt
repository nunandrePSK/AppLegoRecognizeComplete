package pt.nunandre.legocomplete

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/** The model of a set the kid is building (one of the 3-in-1 builds, or the main one). */
@Serializable
data class ModelProgress(
    val name: String,
    val needed: Map<String, Int>,
    val acceptedSwaps: Set<String> = emptySet(),
)

enum class Screen { Checklist, Diagnose, Find }

sealed interface DiagnoseState {
    data object Idle : DiagnoseState
    data object Running : DiagnoseState
    data class Done(val result: Diagnosis) : DiagnoseState
    data class Failed(val message: String) : DiagnoseState
}

class LegoViewModel(private val app: Application) : AndroidViewModel(app) {

    private val repo = LegoRepository(app)
    private val settings = app.getSharedPreferences("settings", Application.MODE_PRIVATE)
    private val modelPrefs = app.getSharedPreferences("models", Application.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    val sets: List<LegoSet> = repo.loadSets()

    /** setNum -> (part key -> found count) */
    private val found = mutableStateMapOf<String, Map<String, Int>>().apply {
        sets.forEach { put(it.setNum, repo.loadFound(it.setNum)) }
    }

    /** setNum -> model diagnosed from photos; the checklist then shows only that model's parts. */
    private val models = mutableStateMapOf<String, ModelProgress>().apply {
        sets.forEach { set ->
            modelPrefs.getString(set.setNum, null)?.let { raw ->
                runCatching { json.decodeFromString<ModelProgress>(raw) }.getOrNull()?.let { put(set.setNum, it) }
            }
        }
    }

    fun modelOf(set: LegoSet): ModelProgress? = models[set.setNum]

    fun clearModel(set: LegoSet) {
        models.remove(set.setNum)
        modelPrefs.edit().remove(set.setNum).apply()
    }

    private fun saveModel(setNum: String, m: ModelProgress) {
        models[setNum] = m
        modelPrefs.edit().putString(setNum, json.encodeToString(m)).apply()
    }

    /** Parts to show for the set: the whole inventory, or only the model's, with the model's quantities. */
    fun partsFor(set: LegoSet, onlyModel: Boolean): List<SetPart> {
        val m = modelOf(set)
        if (!onlyModel || m == null) return set.parts
        return set.parts.mapNotNull { p -> m.needed[p.key]?.let { q -> p.copy(quantity = minOf(q, p.quantity)) } }
    }

    var selectedSetNum by mutableStateOf<String?>(null)
        private set
    var screen by mutableStateOf(Screen.Checklist)
        private set

    val selectedSet: LegoSet? get() = sets.firstOrNull { it.setNum == selectedSetNum }

    fun open(set: LegoSet) { selectedSetNum = set.setNum; screen = Screen.Checklist; resetDiagnosis() }
    fun close() {
        if (screen != Screen.Checklist) screen = Screen.Checklist else selectedSetNum = null
    }
    fun openDiagnose() { screen = Screen.Diagnose }
    fun openFind() { screen = Screen.Find }

    // ---- checklist ----

    fun foundCount(set: LegoSet, part: SetPart): Int = found[set.setNum]?.get(part.key) ?: 0

    fun foundTotal(set: LegoSet): Int =
        set.requiredParts.sumOf { minOf(foundCount(set, it), it.quantity) }

    fun foundTotal(set: LegoSet, parts: List<SetPart>): Int =
        parts.filter { !it.isSpare }.sumOf { minOf(foundCount(set, it), it.quantity) }

    fun missing(set: LegoSet, part: SetPart): Int = part.quantity - foundCount(set, part)

    fun add(set: LegoSet, part: SetPart, delta: Int) {
        val current = found[set.setNum].orEmpty()
        val next = (current[part.key] ?: 0) + delta
        val updated = current + (part.key to next.coerceIn(0, part.quantity))
        found[set.setNum] = updated
        repo.saveFound(set.setNum, updated)
    }

    fun reset(set: LegoSet) {
        found[set.setNum] = emptyMap()
        repo.saveFound(set.setNum, emptyMap())
    }

    // ---- settings ----

    var apiKey by mutableStateOf(settings.getString("api_key", "") ?: "")
        private set

    fun saveApiKey(key: String) {
        apiKey = key.trim()
        settings.edit().putString("api_key", apiKey).apply()
    }

    // ---- photo diagnosis ----

    fun manualFile(set: LegoSet) = File(app.filesDir, "manuals/${set.setNum}.pdf")
    fun photoFile(set: LegoSet, slot: Int) =
        File(app.filesDir, "photos/${set.setNum}_$slot.jpg").also { it.parentFile?.mkdirs() }

    fun hasManual(set: LegoSet) = manualFile(set).exists()

    var manualVersion by mutableStateOf(0)
        private set

    fun importManual(set: LegoSet, uri: Uri) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val dest = manualFile(set).also { it.parentFile?.mkdirs() }
                app.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { input.copyTo(it) }
                }
            }
            manualVersion++
        }
    }

    /** Which photo slots have a picture; bumping a slot's version refreshes its thumbnail. */
    val photoVersions = mutableStateListOf(0, 0, 0, 0)
    fun photoTaken(slot: Int) { photoVersions[slot] = photoVersions[slot] + 1 }
    fun hasPhoto(set: LegoSet, slot: Int) = photoFile(set, slot).let { it.exists() && it.length() > 0 }

    /** Copies photos picked from the gallery into the empty slots (then over the oldest ones). */
    fun importPhotos(set: LegoSet, uris: List<Uri>) {
        viewModelScope.launch {
            val free = PhotoSlots.indices.filter { !hasPhoto(set, it) } +
                PhotoSlots.indices.filter { hasPhoto(set, it) }
            val done = withContext(Dispatchers.IO) {
                uris.zip(free).map { (uri, slot) ->
                    app.contentResolver.openInputStream(uri)?.use { input ->
                        photoFile(set, slot).outputStream().use { input.copyTo(it) }
                    }
                    slot
                }
            }
            done.forEach { photoTaken(it) }
        }
    }

    fun clearPhotos(set: LegoSet) {
        PhotoSlots.indices.forEach { photoFile(set, it).delete(); photoTaken(it) }
        resetDiagnosis()
    }

    var diagnoseState by mutableStateOf<DiagnoseState>(DiagnoseState.Idle)
        private set
    /** Parts of the last diagnosis already picked from the pile (index in the missing list). */
    val picked = mutableStateMapOf<Int, Boolean>()

    private fun resetDiagnosis() { diagnoseState = DiagnoseState.Idle; picked.clear() }

    fun runDiagnosis(set: LegoSet, note: String) {
        val photos = PhotoSlots.indices
            .filter { hasPhoto(set, it) }
            .map { PhotoSlots[it] to photoFile(set, it) }
        diagnoseState = DiagnoseState.Running
        picked.clear()
        viewModelScope.launch {
            diagnoseState = try {
                ClaudeDiagnosis.diagnose(apiKey, set, manualFile(set), photos, note)
                    .also { applyResult(set, it) }
                    .let { DiagnoseState.Done(it) }
            } catch (e: Exception) {
                DiagnoseState.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /**
     * Takes a result (from the API or pasted/shared from the Claude app) and marks the set:
     * every part the model uses is found, except the missing ones and not-yet-accepted swaps.
     * Returns an error message, or null when it worked.
     */
    fun importResult(text: String, fallbackSet: LegoSet? = selectedSet): String? {
        if (PileSearch.looksLikePile(text)) return importPile(text, fallbackSet)
        val result = runCatching { ClaudeDiagnosis.parse(text) }.getOrElse { return it.message ?: "Resposta inválida" }
        val set = sets.firstOrNull { it.setNum == result.setNum || it.shortNum == result.setNum }
            ?: fallbackSet ?: return "Não sei de que set é este resultado."
        applyResult(set, result)
        selectedSetNum = set.setNum
        screen = Screen.Diagnose
        diagnoseState = DiagnoseState.Done(result)
        picked.clear()
        return null
    }

    private fun applyResult(set: LegoSet, result: Diagnosis) {
        if (result.needed.isEmpty()) return
        val valid = set.parts.associateBy { it.key }
        val needed = result.needed.filterKeys { it in valid }
        val model = ModelProgress(result.model.ifBlank { "Modelo" }, needed)
        saveModel(set.setNum, model)

        val missingByKey = result.missing.groupBy { partFor(set, it)?.key }
            .mapValues { (_, l) -> l.sumOf { it.quantity } }
        val swappedByKey = result.swapped.groupBy { it.key }.mapValues { (_, l) -> l.sumOf { it.quantity } }
        val updated = found[set.setNum].orEmpty().toMutableMap()
        needed.forEach { (key, qty) ->
            val have = qty - (missingByKey[key] ?: 0) - (swappedByKey[key] ?: 0)
            updated[key] = have.coerceIn(0, qty)
        }
        found[set.setNum] = updated
        repo.saveFound(set.setNum, updated)
    }

    /** The kid used other parts on purpose: count the manual's parts as done. */
    fun acceptSwap(set: LegoSet, swap: SwappedPart) {
        val key = swap.key ?: return
        val m = modelOf(set) ?: return
        val qty = m.needed[key] ?: return
        val updated = found[set.setNum].orEmpty() + (key to qty)
        found[set.setNum] = updated
        repo.saveFound(set.setNum, updated)
        saveModel(set.setNum, m.copy(acceptedSwaps = m.acceptedSwaps + key))
    }

    // ---- find in the pile ----

    fun pileFile(set: LegoSet) = File(app.filesDir, "photos/${set.setNum}_pile.jpg").also { it.parentFile?.mkdirs() }
    fun pileSendFile(set: LegoSet) = File(app.filesDir, "photos/${set.setNum}_pile_send.jpg")
    var pileVersion by mutableStateOf(0)
        private set
    var pileResult by mutableStateOf<PileResult?>(null)
        private set

    fun hasPile(set: LegoSet) = pileFile(set).let { it.exists() && it.length() > 0 }

    fun pileTaken(set: LegoSet) {
        pileResult = null
        viewModelScope.launch {
            withContext(Dispatchers.IO) { PileSearch.prepare(pileFile(set), pileSendFile(set)) }
            pileVersion++
        }
    }

    fun importPilePhoto(set: LegoSet, uri: Uri) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                app.contentResolver.openInputStream(uri)?.use { input ->
                    pileFile(set).outputStream().use { input.copyTo(it) }
                }
            }
            pileTaken(set)
        }
    }

    /** Missing parts to look for: the model's if there is one, otherwise the whole set's. */
    fun partsToFind(set: LegoSet): List<SetPart> =
        partsFor(set, onlyModel = true).filter { !it.isSpare && missing(set, it) > 0 }

    fun pilePrompt(set: LegoSet): String {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(pileSendFile(set).path, bounds)
        return PileSearch.prompt(set, partsToFind(set), { missing(set, it) }, bounds.outWidth, bounds.outHeight)
    }

    private fun importPile(text: String, fallbackSet: LegoSet?): String? {
        val result = runCatching { PileSearch.parse(text) }.getOrElse { return it.message ?: "Resposta inválida" }
        val set = sets.firstOrNull { it.setNum == result.setNum || it.shortNum == result.setNum }
            ?: fallbackSet ?: return "Não sei de que set é este resultado."
        if (!hasPile(set)) return "Não tenho a foto das peças deste set."
        selectedSetNum = set.setNum
        screen = Screen.Find
        pileResult = result
        return null
    }

    fun partFor(set: LegoSet, m: MissingPart): SetPart? =
        set.parts.firstOrNull { it.key == m.key }
            ?: set.parts.firstOrNull { it.partNum == m.partNum && it.colorName.equals(m.colorName, true) }
            ?: set.parts.firstOrNull { it.partNum == m.partNum }
}
