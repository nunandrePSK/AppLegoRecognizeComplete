package pt.nunandre.legocomplete

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AColor
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Base64
import androidx.exifinterface.media.ExifInterface
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaBase64ImageSource
import com.anthropic.models.beta.messages.BetaBase64PdfSource
import com.anthropic.models.beta.messages.BetaContentBlockParam
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.BetaThinkingConfigAdaptive
import com.anthropic.models.beta.messages.MessageCreateParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Duration

@Serializable
data class MissingPart(
    val key: String? = null,
    val partNum: String = "",
    val name: String = "",
    val colorName: String = "",
    val quantity: Int = 1,
    val step: String? = null,
    val page: Int? = null,
    val where: String = "",
    val confidence: String = "alta",
)

@Serializable
data class SwappedPart(
    val key: String? = null,
    val partNum: String = "",
    val name: String = "",
    val quantity: Int = 1,
    val usedInstead: String = "",
)

@Serializable
data class Diagnosis(
    val setNum: String = "",
    val model: String = "",
    /** Every inventory line the model uses: key -> quantity the model needs. */
    val needed: Map<String, Int> = emptyMap(),
    /** Parts on the model that differ from the manual on purpose (e.g. other wheels). */
    val swapped: List<SwappedPart> = emptyList(),
    val stepReached: String = "",
    val summary: String = "",
    val missing: List<MissingPart> = emptyList(),
    val uncertain: List<String> = emptyList(),
)

/** Photo name shown to the model, in the order the app asks for them. */
val PhotoSlots = listOf("Frente", "Trás", "Lado esquerdo", "Lado direito / cima")

/**
 * Sends the photos of a partly built model, its building-instructions PDF and the set
 * inventory to Claude, and gets back the parts that are missing.
 */
object ClaudeDiagnosis {

    private const val MODEL = "claude-opus-5-5"
    private const val MAX_PDF_BYTES = 24L * 1024 * 1024
    private const val MAX_RENDERED_PAGES = 100

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun diagnose(
        apiKey: String,
        set: LegoSet,
        manual: File,
        photos: List<Pair<String, File>>,
        note: String,
    ): Diagnosis = withContext(Dispatchers.IO) {
        val client = AnthropicOkHttpClient.builder()
            .apiKey(apiKey)
            .timeout(Duration.ofMinutes(10))
            .build()

        val blocks = mutableListOf<BetaContentBlockParam>()

        // 1) The manual: the PDF itself when it fits in a request, otherwise its pages as images.
        if (manual.length() <= MAX_PDF_BYTES) {
            blocks += BetaContentBlockParam.ofDocument(
                BetaBase64PdfSource.builder().data(manual.readBytes().b64()).build()
            )
        } else {
            renderPdfPages(manual).forEachIndexed { i, jpeg ->
                blocks += BetaContentBlockParam.ofText("Página ${i + 1} do manual:")
                blocks += image(jpeg)
            }
        }

        // 2) The inventory, so the answer points at real parts of this set.
        blocks += BetaContentBlockParam.ofText(inventoryText(set))

        // 3) The photos of the model as it is now.
        photos.forEach { (label, file) ->
            blocks += BetaContentBlockParam.ofText("Foto do modelo, $label:")
            blocks += image(loadPhotoJpeg(file))
        }

        blocks += BetaContentBlockParam.ofText(instructions(set, note))

        val params = MessageCreateParams.builder()
            .model(MODEL)
            .maxTokens(16000L)
            .thinking(BetaThinkingConfigAdaptive.builder().build())
            .outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.HIGH).build())
            .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
            .fallbacksDefault()
            .system(SYSTEM_PROMPT)
            .addUserMessageOfContentBlockParams(blocks)
            .build()

        val response = client.beta().messages().create(params)
        if (response.stopReason().orElse(null) == BetaStopReason.REFUSAL) {
            error("O pedido foi recusado. Tenta outras fotos.")
        }
        val text = response.content()
            .mapNotNull { it.text().orElse(null)?.text() }
            .joinToString("\n")
        parse(text)
    }

    /** Reads the result JSON from a reply: a ```json block if there is one, else the outermost braces. */
    fun parse(text: String): Diagnosis {
        val fenced = Regex("```(?:json)?\\s*(\\{[\\s\\S]*?\\})\\s*```").findAll(text).lastOrNull()
        val body = fenced?.groupValues?.get(1) ?: run {
            val start = text.indexOf('{')
            val end = text.lastIndexOf('}')
            require(start >= 0 && end > start) { "Não encontrei o resultado na resposta. Copiaste-a toda?" }
            text.substring(start, end + 1)
        }
        return json.decodeFromString<Diagnosis>(body)
    }

    /** The JSON the app reads back, same for the API and for the Claude app. */
    private fun resultSpec(set: LegoSet) = """
        {"setNum": "${set.setNum}", "model": "nome do modelo", "stepReached": "último passo completo",
         "summary": "uma ou duas frases",
         "needed": {"<key>": <quantidade que o modelo usa>, ...},
         "missing": [{"key": "...", "partNum": "...", "name": "nome curto em português",
                      "colorName": "...", "quantity": 1, "step": "26", "page": 15,
                      "where": "onde encaixa, em português", "confidence": "alta|baixa"}],
         "swapped": [{"key": "...", "partNum": "...", "name": "...", "quantity": 4,
                      "usedInstead": "a peça que está montada no lugar dela"}],
         "uncertain": ["..."]}
        Regras: "needed" lista TODAS as linhas do inventário que o modelo das fotos usa segundo o manual
        (em sets 3-em-1, só as desse modelo), com a quantidade que o manual pede. Usa só keys do inventário.
        Uma peça trocada de propósito (montada outra no lugar, ex. rodas diferentes) vai para "swapped",
        não para "missing".
    """.trimIndent()

    fun inventoryText(set: LegoSet): String = buildString {
        appendLine("Inventário do set ${set.setNum} (${set.name}), do Rebrickable.")
        appendLine("Formato: key | número da peça | nome | cor | quantidade no set")
        set.parts.forEach {
            appendLine("${it.key} | ${it.partNum} | ${it.name} | ${it.colorName} | ${it.quantity}")
        }
    }

    private fun instructions(set: LegoSet, note: String) = """
        As fotos mostram um modelo do set ${set.setNum} montado só em parte. O manual pode trazer
        vários modelos (sets 3-em-1): primeiro descobre qual dos modelos é o das fotos.
        ${if (note.isNotBlank()) "Nota de quem tirou as fotos: $note" else ""}

        Compara as fotos com os passos do manual desse modelo, de todos os lados que as fotos mostram.
        Descobre até que passo o modelo está montado e que peças faltam para o acabar.
        Inclui peças que faltam em passos já feitos (encaixes vazios, peças tortas ou trocadas).
        Para cada peça, escolhe a linha certa do inventário e devolve a sua key.
        Quando não dá para ter certeza (peça escondida ou lado sem foto), põe confidence "baixa"
        ou descreve a dúvida em "uncertain".

        Responde só com JSON, sem mais texto, neste formato:
        ${resultSpec(set)}
    """.trimIndent()

    /** Prompt for the Claude app (chat): same task, answer as a readable list. */
    fun chatPrompt(set: LegoSet, note: String) = """
        Anexei o manual de montagem (PDF) do set LEGO ${set.setNum} (${set.name}) e fotos de um modelo
        desse set montado só em parte. O manual pode trazer vários modelos (sets 3-em-1): primeiro
        descobre qual dos modelos é o das fotos.
        ${if (note.isNotBlank()) "Nota: $note" else ""}

        Compara as fotos com os passos do manual, de todos os lados que se veem. Diz até que passo
        está montado e que peças faltam para o acabar, incluindo encaixes vazios em passos já feitos.
        Separa o que é certo do que não dá para confirmar (peças escondidas ou lados sem foto).

        Responde em português de Portugal, em duas partes:
        1. Uma folha curta com as peças em falta: para cada uma, quantidade, nome, cor, número da peça,
           passo e página. Depois as peças trocadas e as dúvidas.
        2. No fim, um bloco ```json para a app ler, neste formato:
        ${resultSpec(set)}

        ${inventoryText(set)}
    """.trimIndent()

    private const val SYSTEM_PROMPT =
        "Ajudas um pai e um filho a completar modelos LEGO. És rigoroso: só dizes que falta uma peça " +
            "quando as fotos e o manual o mostram, e assinalas o que não consegues ver. " +
            "Escreves em português de Portugal."

    private fun image(jpeg: ByteArray) = BetaContentBlockParam.ofImage(
        BetaBase64ImageSource.builder()
            .mediaType(BetaBase64ImageSource.MediaType.IMAGE_JPEG)
            .data(jpeg.b64())
            .build()
    )

    private fun ByteArray.b64(): String = Base64.encodeToString(this, Base64.NO_WRAP)

    /** Downscale a camera photo to at most 1568 px on the long edge, upright, as JPEG. */
    private fun loadPhotoJpeg(file: File, maxEdge: Int = 1568): ByteArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxEdge) sample *= 2
        var bmp = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: error("Não consegui ler a foto")

        val rotation = when (ExifInterface(file.path).getAttributeInt(
            ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
        )) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        val scale = minOf(1f, maxEdge.toFloat() / maxOf(bmp.width, bmp.height))
        if (rotation != 0f || scale < 1f) {
            val m = Matrix().apply { postScale(scale, scale); postRotate(rotation) }
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        }
        return ByteArrayOutputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
            out.toByteArray()
        }
    }

    private fun renderPdfPages(pdf: File, width: Int = 1200): List<ByteArray> {
        val pages = mutableListOf<ByteArray>()
        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer ->
                for (i in 0 until minOf(renderer.pageCount, MAX_RENDERED_PAGES)) {
                    renderer.openPage(i).use { page ->
                        val height = (width.toFloat() * page.height / page.width).toInt()
                        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(AColor.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        pages += ByteArrayOutputStream().use { out ->
                            bmp.compress(Bitmap.CompressFormat.JPEG, 80, out)
                            out.toByteArray()
                        }
                        bmp.recycle()
                    }
                }
            }
        }
        return pages
    }
}
