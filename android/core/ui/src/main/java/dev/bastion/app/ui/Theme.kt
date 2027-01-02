package dev.bastion.app.ui

import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Dark = darkColorScheme(primary = Color(0xFF80D5CB), onPrimary = Color(0xFF003733))
private val Light = lightColorScheme(primary = Color(0xFF006A63), onPrimary = Color.White)

@Composable
fun BastionTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) Dark else Light
    // Screens are see-through over one soft wash of colour, so that the cards float on it.
    val wash = Brush.verticalGradient(
        0f to colors.surface, 0.55f to lerp(colors.surface, colors.primary, 0.14f),
        1f to lerp(colors.surface, colors.tertiary, 0.22f))
    MaterialTheme(colorScheme = colors.copy(background = Color.Transparent)) {
        Box(Modifier.fillMaxSize().background(wash)) {
            Surface(Modifier.fillMaxSize(), color = Color.Transparent,
                contentColor = colors.onSurface, content = content)
        }
    }
}
