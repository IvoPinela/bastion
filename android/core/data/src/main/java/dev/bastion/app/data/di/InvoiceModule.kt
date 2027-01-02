package dev.bastion.app.data.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ViewModelComponent
import dev.bastion.app.data.SessionManager
import dev.bastion.app.data.works.ApiInvoiceReader
import dev.bastion.app.data.works.DemoInvoiceReader
import dev.bastion.app.data.works.InvoiceReader

@Module
@InstallIn(ViewModelComponent::class)
object InvoiceModule {
    @Provides
    fun invoices(manager: SessionManager): InvoiceReader =
        manager.require().client?.let { ApiInvoiceReader(it) } ?: DemoInvoiceReader()
}
