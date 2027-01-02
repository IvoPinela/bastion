package dev.bastion.app.ui.property

import dev.bastion.app.ui.Wanted
import dev.bastion.app.ui.HouseMap
import androidx.compose.runtime.remember
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.bastion.app.domain.property.DocumentKind
import dev.bastion.app.domain.property.Profile
import dev.bastion.app.domain.property.PropertyType
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.money
import dev.bastion.app.usecase.property.PropertyOverview
import dev.bastion.feature.property.R
import java.time.LocalDate

/** A warning when the energy certificate has run out or runs out this year or next. */
@Composable
internal fun CertificateNotice(profile: Profile) {
    val until = profile.certificateUntil() ?: return
    val year = LocalDate.now().year
    if (until > year + 1) return
    Warning(
        stringResource(
            if (until < year) R.string.property_certificate_expired
            else R.string.property_certificate_expires,
            until,
        )
    )
}

private val POSTAL_CODE = Regex("""\b\d{4}-\d{3}\b""")

@Composable
internal fun HouseTab(overview: PropertyOverview, busy: Boolean, model: PropertyViewModel) {
    val houseName = stringResource(R.string.property_this_house)
    val profile = overview.property.profile
    val documents = overview.property.documents
    val context = LocalContext.current
    var kind by rememberSaveable { mutableStateOf(DocumentKind.CONTRACT) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val app = context.applicationContext
            model.upload(kind) { readDocument(app, uri) }
        }
    }

    TabColumn {
        item {
            Section(stringResource(R.string.property_about)) {
                val type = if (profile.type == PropertyType.NOT_SET) "" else label(profile.type)
                val what = listOf(type, profile.typology).filter { it.isNotEmpty() }
                    .joinToString(" ")
                Figure(stringResource(R.string.property_type), what.ifEmpty { "-" })
                Figure(stringResource(R.string.property_build_year),
                    if (profile.buildYear == 0) "-" else profile.buildYear.toString())
                Figure(stringResource(R.string.property_age),
                    profile.age(LocalDate.now())?.toString() ?: "-")
                Figure(stringResource(R.string.property_condition), label(profile.condition))
                val until = profile.certificateUntil()
                var energy = profile.energyClass.ifEmpty { "-" }
                if (until != null) {
                    energy += " " + stringResource(R.string.property_valid_until, until)
                }
                Figure(stringResource(R.string.property_energy_class), energy)
                Muted(stringResource(R.string.property_address))
                Text(profile.place.ifEmpty { "-" })
                Figure(stringResource(R.string.property_municipality),
                    profile.municipality.ifEmpty { "-" })
                Figure(stringResource(R.string.property_district), profile.district.ifEmpty { "-" })
                if (profile.appraisalValue.signum() != 0) {
                    val day = profile.appraisalDate?.let { " (${dateText(it)})" }.orEmpty()
                    Figure(stringResource(R.string.property_last_appraisal),
                        money(profile.appraisalValue) + day)
                }
                CertificateNotice(profile)
                if (profile.place.isNotEmpty()) {
                    OutlinedButton(
                        onClick = {
                            if (!context.view("geo:0,0?q=" + Uri.encode(profile.mapQuery))) {
                                model.notify(R.string.property_no_app)
                            }
                        },
                        Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.Map, null)
                        Text(stringResource(R.string.property_show_map))
                    }
                }
                Button(onClick = { model.show(Dialog.EditProfile) }, Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Edit, null)
                    Text(stringResource(R.string.property_edit_details))
                }
            }
        }
        item {
            val wanted = remember(overview.property) {
                listOfNotNull(profile.postalCode.takeIf { it.isNotEmpty() }
                    ?.let { Wanted(houseName, it, true) }) +
                    overview.property.comparables.mapNotNull { other ->
                        POSTAL_CODE.find(other.location)
                            ?.let { Wanted(other.description, it.value, false) }
                    }
            }
            HouseMap(wanted, model::locate)
        }
        item {
            Section(stringResource(R.string.property_documents)) {
                if (documents.isEmpty()) Muted(stringResource(R.string.property_documents_empty))
                documents.forEach { document ->
                    val title = label(document.kind)
                    val text = "$title: ${document.name}"
                    ItemRow(title, document.name, { model.deleteDocument(document, text) }) {
                        IconButton(onClick = { model.openDocument(document) }) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew,
                                stringResource(R.string.property_open_item, text))
                        }
                    }
                }
                Choice(stringResource(R.string.property_document_kind), kind,
                    DocumentKind.entries, { label(it) }) { kind = it }
                Button(
                    onClick = { picker.launch(arrayOf("application/pdf", "image/*")) },
                    Modifier.fillMaxWidth(),
                    enabled = !busy,
                ) {
                    Icon(Icons.Filled.UploadFile, null)
                    Text(stringResource(R.string.property_upload))
                }
            }
        }
    }
}
