package dev.bastion.app.ui.works

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.bastion.app.domain.property.Profile
import dev.bastion.app.domain.property.isPostalCode
import dev.bastion.app.domain.works.MAX_NAME
import dev.bastion.app.domain.works.parseBudget
import dev.bastion.feature.works.R

/** A new house: its name and, if wanted, where it is and its condominium. */
@Composable
internal fun NewHouseDialog(model: WorksViewModel, state: WorksState, error: String?) {
    var name by rememberSaveable { mutableStateOf("") }
    var budget by rememberSaveable { mutableStateOf("") }
    var postal by rememberSaveable { mutableStateOf("") }
    var address by rememberSaveable { mutableStateOf("") }
    var city by rememberSaveable { mutableStateOf("") }
    var municipality by rememberSaveable { mutableStateOf("") }
    var district by rememberSaveable { mutableStateOf("") }
    var condominium by rememberSaveable { mutableStateOf("") }
    var pressed by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.postal) {
        state.postal?.let {
            city = it.city
            municipality = it.municipality
            district = it.district
        }
    }

    val amount = parseBudget(budget)
    val monthly = parseBudget(condominium)
    val code = postal.trim()
    val codeOk = code.isEmpty() || isPostalCode(code)

    AlertDialog(
        onDismissRequest = model::dismiss,
        title = { Text(stringResource(R.string.works_new_house)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Line(R.string.works_house_name, name, { name = it.take(MAX_NAME) },
                    wrong = pressed && name.isBlank())
                Line(R.string.works_house_budget, budget, { budget = it.take(20) },
                    wrong = pressed && amount == null, keyboard = KeyboardType.Decimal)
                Line(R.string.works_house_postal, postal, { postal = it.take(8) },
                    wrong = pressed && !codeOk)
                OutlinedButton(
                    onClick = { model.findPostalCode(code) },
                    Modifier.fillMaxWidth(),
                    enabled = isPostalCode(code) && !state.searchingPostal,
                ) { Text(stringResource(R.string.works_house_find_postal)) }
                state.postalError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                state.postal?.streets.orEmpty().take(6).forEach { street ->
                    TextButton(onClick = { address = street }) { Text(street) }
                }
                Line(R.string.works_house_street, address, { address = it.take(300) })
                Line(R.string.works_house_city, city, { city = it.take(200) })
                Line(R.string.works_house_municipality, municipality,
                    { municipality = it.take(200) })
                Line(R.string.works_house_district, district, { district = it.take(200) })
                Line(R.string.works_house_condominium, condominium,
                    { condominium = it.take(20) },
                    wrong = pressed && monthly == null, keyboard = KeyboardType.Decimal)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !state.busy,
                onClick = {
                    pressed = true
                    if (name.isNotBlank() && amount != null && monthly != null && codeOk) {
                        val place = Profile(
                            address = address.trim(), postalCode = code, city = city.trim(),
                            municipality = municipality.trim(), district = district.trim(),
                        )
                        model.saveNewHouse(name, amount, place, monthly)
                    }
                },
            ) { Text(stringResource(R.string.works_house_save)) }
        },
        dismissButton = {
            TextButton(enabled = !state.busy, onClick = model::dismiss) {
                Text(stringResource(R.string.works_house_cancel))
            }
        },
    )
}

@Composable
private fun Line(
    label: Int,
    value: String,
    change: (String) -> Unit,
    wrong: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Text,
) {
    OutlinedTextField(
        value, change, Modifier.fillMaxWidth(), label = { Text(stringResource(label)) },
        isError = wrong, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
    )
}
