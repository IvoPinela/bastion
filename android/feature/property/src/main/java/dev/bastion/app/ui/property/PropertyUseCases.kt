package dev.bastion.app.ui.property

import javax.inject.Inject
import dev.bastion.app.data.property.PropertyRepository
import dev.bastion.app.usecase.property.AddComparableUseCase
import dev.bastion.app.usecase.property.AddCostUseCase
import dev.bastion.app.usecase.property.AddPaymentUseCase
import dev.bastion.app.usecase.property.ApplyRepaymentUseCase
import dev.bastion.app.usecase.property.ChangeLoanConditionsUseCase
import dev.bastion.app.usecase.property.DeleteComparableUseCase
import dev.bastion.app.usecase.property.DeleteCostUseCase
import dev.bastion.app.usecase.property.DeleteDocumentUseCase
import dev.bastion.app.usecase.property.DeleteLoanChangeUseCase
import dev.bastion.app.usecase.property.DeleteLoanUseCase
import dev.bastion.app.usecase.property.DeletePaymentUseCase
import dev.bastion.app.usecase.property.GetPropertyUseCase
import dev.bastion.app.usecase.property.LookupPostalCodeUseCase
import dev.bastion.app.usecase.property.OpenDocumentUseCase
import dev.bastion.app.usecase.property.SaveFinanceUseCase
import dev.bastion.app.usecase.property.SaveLoanUseCase
import dev.bastion.app.usecase.property.SaveProfileUseCase
import dev.bastion.app.usecase.property.SaveRentalUseCase
import dev.bastion.app.usecase.property.SimulateRepaymentUseCase
import dev.bastion.app.usecase.property.UploadDocumentUseCase

/** One use case per thing the person can do on this screen. */
class PropertyUseCases @Inject constructor(repository: PropertyRepository) {
    val get = GetPropertyUseCase(repository)
    val saveProfile = SaveProfileUseCase(repository)
    val saveFinance = SaveFinanceUseCase(repository)
    val lookupPostalCode = LookupPostalCodeUseCase(repository)
    val addCost = AddCostUseCase(repository)
    val deleteCost = DeleteCostUseCase(repository)
    val addPayment = AddPaymentUseCase(repository)
    val deletePayment = DeletePaymentUseCase(repository)
    val addComparable = AddComparableUseCase(repository)
    val deleteComparable = DeleteComparableUseCase(repository)
    val uploadDocument = UploadDocumentUseCase(repository)
    val openDocument = OpenDocumentUseCase(repository)
    val deleteDocument = DeleteDocumentUseCase(repository)
    val saveLoan = SaveLoanUseCase(repository)
    val deleteLoan = DeleteLoanUseCase(repository)
    val changeConditions = ChangeLoanConditionsUseCase(repository)
    val deleteChange = DeleteLoanChangeUseCase(repository)
    val simulateRepayment = SimulateRepaymentUseCase()
    val applyRepayment = ApplyRepaymentUseCase(repository)
    val saveRental = SaveRentalUseCase(repository)
}
