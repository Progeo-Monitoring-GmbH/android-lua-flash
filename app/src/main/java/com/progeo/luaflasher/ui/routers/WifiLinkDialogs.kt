package com.progeo.luaflasher.ui.routers

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.progeo.luaflasher.data.Profile
import com.progeo.luaflasher.graph
import com.progeo.luaflasher.router.RouterWifi
import com.progeo.teltonika.api.RouterException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private fun Profile.ssid(): String? =
    ((config[RouterWifi.SECTION] as? JsonObject)?.get("ssid") as? JsonPrimitive)?.content?.takeIf { it.isNotEmpty() }

/**
 * Links a profile with a router's Wi-Fi from the stored router record, without connecting to
 * the router, and says what happened in a toast.
 */
@Composable
fun rememberWifiLinker(): (profileId: String, wifi: RouterWifi) -> Unit {
    val context = LocalContext.current
    val graph = context.graph
    val scope = rememberCoroutineScope()
    return { profileId, wifi ->
        scope.launch {
            val text = try {
                val p = RouterWifi.link(graph.profiles, profileId, wifi)
                "${p.name} now uses the Wi-Fi \"${wifi.ssid}\"."
            } catch (e: RouterException) {
                e.userMessage
            } catch (e: Exception) {
                "Not linked: ${e.message ?: e.javaClass.simpleName}"
            }
            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        }
    }
}

/** The microBOX profiles on the phone, each with the Wi-Fi it uses now; one tap picks one. */
@Composable
fun ProfilePickerDialog(wifi: RouterWifi?, onDismiss: () -> Unit, onPick: (Profile) -> Unit) {
    val profiles by LocalContext.current.graph.profiles.profiles.collectAsState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(wifi?.let { "Use \"${it.ssid}\" in which profile?" } ?: "Which microBOX profile?") },
        text = {
            if (profiles.isEmpty()) {
                Text("No profiles on the phone. Create one in Profiles first.")
            } else {
                LazyColumn {
                    items(profiles, key = { it.id }) { p ->
                        val ssid = p.ssid()
                        val linked = wifi != null && ssid == wifi.ssid
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onDismiss()
                                    onPick(p)
                                }
                                .padding(vertical = 10.dp),
                        ) {
                            Text(p.name, style = MaterialTheme.typography.bodyLarge, fontWeight = if (linked) FontWeight.Bold else null)
                            Text(
                                when {
                                    linked -> "uses this Wi-Fi already (tap to update the password)"
                                    ssid == null -> "no Wi-Fi set"
                                    else -> "now: $ssid"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The routers on the phone with their Wi-Fi; one tap picks one. [currentSsid]: what the profile uses now. */
@Composable
fun RouterPickerDialog(routers: List<RouterWifi>, currentSsid: String?, onDismiss: () -> Unit, onPick: (RouterWifi) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Wi-Fi from which router?") },
        text = {
            if (routers.isEmpty()) {
                Text("No router with a known Wi-Fi on the phone. Scan a router in Routers first.")
            } else {
                LazyColumn {
                    items(routers, key = { it.serial }) { r ->
                        val linked = r.ssid == currentSsid
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onDismiss()
                                    onPick(r)
                                }
                                .padding(vertical = 10.dp),
                        ) {
                            Text(r.ssid, style = MaterialTheme.typography.bodyLarge, fontWeight = if (linked) FontWeight.Bold else null)
                            Text(
                                r.label + (if (r.factory) " · factory Wi-Fi" else "") + (if (r.key == null) " · open" else "") +
                                    (if (linked) " · used now" else ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
