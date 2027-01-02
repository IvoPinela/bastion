package dev.bastion.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp

private val CORNER = 20.dp

/** A soft shadow only outside the card, so it does not darken the see-through inside. */
private fun Modifier.floating() = drawBehind {
    val corner = CORNER.toPx()
    val inside = Path().apply {
        addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(corner)))
    }
    clipPath(inside, ClipOp.Difference) {
        for (step in 1..8) {
            val spread = step.dp.toPx()
            translate(-spread / 2, spread / 2) {
                drawRoundRect(Color.Black.copy(alpha = 0.015f),
                    size = size.copy(size.width + spread, size.height + spread / 2),
                    cornerRadius = CornerRadius(corner + spread))
            }
        }
    }
}

/** A card that seems to float over the background, which shows through a little. */
@Composable
fun FloatCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(CORNER)
    val fill = colors.surfaceContainerHigh.copy(alpha = 0.72f)
    val edge = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.55f))
    val body: @Composable () -> Unit = { Column(content = content) }
    if (onClick == null) {
        Surface(modifier.floating(), shape, fill, colors.onSurface, border = edge, content = body)
    } else {
        Surface(onClick, modifier.floating(), shape = shape, color = fill,
            contentColor = colors.onSurface, border = edge, content = body)
    }
}
