package com.progeo.luaflasher.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.progeo.core.legal.ImpressumScreen
import com.progeo.lang.tr
import com.progeo.luaflasher.BuildInfo
import com.progeo.luaflasher.APP_NAME
import androidx.savedstate.read
import com.progeo.luaflasher.ui.bundles.BundlesScreen
import com.progeo.luaflasher.ui.flash.FlashScreen
import com.progeo.luaflasher.ui.home.HomeScreen
import com.progeo.luaflasher.ui.m5.M5ProfileScreen
import com.progeo.luaflasher.ui.m5.M5ReadScreen
import com.progeo.luaflasher.ui.monitor.MonitorScreen
import com.progeo.luaflasher.ui.profiles.ProfileEditorScreen
import com.progeo.luaflasher.ui.profiles.ProfilesScreen
import com.progeo.luaflasher.ui.profiles.ReadFromControllerScreen
import com.progeo.luaflasher.ui.routers.AntennaScreen
import com.progeo.luaflasher.ui.routers.WifiQualityScreen
import com.progeo.luaflasher.ui.routers.RouterScreen
import com.progeo.luaflasher.ui.routers.RoutersScreen
import com.progeo.luaflasher.ui.settings.SettingsScreen

private enum class Tab(val route: String, private val en: String, private val de: String, val icon: ImageVector) {
    HOME("home", "Home", "Start", Icons.Default.Home),
    BUNDLES("bundles", "Bundles", "Bundles", Icons.Default.Inventory2),
    PROFILES("profiles", "Profiles", "Profile", Icons.Default.Badge),
    ROUTERS("routers", "Routers", "Router", Icons.Default.Router),
    MONITOR("monitor", "Monitor", "Monitor", Icons.Default.Terminal),
    SETTINGS("settings", "Settings", "Einstellungen", Icons.Default.Settings),
    ;

    val label: String get() = tr(en, de)
}

/** Third-party software of this app on top of progeo-core's. */
private val APP_LICENSES = listOf(
    "usb-serial-for-android" to "MIT License",
    "Tink" to "Apache License 2.0",
)

/** A string argument of the route, null if absent. */
private fun NavBackStackEntry.arg(name: String): String? = arguments?.read { getStringOrNull(name) }

@Composable
fun AppNavigation() {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val showBar = Tab.entries.any { it.route == route }

    Scaffold(
        bottomBar = {
            if (showBar) {
                NavigationBar {
                    Tab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = route == tab.route,
                            onClick = {
                                nav.navigate(tab.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = Tab.HOME.route, modifier = Modifier.padding(padding)) {
            composable(Tab.HOME.route) {
                HomeScreen(onFlash = { nav.navigate("flash") }, onBundles = { nav.navigate(Tab.BUNDLES.route) })
            }
            composable(Tab.BUNDLES.route) { BundlesScreen() }
            composable(Tab.PROFILES.route) {
                ProfilesScreen(
                    onEdit = { id -> nav.navigate("profile/$id") },
                    onScan = { nav.navigate("profile/new") },
                    onRead = { nav.navigate("read") },
                    onFlash = { id -> nav.navigate("flash?profile=$id") },
                    onOpenM5 = { id -> nav.navigate("m5/$id") },
                    onReadM5 = { nav.navigate("m5-read") },
                )
            }
            composable("profile/{id}") { e ->
                ProfileEditorScreen(
                    id = e.arg("id")?.takeIf { it != "new" },
                    onDone = { nav.popBackStack() },
                    onFlash = { id -> nav.navigate("flash?profile=$id") { popUpTo(Tab.PROFILES.route) } },
                    onM5 = { id -> nav.navigate("m5/$id") { popUpTo(Tab.PROFILES.route) } },
                )
            }
            composable("m5/{id}") { e -> M5ProfileScreen(id = e.arg("id").orEmpty(), onBack = { nav.popBackStack() }) }
            composable("m5-read") {
                M5ReadScreen(
                    onBack = { nav.popBackStack() },
                    onSaved = { id -> nav.navigate("m5/$id") { popUpTo(Tab.PROFILES.route) } },
                )
            }
            composable("read") {
                ReadFromControllerScreen(
                    onBack = { nav.popBackStack() },
                    onSaved = { id -> nav.navigate("profile/$id") { popUpTo(Tab.PROFILES.route) } },
                )
            }
            composable(Tab.ROUTERS.route) { RoutersScreen(onOpen = { nav.navigate("router") { launchSingleTop = true } }) }
            composable("router") {
                RouterScreen(
                    onBack = { nav.popBackStack() },
                    onAntenna = { nav.navigate("router/antenna") },
                    onWifi = { nav.navigate("router/wifi") },
                )
            }
            composable("router/antenna") { AntennaScreen(onBack = { nav.popBackStack() }) }
            composable("router/wifi") { WifiQualityScreen(onBack = { nav.popBackStack() }) }
            composable(Tab.MONITOR.route) { MonitorScreen() }
            composable(Tab.SETTINGS.route) { SettingsScreen(onImpressum = { nav.navigate("impressum") }) }
            composable("impressum") {
                ImpressumScreen(
                    appName = APP_NAME,
                    appVersion = BuildInfo.VERSION_NAME,
                    onBack = { nav.popBackStack() },
                    extraLicenses = APP_LICENSES,
                )
            }
            composable(
                "flash?profile={profile}",
                arguments = listOf(navArgument("profile") { type = NavType.StringType; nullable = true; defaultValue = null }),
            ) { e ->
                FlashScreen(profileId = e.arg("profile"), onClose = { nav.popBackStack() })
            }
        }
    }
}
