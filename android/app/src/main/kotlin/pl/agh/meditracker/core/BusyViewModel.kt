package pl.agh.meditracker.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** ViewModel z jedną operacją naraz: [busy] blokuje przyciski i pokazuje postęp, [error] trafia na ekran. */
abstract class BusyViewModel<E : Any>(private val unexpected: E) : ViewModel() {
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<E?>(null)
        protected set

    /** Nic nie robi, gdy poprzednia operacja trwa. Wyjątek spoza API kończy się [onException] (domyślnie błąd [unexpected]). */
    protected open fun launchOp(onException: () -> Unit = { error = unexpected }, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onException()
            } finally {
                busy = false
            }
        }
    }
}
