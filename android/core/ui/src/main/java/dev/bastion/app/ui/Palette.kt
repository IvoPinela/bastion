package dev.bastion.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

// One colour for each kind of thing, the same as client/screens/palette.py. The colour
// follows the thing, never its rank, and is always beside its name.

val Blue = Color(0xFF338CED)
val Orange = Color(0xFFE76624)
val Aqua = Color(0xFF00A888)
val Yellow = Color(0xFFD28E05)
val Magenta = Color(0xFFE24D8B)
val Green = Color(0xFF0AAC23)
val Violet = Color(0xFF9887EF)
val Red = Color(0xFFEB6263)
val Grey = Color(0xFF8A8A8A)

fun kindColor(kind: String): Color = when (kind) {
    "accounts" -> Blue
    "certificates" -> Aqua
    "deposit" -> Yellow
    "ppr" -> Violet
    "funds" -> Green
    "shares" -> Orange
    "crypto" -> Magenta
    else -> Grey
}

fun categoryColor(category: String): Color = when (category) {
    "food" -> Orange
    "house" -> Blue
    "bills" -> Yellow
    "transport" -> Aqua
    "health" -> Red
    "leisure" -> Magenta
    "shopping" -> Violet
    else -> Grey
}

@Composable
fun Dot(color: Color) {
    Box(Modifier.size(12.dp).background(color, CircleShape))
}

/** The thing's icon in its colour, on a soft circle of the same colour. */
@Composable
fun Badge(icon: ImageVector, color: Color) {
    Box(Modifier.size(32.dp).background(color.copy(alpha = 0.18f), CircleShape),
        contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(18.dp), color)
    }
}

/** [parts] are (colour, amount), drawn clockwise from the top. */
@Composable
fun Ring(parts: List<Pair<Color, Float>>, centre: String) {
    val total = parts.map { it.second }.sum()
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(180.dp)) {
            val width = 26.dp.toPx()
            val gap = if (parts.size > 1) 1.5f else 0f
            var start = -90f
            parts.forEach { (color, value) ->
                val sweep = if (total == 0f) 0f else value / total * 360f
                drawArc(color, start, (sweep - gap).coerceAtLeast(0.3f), false,
                    Offset(width / 2, width / 2), Size(size.width - width, size.height - width),
                    style = Stroke(width))
                start += sweep
            }
        }
        Text(centre, style = MaterialTheme.typography.titleMedium)
    }
}
