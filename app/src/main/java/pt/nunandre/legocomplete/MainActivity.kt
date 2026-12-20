package pt.nunandre.legocomplete

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { LegoApp() }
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
            }
        }
    }
}
