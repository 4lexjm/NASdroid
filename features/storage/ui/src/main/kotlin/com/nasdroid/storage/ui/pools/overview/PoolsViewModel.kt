package com.nasdroid.storage.ui.pools.overview

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nasdroid.storage.logic.pool.GetPoolOverviews
import com.nasdroid.storage.logic.pool.PoolOverview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Fetches and exposes data used for displaying a list of storage pools.
 */
class PoolsViewModel(
    private val getPoolOverviews: GetPoolOverviews
) : ViewModel() {

    private val _isLoading = MutableStateFlow(false)

    /**
     * Whether the ViewModel is currently loading data.
     */
    val isLoading: StateFlow<Boolean> = _isLoading

    private val _hasError = MutableStateFlow(false)

    /**
     * Whether the last pool loading attempt failed.
     */
    val hasError: StateFlow<Boolean> = _hasError

    private val _pools = MutableStateFlow<List<PoolOverview>>(emptyList())

    /**
     * A list of [PoolOverview]s to display.
     */
    val pools: StateFlow<List<PoolOverview>> = _pools

    init {
        refresh()
    }

    /**
     * Refresh the pool list.
     */
    fun refresh() {
        _isLoading.value = true
        _hasError.value = false
        viewModelScope.launch {
            val result = getPoolOverviews()
            result.fold(
                onSuccess = { loadedPools ->
                    _pools.value = loadedPools
                },
                onFailure = {
                    _hasError.value = true
                },
            )
            _isLoading.value = false
        }
    }
}
