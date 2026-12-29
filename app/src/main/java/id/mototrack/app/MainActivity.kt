package id.mototrack.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import id.mototrack.app.data.preferences.UserSettings
import id.mototrack.app.service.TrackingStateHolder
import id.mototrack.app.ui.screens.HomeTrackingScreen
import id.mototrack.app.ui.screens.RideDetailScreen
import id.mototrack.app.ui.screens.RideHistoryScreen
import id.mototrack.app.ui.screens.SettingsScreen
import id.mototrack.app.ui.theme.MotoColors
import id.mototrack.app.ui.theme.MotoTrackTheme
import kotlinx.coroutines.launch

private data class BottomTab(
    val route: String,
    val label: String,
    val icon: ImageVector
)

private val mainTabs = listOf(
    BottomTab("home", "Lacak", Icons.Rounded.TwoWheeler),
    BottomTab("history", "Riwayat", Icons.Rounded.History),
    BottomTab("settings", "Pengaturan", Icons.Rounded.Settings)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as MotoTrackApp

        setContent {
            MotoTrackTheme {
                val navController = rememberNavController()
                val snackbarHostState = remember { SnackbarHostState() }
                val scope = rememberCoroutineScope()

                val trackingState by TrackingStateHolder.state.collectAsState()
                val settings by app.preferences.settingsFlow.collectAsState(initial = UserSettings())
                val rideSummaries by app.repository.observeRideSummaries().collectAsState(initial = emptyList())

                val navBackStackEntry by navController.currentBackStackEntryAsState()
                val currentRoute = navBackStackEntry?.destination?.route
                val showBottomBar = currentRoute in listOf("home", "history", "settings")

                // One-time lightweight check so HR monitoring & HR history auto-hide if Watch is disconnected
                LaunchedEffect(Unit) {
                    id.mototrack.app.wear.WearTelemetryBroadcaster.getConnectedWatchNames(this@MainActivity)
                }

                // Non-blocking monthly fuel price check (only once per new YYYY-MM month)
                LaunchedEffect(settings.autoCheckFuelPriceMonthly, settings.fuelPriceUpdatedMonth, settings.fuelType) {
                    if (settings.autoCheckFuelPriceMonthly && settings.isFuelPriceStaleForCurrentMonth) {
                        val res = id.mototrack.app.domain.fuel.FuelPriceUpdater.checkMonthlyPrice(settings.fuelType)
                        app.preferences.markFuelPriceChecked(res.sourceNote, res.parsedPriceIdr)
                    }
                }

                // Auto-navigate to RideDetailScreen after a ride is saved
                LaunchedEffect(trackingState.lastCompletedRideId) {
                    val savedId = trackingState.lastCompletedRideId ?: return@LaunchedEffect
                    TrackingStateHolder.consumeLastCompletedRideId()
                    navController.navigate("detail/$savedId") {
                        launchSingleTop = true
                    }
                }

                // Surface service status notifications as snackbars
                LaunchedEffect(trackingState.statusMessage) {
                    val msg = trackingState.statusMessage ?: return@LaunchedEffect
                    snackbarHostState.showSnackbar(msg)
                    TrackingStateHolder.clearStatusMessage()
                }

                Scaffold(
                    containerColor = MotoColors.Background,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = {
                        if (showBottomBar) {
                            NavigationBar(
                                containerColor = MotoColors.Surface,
                                contentColor = MotoColors.TextPrimary
                            ) {
                                mainTabs.forEach { tab ->
                                    val selected = currentRoute == tab.route
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = {
                                            navController.navigate(tab.route) {
                                                popUpTo("home") { saveState = true }
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                        },
                                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                                        label = { Text(tab.label) },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = MotoColors.PrimaryOrange,
                                            selectedTextColor = MotoColors.PrimaryOrange,
                                            indicatorColor = MotoColors.SurfaceElevated,
                                            unselectedIconColor = MotoColors.TextMuted,
                                            unselectedTextColor = MotoColors.TextMuted
                                        )
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    NavHost(
                        navController = navController,
                        startDestination = "home",
                        modifier = Modifier.padding(innerPadding)
                    ) {
                        composable("home") {
                            HomeTrackingScreen(
                                trackingState = trackingState,
                                settings = settings,
                                onNavigateToSettings = {
                                    navController.navigate("settings") {
                                        popUpTo("home") { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            )
                        }
                        composable("history") {
                            RideHistoryScreen(
                                rides = rideSummaries,
                                onOpenRide = { rideId ->
                                    navController.navigate("detail/$rideId")
                                },
                                onDeleteRide = { rideId ->
                                    scope.launch {
                                        app.repository.deleteRide(rideId)
                                    }
                                }
                            )
                        }
                        composable("settings") {
                            SettingsScreen(
                                settings = settings,
                                preferences = app.preferences,
                                repository = app.repository
                            )
                        }
                        composable(
                            route = "detail/{rideId}",
                            arguments = listOf(navArgument("rideId") { type = NavType.LongType })
                        ) { entry ->
                            val rideId = entry.arguments?.getLong("rideId") ?: return@composable
                            RideDetailScreen(
                                rideId = rideId,
                                repository = app.repository,
                                preferences = app.preferences,
                                settings = settings,
                                isWatchConnected = trackingState.isWatchConnected,
                                onBack = { navController.popBackStack() },
                                onNavigateToSettings = {
                                    navController.navigate("settings") {
                                        launchSingleTop = true
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
