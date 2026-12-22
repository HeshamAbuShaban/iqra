@file:JvmName("ViewModelKt")

package androidx.lifecycle

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import sim.Clock

open class ViewModel {
    internal val scope = CoroutineScope(SupervisorJob() + Clock)
    protected open fun onCleared() {}
    fun clear() {
        onCleared()
        scope.cancel()
    }
}

open class AndroidViewModel(private val application: Application) : ViewModel() {
    @Suppress("UNCHECKED_CAST")
    open fun <T : Application> getApplication(): T = application as T
}

val ViewModel.viewModelScope: CoroutineScope get() = scope
