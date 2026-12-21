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
import java.io.File

enum class Screen { Checklist, Diagnose }

sealed interface DiagnoseState {
    data object Idle : DiagnoseState
    data object Running : DiagnoseState
    data class Done(val result: Diagnosis) : DiagnoseState
    data class Failed(val message: String) : DiagnoseState
}

class LegoViewModel(private val app: Application) : AndroidViewModel(app) {

    private val repo = LegoRepository(app)
    private val settings = app.getSharedPreferences("settings", Application.MODE_PRIVATE)

    val sets: List<LegoSet> = repo.loadSets()

    /** setNum -> (part key -> found count) */
    private val found = mutableStateMapOf<String, Map<String, Int>>().apply {
        sets.forEach { put(it.setNum, repo.loadFound(it.setNum)) }
    }

    var selectedSetNum by mutableStateOf<String?>(null)
        private set
    var screen by mutableStateOf(Screen.Checklist)
        private set

    val selectedSet: LegoSet? get() = sets.firstOrNull { it.setNum == selectedSetNum }

    fun open(set: LegoSet) { selectedSetNum = set.setNum; screen = Screen.Checklist; resetDiagnosis() }
    fun close() {
        if (screen == Screen.Diagnose) screen = Screen.Checklist else selectedSetNum = null
    }
    fun openDiagnose() { screen = Screen.Diagnose }

    // ---- checklist ----

    fun foundCount(set: LegoSet, part: SetPart): Int = found[set.setNum]?.get(part.key) ?: 0

    fun foundTotal(set: LegoSet): Int =
        set.requiredParts.sumOf { minOf(foundCount(set, it), it.quantity) }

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
                DiagnoseState.Done(ClaudeDiagnosis.diagnose(apiKey, set, manualFile(set), photos, note))
            } catch (e: Exception) {
                DiagnoseState.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun partFor(set: LegoSet, m: MissingPart): SetPart? =
        set.parts.firstOrNull { it.key == m.key }
            ?: set.parts.firstOrNull { it.partNum == m.partNum && it.colorName.equals(m.colorName, true) }
            ?: set.parts.firstOrNull { it.partNum == m.partNum }
}
