package ac.bivou

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

private val lightTheme = lightColorScheme(
    primary = Color(0xFF2F6B4F),
    primaryContainer = Color(0xFF2F6B4F),
    onPrimaryContainer = Color.White,
    surface = Color(0xFFFBFCF8),
    surfaceContainerLow = Color(0xFFFBFCF8),
    surfaceContainerHigh = Color(0xFFEBEFE9),
    onSurfaceVariant = Color(0xFF55605A),
    secondaryContainer = Color(0xFFCFE8DA),
    onSecondaryContainer = Color(0xFF0B2A1C),
)

private val darkTheme = darkColorScheme(
    primary = Color(0xFF7FD1A6),
    onPrimary = Color(0xFF00391F),
    primaryContainer = Color(0xFF7FD1A6),
    onPrimaryContainer = Color(0xFF00391F),
    surface = Color(0xFF171B18),
    surfaceContainerLow = Color(0xFF1D221E),
    surfaceContainerHigh = Color(0xFF2A302B),
    onSurfaceVariant = Color(0xFFB4BDB6),
    secondaryContainer = Color(0xFF254D39),
    onSecondaryContainer = Color(0xFFCFE8DA),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(if (isSystemInDarkTheme()) darkTheme else lightTheme) {
                MapScreen()
            }
        }
    }
}
