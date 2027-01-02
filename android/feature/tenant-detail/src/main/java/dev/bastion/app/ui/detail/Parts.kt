package dev.bastion.app.ui.detail

import dev.bastion.app.ui.FloatCard
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.bastion.feature.tenantdetail.R

/** Leaves room under a list for the add button. */
internal val LIST_PADDING = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 96.dp)

@Composable
internal fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    FloatCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
internal fun Figure(label: String, value: String, strong: Boolean = false) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontWeight = if (strong) FontWeight.Bold else FontWeight.Normal)
    }
}

/** A labelled value with a bar; [fraction] goes from 0 to 1. */
@Composable
internal fun Bar(label: String, value: String, fraction: Float) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Figure(label, value)
        val shape = RoundedCornerShape(4.dp)
        Box(
            Modifier.fillMaxWidth().height(8.dp).clip(shape)
                .background(MaterialTheme.colorScheme.outlineVariant),
        ) {
            Box(
                Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(8.dp).clip(shape)
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
    }
}

@Composable
internal fun ContactButtons(phone: String, email: String, contact: ContactActions) {
    if (phone.isNotBlank()) {
        TextButton(onClick = { contact.dial(phone) }) {
            Icon(Icons.Filled.Phone, stringResource(R.string.detail_phone),
                Modifier.padding(end = 8.dp))
            Text(phone)
        }
    }
    if (email.isNotBlank()) {
        TextButton(onClick = { contact.mail(email) }) {
            Icon(Icons.Filled.Email, stringResource(R.string.detail_email),
                Modifier.padding(end = 8.dp))
            Text(email)
        }
    }
}

@Composable
internal fun CardHeader(title: String, subtitle: String, onDelete: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, stringResource(R.string.detail_delete))
            }
        }
    }
}
