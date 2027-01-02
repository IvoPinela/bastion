package dev.bastion.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private const val HOLD_MS = 900

/** Acts only after being held: the fill shows how long is left. For what cannot be undone. */
@Composable
fun HoldButton(text: String, onConfirm: () -> Unit, modifier: Modifier = Modifier) {
    val filled = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val confirm by rememberUpdatedState(onConfirm)
    val colors = MaterialTheme.colorScheme
    Box(
        modifier.clip(CircleShape).background(colors.errorContainer)
            .drawBehind {
                drawRect(colors.error, size = Size(size.width * filled.value, size.height))
            }
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    val filling = scope.launch {
                        filled.animateTo(1f, tween(HOLD_MS, easing = LinearEasing))
                        confirm()
                    }
                    tryAwaitRelease()
                    if (filled.value < 1f) filling.cancel()
                    scope.launch { filled.animateTo(0f) }
                })
            }
            // A screen reader cannot hold: its activation counts as the confirmation.
            .semantics { role = Role.Button; onClick { confirm(); true } }
            .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (filled.value > 0.5f) colors.onError else colors.onErrorContainer)
    }
}

/** Grey shapes that breathe where the content will be. */
@Composable
fun Skeleton(modifier: Modifier = Modifier) {
    val alpha by rememberInfiniteTransition(label = "skeleton").animateFloat(
        0.35f, 0.9f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "alpha")
    val color = MaterialTheme.colorScheme.surfaceContainerHighest
    Column(modifier.fillMaxWidth().padding(16.dp).graphicsLayer { this.alpha = alpha },
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(3) { card ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(color)
                .padding(16.dp), Arrangement.spacedBy(10.dp)) {
                listOf(0.5f, 0.9f, if (card == 0) 0.7f else 0.4f).forEach {
                    Box(Modifier.fillMaxWidth(it).height(14.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.outlineVariant))
                }
            }
        }
    }
}

/** A row of tabs whose pill slides to the chosen one. */
@Composable
fun PillTabs(
    options: List<Pair<String, String>>,
    selected: String,
    icons: Map<String, ImageVector> = emptyMap(),
    onSelect: (String) -> Unit,
) {
    // Where each tab is, in pixels: (left, width).
    val places = remember { mutableStateMapOf<String, Pair<Float, Float>>() }
    val density = LocalDensity.current
    val place = places[selected]
    val left by animateDpAsState(with(density) { (place?.first ?: 0f).toDp() },
        spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow), label = "left")
    val wide by animateDpAsState(with(density) { (place?.second ?: 0f).toDp() }, label = "wide")
    val colors = MaterialTheme.colorScheme
    Box(Modifier.horizontalScroll(rememberScrollState())) {
        Box(Modifier.offset(x = left).width(wide).height(48.dp).clip(CircleShape)
            .background(colors.secondaryContainer))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            options.forEach { (key, label) ->
                Row(
                    Modifier.height(48.dp).clip(CircleShape)
                        .onGloballyPositioned {
                            places[key] = it.positionInParent().x to it.size.width.toFloat()
                        }
                        .selectable(key == selected, role = Role.Tab) { onSelect(key) }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    icons[key]?.let { Icon(it, null, Modifier.size(18.dp)) }
                    Text(label, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/** A switch whose thumb squashes while pressed and stretches as it crosses. */
@Composable
fun SquishSwitch(
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val bouncy = spring<androidx.compose.ui.unit.Dp>(Spring.DampingRatioMediumBouncy,
        Spring.StiffnessMediumLow)
    val width by animateDpAsState(if (pressed) 30.dp else 24.dp, bouncy, label = "width")
    val height by animateDpAsState(if (pressed) 20.dp else 24.dp, bouncy, label = "height")
    val at by animateDpAsState(if (checked) 52.dp - 4.dp - width else 4.dp, bouncy, label = "at")
    val colors = MaterialTheme.colorScheme
    Box(
        modifier.size(52.dp, 48.dp).graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .toggleable(checked, touch, null, enabled, Role.Switch, onChange),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.size(52.dp, 32.dp).clip(CircleShape)
            .background(if (checked) colors.primary else colors.surfaceContainerHighest))
        Box(Modifier.offset(x = at).size(width, height).clip(CircleShape)
            .background(if (checked) colors.onPrimary else colors.outline))
    }
}

/** The button leans towards the finger and springs back when it lifts. */
fun Modifier.magnetic(strength: Float = 0.12f): Modifier = composed {
    val pull = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val scope = rememberCoroutineScope()
    graphicsLayer { translationX = pull.value.x; translationY = pull.value.y }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var finger = down.position
                while (true) {
                    val towards = (finger - Offset(size.width / 2f, size.height / 2f)) * strength
                    scope.launch { pull.animateTo(towards, spring()) }
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                    if (change == null || !change.pressed) break
                    finger = change.position
                }
                scope.launch {
                    pull.animateTo(Offset.Zero, spring(Spring.DampingRatioMediumBouncy))
                }
            }
        }
}
