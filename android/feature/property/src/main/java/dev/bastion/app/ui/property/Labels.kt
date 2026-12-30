package dev.bastion.app.ui.property

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.bastion.app.domain.property.Condition
import dev.bastion.app.domain.property.Contract
import dev.bastion.app.domain.property.CostKind
import dev.bastion.app.domain.property.DocumentKind
import dev.bastion.app.domain.property.Frequency
import dev.bastion.app.domain.property.PropertyType
import dev.bastion.app.domain.property.RateType
import dev.bastion.app.domain.property.ValueSource
import dev.bastion.feature.property.R

@Composable
internal fun label(type: PropertyType) = stringResource(
    when (type) {
        PropertyType.NOT_SET -> R.string.property_not_set
        PropertyType.APARTMENT -> R.string.property_type_apartment
        PropertyType.HOUSE -> R.string.property_type_house
        PropertyType.LAND -> R.string.property_type_land
        PropertyType.OTHER -> R.string.property_other
    }
)

@Composable
internal fun label(condition: Condition) = stringResource(
    when (condition) {
        Condition.NOT_SET -> R.string.property_not_set
        Condition.NEW -> R.string.property_condition_new
        Condition.GOOD -> R.string.property_condition_good
        Condition.NEEDS_WORK -> R.string.property_condition_needs_work
        Condition.RENOVATING -> R.string.property_condition_renovating
        Condition.RUIN -> R.string.property_condition_ruin
    }
)

@Composable
internal fun label(kind: CostKind) = stringResource(
    when (kind) {
        CostKind.CONDOMINIUM -> R.string.property_cost_condominium
        CostKind.HOME_INSURANCE -> R.string.property_cost_home_insurance
        CostKind.LIFE_INSURANCE -> R.string.property_cost_life_insurance
        CostKind.MORTGAGE -> R.string.property_cost_mortgage
        CostKind.PROPERTY_TAX -> R.string.property_cost_property_tax
        CostKind.WATER -> R.string.property_cost_water
        CostKind.ELECTRICITY -> R.string.property_cost_electricity
        CostKind.GAS -> R.string.property_cost_gas
        CostKind.INTERNET -> R.string.property_cost_internet
        CostKind.OTHER -> R.string.property_other
    }
)

@Composable
internal fun label(frequency: Frequency) = stringResource(
    when (frequency) {
        Frequency.MONTHLY -> R.string.property_monthly
        Frequency.QUARTERLY -> R.string.property_quarterly
        Frequency.YEARLY -> R.string.property_yearly
    }
)

@Composable
internal fun label(kind: DocumentKind) = stringResource(
    when (kind) {
        DocumentKind.CONTRACT -> R.string.property_doc_contract
        DocumentKind.DEED -> R.string.property_doc_deed
        DocumentKind.FLOOR_PLAN -> R.string.property_doc_floor_plan
        DocumentKind.ENERGY_CERTIFICATE -> R.string.property_doc_energy
        DocumentKind.INSURANCE -> R.string.property_doc_insurance
        DocumentKind.OTHER -> R.string.property_doc_other
    }
)

@Composable
internal fun label(type: RateType) = stringResource(
    when (type) {
        RateType.VARIABLE -> R.string.property_rate_variable
        RateType.FIXED -> R.string.property_rate_fixed
    }
)

@Composable
internal fun label(contract: Contract) = stringResource(
    when (contract) {
        Contract.STANDARD -> R.string.property_contract_standard
        Contract.YEARS_5 -> R.string.property_contract_years5
        Contract.YEARS_10 -> R.string.property_contract_years10
        Contract.YEARS_20 -> R.string.property_contract_years20
        Contract.MODERATE -> R.string.property_contract_moderate
    }
)

@Composable
internal fun label(source: ValueSource) = stringResource(
    when (source) {
        ValueSource.YOUR_ESTIMATE -> R.string.property_source_estimate
        ValueSource.SOLD -> R.string.property_source_sold
        ValueSource.REFERENCE -> R.string.property_source_reference
        ValueSource.ASKING -> R.string.property_source_asking
    }
)
