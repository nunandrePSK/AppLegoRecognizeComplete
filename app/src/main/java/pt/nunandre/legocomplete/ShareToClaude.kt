package pt.nunandre.legocomplete

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

/**
 * Hands the photos, the manual and a ready-made prompt to the Claude Android app,
 * so the analysis runs on the user's own Claude account (no API key needed).
 */
object ShareToClaude {

    private const val CLAUDE_PACKAGE = "com.anthropic.claude"

    fun share(context: Context, manual: File, photos: List<File>, prompt: String) =
        share(context, listOf(manual) + photos, prompt)

    fun share(context: Context, files: List<File>, prompt: String) {
        val authority = "${context.packageName}.files"
        val uris = ArrayList<Uri>().apply {
            files.forEach { add(FileProvider.getUriForFile(context, authority, it)) }
        }

        // Some apps ignore EXTRA_TEXT when there are attachments: keep the prompt on the clipboard too.
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("Pedido LEGO", prompt))

        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            putExtra(Intent.EXTRA_TEXT, prompt)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newRawUri("", uris.first()).also { clip ->
                uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
            }
        }

        Toast.makeText(
            context,
            "Pedido copiado. Se não aparecer escrito no Claude, cola-o antes de enviar.",
            Toast.LENGTH_LONG,
        ).show()

        try {
            context.startActivity(Intent(intent).setPackage(CLAUDE_PACKAGE))
        } catch (e: ActivityNotFoundException) {
            context.startActivity(Intent.createChooser(intent, "Enviar para o Claude"))
        }
    }
}
