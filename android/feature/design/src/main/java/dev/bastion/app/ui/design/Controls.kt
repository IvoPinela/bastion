package dev.bastion.app.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.bastion.feature.design.R

/** [turn] receives the angle to add, or null to go back to the start. */
@Composable
internal fun TurnButtons(turn: (Double?) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        IconButton(onClick = { turn(-TURN_STEP) }) {
            Icon(Icons.AutoMirrored.Filled.RotateLeft, stringResource(R.string.design_turn_left))
        }
        IconButton(onClick = { turn(null) }) {
            Icon(Icons.Filled.RestartAlt, stringResource(R.string.design_turn_reset))
        }
        IconButton(onClick = { turn(TURN_STEP) }) {
            Icon(Icons.AutoMirrored.Filled.RotateRight, stringResource(R.string.design_turn_right))
        }
    }
}

/** A button that opens a list to choose from. */
@Composable
internal fun <T> Choice(
    label: String,
    options: List<T>,
    name: @Composable (T) -> String,
    onPick: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }) {
            Text(label)
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(name(option)) },
                    onClick = {
                        open = false
                        onPick(option)
                    },
                )
            }
        }
    }
}

/** Colours to tap. The chosen one has a tick, so colour is not the only signal. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Swatches(chosen: String, onPick: (String) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SWATCHES.forEach { (hex, nameRes) ->
            val here = hex.equals(chosen, ignoreCase = true)
            val color = colorOf(hex)
            val name = stringResource(nameRes)
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(color)
                    .border(
                        if (here) 3.dp else 1.dp,
                        if (here) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outline,
                        CircleShape,
                    )
                    .selectable(selected = here, onClick = { onPick(hex) })
                    .semantics { contentDescription = name },
                contentAlignment = Alignment.Center,
            ) {
                if (here) {
                    Icon(
                        Icons.Filled.Check, contentDescription = null,
                        tint = if (color.luminance() > 0.25f) Color.Black else Color.White,
                    )
                }
            }
        }
    }
}
