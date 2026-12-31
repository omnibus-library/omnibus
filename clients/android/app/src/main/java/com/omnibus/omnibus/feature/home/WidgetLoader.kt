package com.omnibus.omnibus.feature.home

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Where one widget's data stands. */
sealed interface WidgetState<out T> {

    /** Nothing to show yet. */
    data object Loading : WidgetState<Nothing>

    /** The data to show, which may be the last good copy while a fresh one loads. */
    data class Loaded<T>(val value: T) : WidgetState<T>

    /** The load failed and there is no earlier copy to show. */
    data object Failed : WidgetState<Nothing>
}

/** This state with a loaded value turned into another by [transform], and Loading and Failed as they are. */
fun <T, R> WidgetState<T>.map(transform: (T) -> R): WidgetState<R> = when (this) {
    WidgetState.Loading -> WidgetState.Loading
    WidgetState.Failed -> WidgetState.Failed
    is WidgetState.Loaded -> WidgetState.Loaded(transform(value))
}

/**
 * One widget's cache-first loader: it shows [cached] at once when there is one, loads in [scope], and keeps the last good
 * value when a load fails, so one widget's trouble never reaches another.
 *
 * @param load Loads the data, or answers null when it can't.
 */
class WidgetLoader<T : Any>(
    private val scope: CoroutineScope,
    cached: T?,
    private val load: suspend () -> T?,
) {
    private val _state = MutableStateFlow<WidgetState<T>>(cached?.let { WidgetState.Loaded(it) } ?: WidgetState.Loading)

    /** The widget's state. */
    val state: StateFlow<WidgetState<T>> = _state.asStateFlow()

    private var job: Job? = null

    init {
        retry()
    }

    /** Loads again, showing Loading first when the last load failed. Ignored while a load is in flight. */
    fun retry() {
        if (job?.isActive == true) return
        _state.update { if (it is WidgetState.Failed) WidgetState.Loading else it }
        job = scope.launch {
            val value = load()
            _state.update { current ->
                when {
                    value != null -> WidgetState.Loaded(value)
                    current is WidgetState.Loaded -> current
                    else -> WidgetState.Failed
                }
            }
        }
    }
}
