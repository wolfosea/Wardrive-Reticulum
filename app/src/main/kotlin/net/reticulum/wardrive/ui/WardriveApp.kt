package net.reticulum.wardrive.ui

import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import net.reticulum.wardrive.ui.bots.BotsScreen
import net.reticulum.wardrive.ui.log.LogScreen
import net.reticulum.wardrive.ui.map.MapScreen
import net.reticulum.wardrive.ui.offline.OfflineMapDownloadScreen
import net.reticulum.wardrive.ui.offline.OfflineMapsScreen
import net.reticulum.wardrive.ui.sessions.SessionsScreen
import net.reticulum.wardrive.ui.settings.SettingsScreen

private sealed class Screen(val route: String, val label: String) {
    data object Map : Screen("map", "Map")
    data object Sessions : Screen("sessions", "History")
    data object Bots : Screen("bots", "Bots")
    data object Ranks : Screen("ranks", "Leaders")
    data object Log : Screen("log", "Log")
    data object Settings : Screen("settings", "Settings")
}

private const val OFFLINE_MAPS_ROUTE = "offline_maps"
private const val OFFLINE_DOWNLOAD_ROUTE = "offline_maps/download"

private val screens = listOf(Screen.Map, Screen.Log, Screen.Sessions, Screen.Ranks, Screen.Settings)

@Composable
fun WardriveApp() {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = navBackStackEntry?.destination

    // The bottom bar and in-screen shortcuts go to a tab the same way, so state is saved and restored alike.
    fun openTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    // On the map the bottom menu is see-through and the map runs underneath it.
    val onMap = currentDest?.route.let { it == null || it == Screen.Map.route }

    Scaffold(
        bottomBar = {
            NavigationBar(
                containerColor = if (onMap) Color(0xB3110E04) else MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = 0.dp,
            ) {
                screens.forEach { screen ->
                    NavigationBarItem(
                        selected = currentDest?.hierarchy?.any { it.route == screen.route } == true,
                        onClick = { openTab(screen.route) },
                        icon = {
                            Icon(
                                imageVector = when (screen) {
                                    Screen.Map -> Icons.Outlined.Map
                                    Screen.Sessions -> Icons.Outlined.History
                                    Screen.Bots -> Icons.Outlined.Router
                                    Screen.Ranks -> Icons.Outlined.EmojiEvents
                                    Screen.Log -> Icons.AutoMirrored.Outlined.List
                                    Screen.Settings -> Icons.Outlined.Settings
                                },
                                contentDescription = screen.label,
                            )
                        },
                        label = { Text(screen.label) },
                        colors = NavigationBarItemDefaults.colors(
                            indicatorColor = MaterialTheme.colorScheme.primary,
                            selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                            // The bar over the map is always dark, so its colours are fixed there.
                            unselectedIconColor = if (onMap) Color(0xFFC29A52) else MaterialTheme.colorScheme.primary,
                            unselectedTextColor = if (onMap) Color(0xFFF2E8DC) else MaterialTheme.colorScheme.onSurface,
                            selectedTextColor = if (onMap) Color(0xFFF2E8DC) else MaterialTheme.colorScheme.onSurface,
                        ),
                    )
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Screen.Map.route,
            modifier = if (onMap) Modifier.padding(top = padding.calculateTopPadding()) else Modifier.padding(padding),
        ) {
            composable(Screen.Map.route) { MapScreen(
                    onOpenSessions = { openTab(Screen.Sessions.route) },
                    bottomInset = padding.calculateBottomPadding(),
                ) }
            composable(Screen.Sessions.route) { SessionsScreen() }
            composable(Screen.Bots.route) { BotsScreen() }
            composable(Screen.Ranks.route) { net.reticulum.wardrive.nodeping.LeaderboardScreen() }
            composable(Screen.Log.route) { LogScreen() }
            composable(Screen.Settings.route) { SettingsScreen(
                    onOpenOfflineMaps = { navController.navigate(OFFLINE_MAPS_ROUTE) },
                    onOpenBots = { navController.navigate(Screen.Bots.route) },
                ) }
            composable(OFFLINE_MAPS_ROUTE) {
                OfflineMapsScreen(
                    onBack = { navController.popBackStack() },
                    onDownload = { navController.navigate(OFFLINE_DOWNLOAD_ROUTE) },
                )
            }
            composable(OFFLINE_DOWNLOAD_ROUTE) { OfflineMapDownloadScreen(onBack = { navController.popBackStack() }) }
        }
    }
}
