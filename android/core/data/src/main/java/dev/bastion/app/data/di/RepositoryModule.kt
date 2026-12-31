package dev.bastion.app.data.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ViewModelComponent
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.bastion.app.data.AgendaRepository
import dev.bastion.app.data.ApiAgendaRepository
import dev.bastion.app.data.DemoAgendaRepository
import dev.bastion.app.data.Repository
import dev.bastion.app.data.SessionManager
import dev.bastion.app.data.design.ApiDesignRepository
import dev.bastion.app.data.design.DemoDesignRepository
import dev.bastion.app.data.design.DesignRepository
import dev.bastion.app.data.finance.ApiBudgetRepository
import dev.bastion.app.data.finance.ApiHouseFinanceRepository
import dev.bastion.app.data.finance.BudgetRepository
import dev.bastion.app.data.finance.DemoBudgetRepository
import dev.bastion.app.data.finance.DemoHouseFinanceRepository
import dev.bastion.app.data.finance.DemoMarketRepository
import dev.bastion.app.data.finance.HouseFinanceRepository
import dev.bastion.app.data.finance.HttpMarketRepository
import dev.bastion.app.data.finance.MarketRepository
import dev.bastion.app.data.property.PropertyRepository
import dev.bastion.app.data.property.propertyRepository
import dev.bastion.app.data.security.SecurityRepository
import dev.bastion.app.data.security.securityRepository
import dev.bastion.app.data.works.ApiWorksRepository
import dev.bastion.app.data.works.DemoWorksRepository
import dev.bastion.app.data.works.WorksRepository
import java.io.File

/** Real data when signed in, invented data in the demo; one of each per session. */
@Module
@InstallIn(ViewModelComponent::class)
object RepositoryModule {
    @Provides
    fun tenants(manager: SessionManager): Repository = manager.require().tenants

    @Provides
    fun property(manager: SessionManager): PropertyRepository =
        manager.require().propertyRepository()

    @Provides
    fun security(manager: SessionManager): SecurityRepository =
        manager.require().securityRepository()

    @Provides
    fun design(manager: SessionManager): DesignRepository = manager.require().let { session ->
        session.keep("design") {
            session.client?.let { ApiDesignRepository(it) } ?: DemoDesignRepository()
        }
    }

    @Provides
    fun agenda(manager: SessionManager): AgendaRepository = manager.require().let { session ->
        session.keep("agenda") {
            session.client?.let { ApiAgendaRepository(it) } ?: DemoAgendaRepository()
        }
    }

    @Provides
    fun works(manager: SessionManager): WorksRepository = manager.require().let { session ->
        session.keep("works") {
            session.client?.let { ApiWorksRepository(it) } ?: DemoWorksRepository()
        }
    }

    @Provides
    fun budget(manager: SessionManager): BudgetRepository = manager.require().let { session ->
        session.keep("finance-budget") {
            session.client?.let { ApiBudgetRepository(it) } ?: DemoBudgetRepository()
        }
    }

    @Provides
    fun houseFinance(manager: SessionManager): HouseFinanceRepository =
        manager.require().let { session ->
            session.keep("finance-house") {
                session.client?.let { ApiHouseFinanceRepository(it) }
                    ?: DemoHouseFinanceRepository()
            }
        }

    @Provides
    fun market(manager: SessionManager, @ApplicationContext context: Context): MarketRepository =
        manager.require().let { session ->
            session.keep("finance-market") {
                if (session.isDemo) DemoMarketRepository()
                else HttpMarketRepository(File(context.cacheDir, "finance_news.json"))
            }
        }
}
