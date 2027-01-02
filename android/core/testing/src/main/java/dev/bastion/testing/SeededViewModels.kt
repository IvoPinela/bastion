package dev.bastion.testing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory

/**
 * Holds ViewModels built by a test over demo repositories. Provided as
 * `LocalViewModelStoreOwner`, a screen's `hiltViewModel(key)` finds the one with
 * the same key, so no Hilt graph is needed.
 */
class SeededViewModels : ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()

    inline fun <reified T : ViewModel> seed(key: String, crossinline create: () -> T): T =
        ViewModelProvider(this, viewModelFactory { initializer { create() } })[key, T::class.java]
}
