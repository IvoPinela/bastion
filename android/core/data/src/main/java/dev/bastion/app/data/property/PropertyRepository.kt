package dev.bastion.app.data.property

import dev.bastion.app.data.AppSession
import dev.bastion.app.domain.property.Comparable
import dev.bastion.app.domain.property.DocumentKind
import dev.bastion.app.domain.property.Finance
import dev.bastion.app.domain.property.FixedCost
import dev.bastion.app.domain.property.Loan
import dev.bastion.app.domain.property.LoanChange
import dev.bastion.app.domain.property.Payment
import dev.bastion.app.domain.property.PostalInfo
import dev.bastion.app.domain.property.Profile
import dev.bastion.app.domain.property.Property
import dev.bastion.app.domain.property.Rental
import java.math.BigDecimal

/** Everything recorded about one house as a property. */
interface PropertyRepository {
    suspend fun property(houseId: String): Property

    /** What the works of the house have cost, VAT included. */
    suspend fun worksSpent(houseId: String): BigDecimal

    suspend fun saveFinance(houseId: String, finance: Finance)
    suspend fun saveProfile(houseId: String, profile: Profile)
    suspend fun lookupPostalCode(code: String): PostalInfo

    suspend fun addCost(houseId: String, cost: FixedCost)
    suspend fun deleteCost(houseId: String, costId: String)
    suspend fun addPayment(houseId: String, payment: Payment)
    suspend fun deletePayment(houseId: String, paymentId: String)
    suspend fun addComparable(houseId: String, comparable: Comparable)
    suspend fun deleteComparable(houseId: String, comparableId: String)

    suspend fun addDocument(houseId: String, kind: DocumentKind, name: String, data: ByteArray)

    /** A short-lived address that opens the file, or null when there is none (demo). */
    suspend fun documentUrl(houseId: String, documentId: String): String?
    suspend fun deleteDocument(houseId: String, documentId: String)

    suspend fun loan(houseId: String): Loan?
    suspend fun saveLoan(houseId: String, loan: Loan)
    suspend fun deleteLoan(houseId: String)
    suspend fun loanChanges(houseId: String): List<LoanChange>
    suspend fun addLoanChange(houseId: String, change: LoanChange)
    suspend fun deleteLoanChange(houseId: String, changeId: String)

    suspend fun rental(houseId: String): Rental?
    suspend fun saveRental(houseId: String, rental: Rental)
}

/** The repository of this session: the API when signed in, invented data otherwise. */
fun AppSession.propertyRepository(): PropertyRepository = keep("property") {
    client?.let { ApiPropertyRepository(it) } ?: DemoPropertyRepository()
}
