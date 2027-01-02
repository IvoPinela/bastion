package dev.bastion.app.ui.security

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Dangerous
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.FolderShared
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.bastion.app.domain.security.Device
import dev.bastion.app.domain.security.deviceScore
import dev.bastion.app.domain.security.exposure
import dev.bastion.app.domain.security.scoreLevel
import dev.bastion.app.ui.Aqua
import dev.bastion.app.ui.Blue
import dev.bastion.app.ui.Badge
import dev.bastion.app.ui.Green
import dev.bastion.app.ui.Grey
import dev.bastion.app.ui.Orange
import dev.bastion.app.ui.Red
import dev.bastion.app.ui.Ring
import dev.bastion.app.ui.Violet
import dev.bastion.app.ui.Yellow
import dev.bastion.feature.security.R

private const val MAX_SCORES = 12

private fun levelColor(level: String) = when (level) {
    "good" -> Green
    "attention" -> Yellow
    else -> Red
}

private fun levelIcon(level: String) = when (level) {
    "good" -> Icons.Filled.CheckCircle
    "attention" -> Icons.Filled.Warning
    else -> Icons.Filled.Dangerous
}

private fun levelName(level: String) = when (level) {
    "good" -> R.string.security_score_good
    "attention" -> R.string.security_score_attention
    else -> R.string.security_score_danger
}

@Composable
internal fun ScoreCard(devices: List<Device>) {
    if (devices.isEmpty()) return
    val scored = devices.map { deviceScore(it) to it.label }
        .sortedWith(compareBy<Pair<Int, String>> { it.first }.thenBy { it.second })
    val average = Math.round(scored.map { it.first }.average()).toInt()
    Section(stringResource(R.string.security_score_title)) {
        val level = scoreLevel(average)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(levelIcon(level), null, tint = levelColor(level))
            Text("$average/100 · ${stringResource(levelName(level))}",
                style = MaterialTheme.typography.titleLarge)
        }
        scored.take(MAX_SCORES).forEach { (score, name) ->
            val own = scoreLevel(score)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(levelIcon(own), null, tint = levelColor(own))
                Text(name, Modifier.weight(1f))
                Text("$score · ${stringResource(levelName(own))}")
            }
            LinearProgressIndicator(progress = { score / 100f }, modifier = Modifier.fillMaxWidth(),
                color = levelColor(own))
        }
        Muted(stringResource(R.string.security_score_note))
    }
}

private fun groupName(group: String) = when (group) {
    "remote" -> R.string.security_open_remote
    "files" -> R.string.security_open_files
    "web" -> R.string.security_open_web
    "data" -> R.string.security_open_data
    "smart" -> R.string.security_open_smart
    else -> R.string.security_open_other
}

private fun groupIcon(group: String) = when (group) {
    "remote" -> Icons.Filled.SettingsRemote
    "files" -> Icons.Filled.FolderShared
    "web" -> Icons.Filled.Language
    "data" -> Icons.Filled.Storage
    "smart" -> Icons.Filled.Sensors
    else -> Icons.Filled.MoreHoriz
}

private fun groupColor(group: String) = when (group) {
    "remote" -> Red
    "files" -> Orange
    "web" -> Blue
    "data" -> Violet
    "smart" -> Aqua
    else -> Grey
}

@Composable
internal fun ExposureCard(devices: List<Device>) {
    val found = exposure(devices)
    if (found.isEmpty()) return
    Section(stringResource(R.string.security_open_title)) {
        Ring(found.map { groupColor(it.group) to it.ports.toFloat() },
            found.sumOf { it.ports }.toString())
        found.forEach {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Badge(groupIcon(it.group), groupColor(it.group))
                Text(stringResource(groupName(it.group)), Modifier.weight(1f))
                Text(stringResource(R.string.security_open_count, it.ports, it.devices))
            }
        }
    }
}
