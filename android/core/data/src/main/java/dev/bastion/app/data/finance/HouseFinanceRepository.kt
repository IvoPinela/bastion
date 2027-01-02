package dev.bastion.app.data.finance

import dev.bastion.app.domain.finance.PriceReference
import dev.bastion.app.domain.finance.Comparable
import dev.bastion.app.domain.finance.CondoWork
import dev.bastion.app.domain.finance.ExpenseRow
import dev.bastion.app.domain.finance.Factors
import dev.bastion.app.domain.finance.Finance
import dev.bastion.app.domain.finance.Loan
import dev.bastion.app.domain.finance.PropertyData
import dev.bastion.app.domain.finance.Rental
import dev.bastion.app.domain.finance.SimilarAnswer

/** The figures of one house that the money screens use. Calls may throw RepositoryException. */
interface HouseFinanceRepository {
    val isDemo: Boolean

    suspend fun property(houseId: String): PropertyData
    suspend fun saveFinance(houseId: String, finance: Finance)
    suspend fun loan(houseId: String): Loan?
    suspend fun rental(houseId: String): Rental?
    suspend fun saveRental(houseId: String, rental: Rental)
    suspend fun expenses(houseId: String): List<ExpenseRow>

    suspend fun factors(houseId: String): Factors
    suspend fun saveFactors(houseId: String, factors: Factors)
    suspend fun condoWorks(houseId: String): List<CondoWork>
    suspend fun addCondoWork(houseId: String, work: CondoWork)
    suspend fun deleteCondoWork(houseId: String, workId: String)

    suspend fun addComparable(houseId: String, comparable: Comparable)
    suspend fun deleteComparable(houseId: String, comparableId: String)
    suspend fun similar(houseId: String, operation: String, force: Boolean): SimilarAnswer

    suspend fun priceReference(houseId: String): PriceReference
}
