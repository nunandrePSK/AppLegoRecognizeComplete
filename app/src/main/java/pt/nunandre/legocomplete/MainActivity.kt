package pt.nunandre.legocomplete

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    private val vm: LegoViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleShare(intent)
        setContent { LegoApp(vm) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    /** A reply shared from the Claude app: read the result and mark the parts. */
    private fun handleShare(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val error = vm.importResult(text)
        Toast.makeText(this, error ?: "Peças marcadas!", Toast.LENGTH_LONG).show()
    }
}

private val LegoColors = lightColorScheme(
    primary = Color(0xFFD01012),
    onPrimary = Color.White,
    secondary = Color(0xFF0055BF),
    tertiary = Color(0xFFFFCD03),
    primaryContainer = Color(0xFFFFE3E0),
)

@Composable
fun LegoApp(vm: LegoViewModel = viewModel()) {
    MaterialTheme(colorScheme = LegoColors) {
        val set = vm.selectedSet
        if (set == null) {
            SetListScreen(vm)
        } else {
            BackHandler { vm.close() }
            when (vm.screen) {
                Screen.Checklist -> SetDetailScreen(vm, set)
                Screen.Diagnose -> DiagnoseScreen(vm, set)
                Screen.Find -> FindScreen(vm, set)
            }
        }
    }
}
