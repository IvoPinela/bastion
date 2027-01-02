package dev.bastion.app.ui.home

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.bastion.app.data.NotifyPrefs
import dev.bastion.app.domain.NotifyKind
import dev.bastion.app.ui.FloatCard
import dev.bastion.feature.home.R

private fun label(kind: NotifyKind) = when (kind) {
    NotifyKind.RENT -> R.string.notify_on_rent
    NotifyKind.IMI -> R.string.notify_on_imi
    NotifyKind.INSURANCE -> R.string.notify_on_insurance
    NotifyKind.LIMITS -> R.string.notify_on_limits
    NotifyKind.DEADLINES -> R.string.notify_on_deadlines
    NotifyKind.NETWORK -> R.string.notify_on_network
    NotifyKind.HOMES -> R.string.notify_on_homes
    NotifyKind.STATEMENTS -> R.string.notify_on_statements
}

@Composable
private fun Choice(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f))
        Switch(checked, null)
    }
}

@Composable
internal fun NotifySettings() {
    val context = LocalContext.current
    val prefs = remember { NotifyPrefs(context.applicationContext) }
    val manager = remember { context.getSystemService(NotificationManager::class.java) }
    var on by remember { mutableStateOf(prefs.enabled()) }
    var amount by remember { mutableStateOf(prefs.amountOnWidget) }
    var allowed by remember { mutableStateOf(manager.areNotificationsEnabled()) }
    // The permission may be changed in the system settings while away.
    LifecycleResumeEffect(Unit) {
        allowed = manager.areNotificationsEnabled()
        onPauseOrDispose {}
    }

    fun openSettings() = context.startActivity(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
    )
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = manager.areNotificationsEnabled()
        // Refused before: Android no longer asks, only the settings can change it.
        if (!it) openSettings()
    }

    FloatCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.notify_settings),
                style = MaterialTheme.typography.titleMedium)
            if (!allowed) {
                Text(stringResource(R.string.notify_blocked),
                    color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = {
                    if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else openSettings()
                }) { Text(stringResource(R.string.notify_allow)) }
            }
            NotifyKind.entries.forEach { kind ->
                Choice(stringResource(label(kind)), kind in on) {
                    prefs.set(kind, it)
                    on = prefs.enabled()
                }
            }
            Text(stringResource(R.string.notify_note), style = MaterialTheme.typography.bodySmall)
            Choice(stringResource(R.string.widget_show_amount), amount) {
                prefs.amountOnWidget = it
                amount = it
            }
        }
    }
}
