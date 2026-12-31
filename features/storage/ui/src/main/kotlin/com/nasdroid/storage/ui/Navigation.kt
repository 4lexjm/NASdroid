package com.nasdroid.storage.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.navigation.navigation
import com.nasdroid.navigation.BackNavigationScaffold
import com.nasdroid.storage.ui.pools.StorageOverviewScreen

/**
 * Registers a nested navigation graph for the Storage feature.
 */
fun NavGraphBuilder.storageGraph(
    navController: NavController,
    route: String,
    modifier: Modifier = Modifier,
) {
    navigation(startDestination = "pools", route = route) {
        composable("pools") { _ ->
            StorageOverviewScreen(
                onNavigate = { navController.navigate(it) },
                modifier = modifier,
            )
        }
        composable(
            route = "pool/{id}",
            arguments = listOf(
                navArgument("id") {
                    type = NavType.IntType
                    nullable = false
                }
            )
        ) {
            BackNavigationScaffold(
                title = { Text(stringResource(R.string.pool_details_title)) },
                onNavigateBack = { navController.popBackStack() },
                modifier = modifier,
            ) { contentPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(contentPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(stringResource(R.string.pool_details_coming_soon))
                }
            }
        }
    }
}
