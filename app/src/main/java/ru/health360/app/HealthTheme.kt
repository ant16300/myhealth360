package ru.health360.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

internal val healthDarkColors = darkColorScheme(
    primary = Color(0xFF76E4CF), onPrimary = Color(0xFF08201F),
    primaryContainer = Color(0xFF224C47), onPrimaryContainer = Color(0xFFD4FFF5),
    secondary = Color(0xFF8CBFFF), onSecondary = Color(0xFF10263E),
    secondaryContainer = Color(0xFF27434D), onSecondaryContainer = Color(0xFFD5F4F4),
    background = Color(0xFF091316), surface = Color(0xFF142327),
    surfaceVariant = Color(0xFF1B3034), onBackground = Color.White,
    onSurface = Color.White, onSurfaceVariant = Color(0xFFA0B6B8),
    outline = Color(0xFF789397), outlineVariant = Color(0xFF344C50),
    surfaceTint = Color(0xFF76E4CF),
    surfaceDim = Color(0xFF091316), surfaceBright = Color(0xFF35494D),
    surfaceContainerLowest = Color(0xFF071013), surfaceContainerLow = Color(0xFF142327),
    surfaceContainer = Color(0xFF1B3034), surfaceContainerHigh = Color(0xFF243B3F),
    surfaceContainerHighest = Color(0xFF30474B),
    error = Color(0xFFFFB4AB)
)
internal val healthLightColors = lightColorScheme(
    primary = Color(0xFF126A59), onPrimary = Color.White,
    primaryContainer = Color(0xFFC7F0E7), onPrimaryContainer = Color(0xFF073F35),
    secondary = Color(0xFF315F96), onSecondary = Color.White,
    secondaryContainer = Color(0xFFD8EDE8), onSecondaryContainer = Color(0xFF183D3A),
    background = Color(0xFFF0F6F5), surface = Color.White,
    surfaceVariant = Color(0xFFE0EFEB), onBackground = Color(0xFF172A29),
    onSurface = Color(0xFF172A29), onSurfaceVariant = Color(0xFF455D5C),
    outline = Color(0xFF6D8885), outlineVariant = Color(0xFFC0D5D0),
    surfaceTint = Color(0xFF126A59),
    surfaceDim = Color(0xFFDCE8E5), surfaceBright = Color.White,
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF7FAF9),
    surfaceContainer = Color(0xFFEDF5F2), surfaceContainerHigh = Color(0xFFE0EFEB),
    surfaceContainerHighest = Color(0xFFD7E8E3),
    error = Color(0xFF9D2525)
)
internal val healthShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

@Composable internal fun AppearanceScreen(selected: String, onSelect: (String) -> Unit) {
    val modes = listOf(Triple("light", "Светлая", Icons.Default.LightMode),
        Triple("dark", "Тёмная", Icons.Default.DarkMode),
        Triple("system", "Как на устройстве", Icons.Default.Smartphone))
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Оформление", style = MaterialTheme.typography.headlineSmall)
        modes.forEach { (value, label, icon) ->
            Card(onClick = { onSelect(value) }, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    RadioButton(selected = value == selected, onClick = null)
                }
            }
        }
    }
}
