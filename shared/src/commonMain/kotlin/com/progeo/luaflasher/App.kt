package com.progeo.luaflasher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.progeo.core.ui.login.AuthGate
import com.progeo.core.ui.theme.ProGeoTheme
import com.progeo.luaflasher.data.AppSettings
import com.progeo.luaflasher.ui.AppNavigation

const val APP_NAME = "ProGeo Toolbox"

/** The whole app: theme, login, navigation. Android's MainActivity and iOS's MainViewController show it. */
@Composable
fun App(graph: AppGraph) {
    CompositionLocalProvider(LocalAppGraph provides graph) {
        ProGeoTheme {
            val settings by graph.settings.settings.collectAsState(AppSettings())
            // The app starts with the login; it stays logged in (tokens in the Keystore or Keychain).
            AuthGate(
                backend = graph.backend,
                appName = APP_NAME,
                appVersion = BuildInfo.VERSION_NAME,
                serverLabel = settings.backendUrl
                    .takeIf { it.trimEnd('/') != AppSettings.DEFAULT_BACKEND_URL.trimEnd('/') }
                    ?.let { "Server: ${it.removePrefix("https://").trimEnd('/')}" },
            ) { AppNavigation() }
        }
    }
}
