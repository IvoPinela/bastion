package dev.bastion.app.ui.detail

import androidx.annotation.StringRes
import dev.bastion.feature.tenantdetail.R
import dev.bastion.app.domain.Cause
import dev.bastion.app.domain.EventKind
import dev.bastion.app.domain.Payer

@get:StringRes
val Cause.label: Int
    get() = when (this) {
        Cause.NOT_SAID -> R.string.detail_cause_not_said
        Cause.WEAR -> R.string.detail_cause_wear
        Cause.DAMAGE -> R.string.detail_cause_damage
        Cause.ACCIDENT -> R.string.detail_cause_accident
        Cause.BUILDING -> R.string.detail_cause_building
        Cause.OTHER -> R.string.detail_cause_other
    }

@get:StringRes
val Payer.label: Int
    get() = when (this) {
        Payer.OWNER -> R.string.detail_payer_owner
        Payer.TENANT -> R.string.detail_payer_tenant
        Payer.DEPOSIT -> R.string.detail_payer_deposit
        Payer.INSURANCE -> R.string.detail_payer_insurance
    }

@get:StringRes
val EventKind.label: Int
    get() = when (this) {
        EventKind.PAYMENT -> R.string.detail_kind_payment
        EventKind.REPAIR -> R.string.detail_kind_repair
        EventKind.CONTACT -> R.string.detail_kind_contact
        EventKind.NOTE -> R.string.detail_kind_note
    }
