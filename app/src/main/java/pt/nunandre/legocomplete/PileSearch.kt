package pt.nunandre.legocomplete

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.math.ceil
import kotlin.math.roundToInt

@Serializable
data class PileHit(
    val key: String? = null,
    val partNum: String = "",
    val name: String = "",
    val x: Float = 0f,
    val y: Float = 0f,
    val w: Float = 0f,
    val h: Float = 0f,
    val confidence: String = "alta",
    val note: String = "",
)

@Serializable
data class PileResult(
    val setNum: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val found: List<PileHit> = emptyList(),
    val notFound: List<String> = emptyList(),
)

/**
 * "Find in the pile": prepares the photo of the loose parts at a size Claude won't resize
 * (so its pixel coordinates map straight back), builds the prompt and reads the answer.
 */
object PileSearch {

    // Limits of the standard vision tier: an image within them is never resized, on any model.
    private const val MAX_EDGE = 1568
    private const val MAX_TOKENS = 1568

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** The size Claude would resize an image to (see the API's vision-coordinates guide). */
    fun resizedSize(width: Int, height: Int): Pair<Int, Int> {
        fun fits(w: Int, h: Int) =
            ceil(w / 28.0) * 28 <= MAX_EDGE && ceil(h / 28.0) * 28 <= MAX_EDGE &&
                ceil(w / 28.0) * ceil(h / 28.0) <= MAX_TOKENS
        if (fits(width, height)) return width to height
        if (height > width) return resizedSize(height, width).let { (h, w) -> w to h }
        val aspect = width.toDouble() / height
        var lo = 1
        var hi = width
        while (lo + 1 < hi) {
            val mid = (lo + hi) / 2
            if (fits(mid, maxOf((mid / aspect).roundToInt(), 1))) lo = mid else hi = mid
        }
        return lo to maxOf((lo / aspect).roundToInt(), 1)
    }

    /** Writes an upright copy of the photo at a size Claude keeps as is. Returns its width and height. */
    fun prepare(source: File, dest: File): Pair<Int, Int> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_EDGE * 2) sample *= 2
        var bmp = BitmapFactory.decodeFile(source.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: error("Não consegui ler a foto")
        val rotation = when (ExifInterface(source.path).getAttributeInt(
            ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
        )) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (rotation != 0f) {
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rotation) }, true)
        }
        val (w, h) = resizedSize(bmp.width, bmp.height)
        val scaled = Bitmap.createScaledBitmap(bmp, w, h, true)
        dest.parentFile?.mkdirs()
        dest.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        return w to h
    }

    fun prompt(set: LegoSet, parts: List<SetPart>, missing: (SetPart) -> Int, width: Int, height: Int) = """
        Anexei uma foto de peças LEGO espalhadas numa mesa. A imagem tem ${width} x ${height} píxeis.
        Procuro estas peças do set ${set.setNum} (${set.name}):
        key | número | nome | cor | quantas faltam
        ${parts.joinToString("\n        ") { "${it.key} | ${it.partNum} | ${it.name} | ${it.colorName} | ${missing(it)}" }}

        Encontra na foto cada uma destas peças (forma e cor têm de bater certo).
        Para cada peça que encontrares, dá a posição em píxeis da imagem, com a origem no canto
        superior esquerdo: x e y do centro, e w e h da caixa à volta da peça. Se houver várias
        iguais, dá uma entrada por cada uma, até à quantidade que falta. Só marca o que estás a ver;
        se não tens a certeza, usa confidence "baixa".

        Responde em português de Portugal: primeiro uma lista curta do que encontraste e onde
        (ex.: "em cima à esquerda, ao lado da peça azul"), depois um bloco ```json para a app, assim:
        {"setNum": "${set.setNum}", "width": ${width}, "height": ${height},
         "found": [{"key": "...", "partNum": "...", "name": "...", "x": 0, "y": 0, "w": 0, "h": 0,
                    "confidence": "alta|baixa", "note": "..."}],
         "notFound": ["key de cada peça que não está na foto"]}
    """.trimIndent()

    fun looksLikePile(text: String) = text.contains("\"found\"")

    fun parse(text: String): PileResult {
        val fenced = Regex("```(?:json)?\\s*(\\{[\\s\\S]*?\\})\\s*```").findAll(text).lastOrNull()
        val body = fenced?.groupValues?.get(1) ?: run {
            val start = text.indexOf('{')
            val end = text.lastIndexOf('}')
            require(start >= 0 && end > start) { "Não encontrei o resultado na resposta. Copiaste-a toda?" }
            text.substring(start, end + 1)
        }
        return json.decodeFromString<PileResult>(body)
    }
}
