package dev.bastion.app.ui

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.bastion.core.ui.R

enum class ThemeChoice(val label: Int) {
    SYSTEM(R.string.theme_system), LIGHT(R.string.theme_light), DARK(R.string.theme_dark),
}

/** Light, dark or the same as the phone, remembered on this phone. */
object AppTheme {
    private var chosen by mutableStateOf<ThemeChoice?>(null)

    private fun store(context: Context) =
        context.getSharedPreferences("appearance", Context.MODE_PRIVATE)

    fun choice(context: Context): ThemeChoice = chosen ?: store(context).getString("theme", null)
        .let { kept -> ThemeChoice.entries.firstOrNull { it.name == kept } ?: ThemeChoice.SYSTEM }

    fun set(context: Context, choice: ThemeChoice) {
        chosen = choice
        store(context).edit().putString("theme", choice.name).apply()
    }
}

/** The button of a top bar that opens the three choices. */
@Composable
fun ThemeButton() {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) {
        Icon(Icons.Filled.BrightnessMedium, stringResource(R.string.theme_title))
    }
    DropdownMenu(open, onDismissRequest = { open = false }) {
        val current = AppTheme.choice(context)
        ThemeChoice.entries.forEach { choice ->
            DropdownMenuItem(
                text = { Text(stringResource(choice.label)) },
                leadingIcon = { RadioButton(choice == current, onClick = null) },
                onClick = { AppTheme.set(context, choice); open = false },
            )
        }
    }
}
