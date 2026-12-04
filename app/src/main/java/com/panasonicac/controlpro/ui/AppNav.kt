package com.panasonicac.controlpro.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController

private data class NavTab(val route: String, val label: String, val icon: ImageVector)
private val tabs = listOf(
    NavTab("home", "Home", Icons.Rounded.AcUnit), NavTab("schedules", "Schedules", Icons.Rounded.Schedule),
    NavTab("energy", "Energy", Icons.Rounded.BarChart), NavTab("automation", "Automate", Icons.Rounded.AutoAwesome),
    NavTab("settings", "Settings", Icons.Rounded.Settings)
)

@Composable
fun AppNav() {
    val nav = rememberNavController()
    val route = nav.currentBackStackEntryAsState().value?.destination?.route
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (tabs.any { it.route == route }) NavigationBar {
                tabs.forEach { t ->
                    NavigationBarItem(route == t.route, {
                        nav.navigate(t.route) {
                            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true; restoreState = true
                        }
                    }, { Icon(t.icon, t.label) }, label = { Text(t.label) })
                }
            }
        }
    ) { pad ->
        NavHost(nav, "home", Modifier.padding(pad)) {
            composable("home") { DashboardScreen(onAdvanced = { nav.navigate("advanced") }, onProfiles = { nav.navigate("profiles") }) }
            composable("schedules") { SchedulesScreen() }
            composable("energy") { EnergyScreen() }
            composable("automation") { AutomationScreen(onHistory = { nav.navigate("logs") }) }
            composable("settings") { SettingsScreen(onLogs = { nav.navigate("logs") }) }
            composable("advanced") { AdvancedScreen(onBack = { nav.popBackStack() }) }
            composable("profiles") { ProfilesScreen(onBack = { nav.popBackStack() }) }
            composable("logs") { LogsScreen(onBack = { nav.popBackStack() }) }
        }
    }
}
