package dev.bastion.app.ui.detail

import dev.bastion.app.ui.FloatCard
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.bastion.feature.tenantdetail.R
import dev.bastion.app.domain.Person
import java.time.LocalDate

@Composable
internal fun PeopleTab(state: DetailState.Content, today: LocalDate, contact: ContactActions,
                       onDelete: (Person) -> Unit) {
    val tenant = state.tenant
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = LIST_PADDING,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (tenant.phone.isNotBlank() || tenant.email.isNotBlank()) {
            item {
                Section(stringResource(R.string.detail_contract_contact)) {
                    Text(tenant.name)
                    ContactButtons(tenant.phone, tenant.email, contact)
                }
            }
        }
        if (state.people.isEmpty()) {
            item { Text(stringResource(R.string.detail_no_people)) }
        }
        items(state.people) { person ->
            FloatCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    CardHeader(person.name, person.relation, onDelete = { onDelete(person) })
                    Figure(
                        stringResource(R.string.detail_age),
                        person.age(today)?.let { stringResource(R.string.detail_years, it) }
                            ?: stringResource(R.string.detail_not_said),
                    )
                    if (person.phone.isBlank() && person.email.isBlank()) {
                        Text(stringResource(R.string.detail_no_contacts))
                    }
                    ContactButtons(person.phone, person.email, contact)
                }
            }
        }
    }
}
