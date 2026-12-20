package com.nasdroid.storage.ui.pools.overview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nasdroid.design.MaterialThemeExt
import com.nasdroid.storage.logic.pool.PoolOverview
import com.nasdroid.storage.ui.R
import org.koin.androidx.compose.koinViewModel

/**
 * Displays an overview of all storage pools on the server.
 */
@Composable
fun PoolsScreen(
    onShowDetails: (poolId: Int) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    viewModel: PoolsViewModel = koinViewModel(),
) {
    val isLoading by viewModel.isLoading.collectAsState()
    val hasError by viewModel.hasError.collectAsState()
    val pools by viewModel.pools.collectAsState()

    when {
        isLoading && pools.isEmpty() -> {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .padding(contentPadding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
        }
        hasError && pools.isEmpty() -> {
            Column(
                modifier = modifier
                    .fillMaxSize()
                    .padding(contentPadding),
                verticalArrangement = Arrangement.spacedBy(
                    space = MaterialThemeExt.paddings.medium,
                    alignment = Alignment.CenterVertically,
                ),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.storage_load_error))
                Button(onClick = viewModel::refresh) {
                    Text(stringResource(R.string.storage_retry))
                }
            }
        }
        else -> {
            PoolsList(
                onShowDetails = onShowDetails,
                pools = pools,
                modifier = modifier,
                contentPadding = contentPadding,
            )
        }
    }
}

/**
 * Displays a list of [PoolOverview]s.
 */
@Composable
fun PoolsList(
    onShowDetails: (poolId: Int) -> Unit,
    pools: List<PoolOverview>,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        items(
            items = pools,
            key = { it.id }
        ) { pool ->
            PoolCard(
                pool = pool,
                onShowDetails = { onShowDetails(pool.id) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
