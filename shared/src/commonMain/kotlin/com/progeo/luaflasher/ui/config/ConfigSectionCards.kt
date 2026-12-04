package com.progeo.luaflasher.ui.config

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.progeo.core.ui.theme.StatusColors
import com.progeo.lang.tr
import com.progeo.luaflasher.core.config.Choice
import com.progeo.luaflasher.core.config.ConfigChoices
import com.progeo.luaflasher.core.config.ConfigIssue
import com.progeo.luaflasher.core.config.ConfigTemplate
import com.progeo.luaflasher.core.config.FieldKind
import com.progeo.luaflasher.core.config.LuaJson
import com.progeo.luaflasher.core.config.LuaValue
import com.progeo.luaflasher.core.config.Severity
import com.progeo.luaflasher.router.RouterWifi
import com.progeo.luaflasher.ui.routers.RouterPickerDialog
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.abs
import kotlin.math.roundToInt

/** The router section the user can add: credentials of the site's router. Not in the bundle's template. */
const val ROUTER = "router"

private val SECRET_NAMES = setOf("pwd", "password", "pass", "token", "secret", "key", "psk")

/** The template's top-level tables plus the config's own, in template order (e.g. for a profile). */
fun sectionsOf(template: ConfigTemplate, config: JsonObject): List<String> {
    val names = LinkedHashSet<String>()
    template.root.fields.forEach { f ->
        val v = f.value
        if (!f.positional && v is LuaValue.Table && v.fields.none { it.positional } && f.name !in ConfigTemplate.SKIPPED_TABLES) names += f.name
    }
    config.forEach { (key, value) -> if (value is JsonObject) names += key }
    return names.toList()
}

/** One input of the edit dialog. */
private data class EditField(
    val key: String,
    val kind: FieldKind,
    val choices: List<Choice>?,
    val hint: String?,
    val description: String?,
    /** The template's value, as written there (e.g. "1800"). */
    val default: String? = null,
) {
    val secret: Boolean get() = key.lowercase() in SECRET_NAMES
}

/** The router section: user and password (a getter, so the descriptions follow a language change). */
private val ROUTER_FIELDS: List<EditField>
    get() = listOf(
        EditField("user", FieldKind.STRING, null, null, tr("user name of the router", "Benutzername des Routers")),
        EditField("pwd", FieldKind.STRING, null, null, tr("password of the router", "Passwort des Routers")),
    )

/** The fields of a section: the template's, plus values the config has that the template does not know. */
private fun fieldsOf(template: ConfigTemplate, section: String, values: JsonObject?, hidden: Set<String>): List<EditField> {
    val fields = LinkedHashMap<String, EditField>()
    if (section == ROUTER) ROUTER_FIELDS.forEach { fields[it.key] = it }
    for (f in template.fields) {
        if (f.section != section || f.name.contains('.') || f.path in hidden) continue
        val hint = f.default?.let { tr("default: $it", "Vorgabe: $it") } ?: f.hint?.let { tr("e.g. $it", "z. B. $it") }
        fields[f.name] = EditField(f.name, f.kind, ConfigChoices.of(f.path), hint, f.description, f.default)
    }
    values?.forEach { (key, value) ->
        if (key !in fields && value is JsonPrimitive && "$section.$key" !in hidden) {
            fields[key] = EditField(key, LuaJson.kindOf(value), ConfigChoices.of("$section.$key"), null, null)
        }
    }
    return fields.values.toList()
}

/**
 * [key] with a break opportunity after each underscore: config keys have no spaces, and without
 * this a narrow column breaks them anywhere ("pulldown_resist / ance").
 */
internal fun breakable(key: String): String = key.replace("_", "_​")

private fun shown(path: String, key: String, value: JsonElement): String = when {
    value !is JsonPrimitive -> value.toString()
    key.lowercase() in SECRET_NAMES && value.content.isNotEmpty() -> "••••••"
    else -> ConfigChoices.find(path, value.content)?.label ?: value.content
}

/**
 * The sections of a device config as cards to swipe through. Each card shows the section's
 * values; the pencil opens a small dialog to change them, and a router section can be added.
 *
 * @param config what the cards show and the dialogs start from.
 * @param onSetSection a section was saved (null: removed).
 * @param hiddenPaths values edited elsewhere on the screen; [hiddenNote] says where.
 * @param routerWifis routers on the phone: the wifi card takes name and password from one of them.
 */
@Composable
fun ConfigSectionCards(
    template: ConfigTemplate,
    config: JsonObject,
    issues: List<ConfigIssue>,
    onSetSection: (String, JsonObject?) -> Unit,
    sections: List<String> = config.entries.filter { it.value is JsonObject }.map { it.key },
    hiddenPaths: Set<String> = emptySet(),
    hiddenNote: String? = null,
    routerWifis: List<RouterWifi> = emptyList(),
) {
    // Sections without values get no card (the defaults apply); a line below names them. A section
    // with a problem keeps its card, so the problem stays visible.
    val cards = sections.filter { s -> (config[s] as? JsonObject)?.isNotEmpty() == true || issues.any { it.path.startsWith("$s.") } }
    val unset = sections - cards.toSet()
    val pager = rememberPagerState { cards.size }
    var editing by remember { mutableStateOf<String?>(null) }
    var helpFor by remember { mutableStateOf<String?>(null) }
    var pickRouter by remember { mutableStateOf(false) }
    var scrollTo by remember { mutableStateOf<String?>(null) }
    // Measured height of each card, so the pager is as high as the card on screen.
    val heights = remember { mutableStateMapOf<String, Int>() }

    // After adding a section, show its card.
    LaunchedEffect(cards, scrollTo) {
        val target = scrollTo ?: return@LaunchedEffect
        val index = cards.indexOf(target)
        if (index >= 0) {
            pager.animateScrollToPage(index)
            scrollTo = null
        }
    }

    val withErrors = sections.filter { s -> issues.any { it.severity == Severity.ERROR && it.path.startsWith("$s.") } }
    if (withErrors.isNotEmpty()) {
        Text("⚠ " + tr("To fix", "Zu korrigieren") + ": ${withErrors.joinToString()}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }

    // While swiping, the height moves from the current card's to the next one's.
    val current = pager.currentPage
    val offset = pager.currentPageOffsetFraction
    val neighbor = if (offset > 0) current + 1 else current - 1
    val pagerHeight = heights[cards.getOrNull(current)]?.let { h ->
        val other = heights[cards.getOrNull(neighbor)]
        if (other == null) h else (h + (other - h) * abs(offset)).roundToInt()
    }
    val density = LocalDensity.current

    if (cards.isNotEmpty()) HorizontalPager(
        state = pager,
        contentPadding = PaddingValues(horizontal = 24.dp),
        pageSpacing = 12.dp,
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (pagerHeight != null) Modifier.height(with(density) { pagerHeight.toDp() }) else Modifier)
            .clipToBounds(),
    ) { page ->
        val name = cards[page]
        SectionCard(
            name = name,
            values = config[name] as? JsonObject ?: JsonObject(emptyMap()),
            issues = issues.filter { it.path.startsWith("$name.") },
            onEdit = { editing = name },
            onHelp = { helpFor = name },
            onRemove = if (name == ROUTER) ({ onSetSection(ROUTER, null) }) else null,
            onFromRouter = if (name == RouterWifi.SECTION && routerWifis.isNotEmpty()) ({ pickRouter = true }) else null,
            routerLinked = name == RouterWifi.SECTION && routerWifis.any { it.usedBy(config) },
            modifier = Modifier
                // measured at its own height, not squeezed to the pager's
                .wrapContentHeight(Alignment.Top, unbounded = true)
                .onSizeChanged { heights[name] = it.height },
        )
    }

    // Page dots: where in the cards the shown one is.
    if (cards.size > 1) Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        cards.forEachIndexed { i, s ->
            val color = when {
                s in withErrors -> MaterialTheme.colorScheme.error
                i == pager.currentPage -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.outlineVariant
            }
            Box(Modifier.size(if (i == pager.currentPage) 10.dp else 8.dp).background(color, CircleShape))
        }
    }

    if (unset.isNotEmpty()) {
        Text(
            tr(
                "No values of their own, the defaults apply. Tap one to set values:",
                "Ohne eigene Werte, es gelten die Vorgaben. Zum Setzen antippen:",
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            unset.forEach { name ->
                AssistChip(
                    onClick = { editing = name },
                    label = { Text(name) },
                    leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
                if (name == RouterWifi.SECTION && routerWifis.isNotEmpty()) {
                    AssistChip(
                        onClick = { pickRouter = true },
                        label = { Text(tr("Wi-Fi from a router", "WLAN vom Router")) },
                        leadingIcon = { Icon(Icons.Default.Router, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    )
                }
            }
        }
    }

    if (ROUTER !in sections) {
        OutlinedButton(onClick = { editing = ROUTER }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Router, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(tr("Add router", "Router hinzufügen"))
        }
    }

    if (pickRouter) {
        RouterPickerDialog(
            routers = routerWifis,
            currentSsid = ((config[RouterWifi.SECTION] as? JsonObject)?.get("ssid") as? JsonPrimitive)?.content,
            onDismiss = { pickRouter = false },
            onPick = { wifi ->
                pickRouter = false
                onSetSection(RouterWifi.SECTION, wifi.section(config[RouterWifi.SECTION] as? JsonObject))
            },
        )
    }

    helpFor?.let { name ->
        HelpDialog(
            name = name,
            fields = fieldsOf(template, name, config[name] as? JsonObject, hiddenPaths),
            onDismiss = { helpFor = null },
        )
    }

    editing?.let { name ->
        val values = config[name] as? JsonObject
        SectionDialog(
            name = name,
            values = values,
            isNew = name !in sections,
            fields = fieldsOf(template, name, values, hiddenPaths),
            note = hiddenNote?.takeIf { hiddenPaths.any { it.startsWith("$name.") } },
            onDismiss = { editing = null },
            onSave = { newValues ->
                onSetSection(name, newValues)
                editing = null
                scrollTo = name
            },
        )
    }
}

@Composable
private fun SectionCard(
    name: String,
    values: JsonObject,
    issues: List<ConfigIssue>,
    onEdit: () -> Unit,
    onHelp: () -> Unit,
    onRemove: (() -> Unit)?,
    onFromRouter: (() -> Unit)?,
    routerLinked: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (onRemove != null) {
                    IconButton(onClick = onRemove) { Icon(Icons.Default.Delete, contentDescription = tr("Remove $name", "$name entfernen")) }
                }
                if (onFromRouter != null) IconButton(onClick = onFromRouter) {
                    // Green: the Wi-Fi is one of the routers on the phone.
                    Icon(
                        Icons.Default.Router,
                        contentDescription = if (routerLinked) {
                            tr("Wi-Fi from a router (linked)", "WLAN von einem Router (verknüpft)")
                        } else {
                            tr("Wi-Fi from a router", "WLAN von einem Router")
                        },
                        tint = if (routerLinked) StatusColors.ok else LocalContentColor.current,
                    )
                }
                IconButton(onClick = onHelp) {
                    Icon(
                        Icons.Outlined.Info,
                        contentDescription = tr("What the values of $name mean", "Was die Werte von $name bedeuten"),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, contentDescription = tr("Edit $name", "$name bearbeiten")) }
            }
            if (values.isEmpty()) {
                Text(tr("Nothing set: the defaults apply.", "Nichts gesetzt: Es gelten die Vorgaben."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // Name above value, each over the card's full width: long keys and values (URLs) are
            // shown whole instead of being squeezed into two columns.
            values.forEach { (key, value) ->
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        breakable(key),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(shown("$name.$key", key, value), style = MaterialTheme.typography.bodyLarge)
                }
            }
            issues.forEach {
                Text(
                    "${if (it.severity == Severity.ERROR) "⚠" else "ⓘ"} ${it.path.substringAfter('.')}: ${it.message}",
                    color = if (it.severity == Severity.ERROR) MaterialTheme.colorScheme.error else StatusColors.warn,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/** What the settings of a section mean ([ConfigHelp], else the template's comment), with their defaults. */
@Composable
private fun HelpDialog(name: String, fields: List<EditField>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ConfigHelp.section(name)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                fields.forEach { f ->
                    Column {
                        Text(breakable(f.key), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            ConfigHelp.field(name, f.key) ?: f.description
                                ?: tr("No explanation yet.", "Noch keine Erklärung."),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        // The default as the editor offers it ("30min", not "1800").
                        // ("100k (default)" loses its own "(default)" here.)
                        val default = f.default?.let { d -> ConfigChoices.find("$name.${f.key}", d)?.label?.substringBefore(" (") ?: d }
                        (default?.let { tr("Default: $it", "Vorgabe: $it") } ?: f.hint)?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
    )
}

/** A minimal dialog with the inputs of one section; empty inputs leave the value out. */
@Composable
private fun SectionDialog(
    name: String,
    values: JsonObject?,
    isNew: Boolean,
    fields: List<EditField>,
    note: String?,
    onDismiss: () -> Unit,
    onSave: (JsonObject) -> Unit,
) {
    val texts = remember(name) {
        mutableStateMapOf<String, String>().apply {
            fields.forEach { f -> put(f.key, (values?.get(f.key) as? JsonPrimitive)?.content.orEmpty()) }
        }
    }
    val invalid = fields.filter { f ->
        val t = texts[f.key].orEmpty().trim()
        t.isNotEmpty() && f.choices == null && LuaJson.typed(t, f.kind) == null
    }.map { it.key }.toSet()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) tr("Add $name", "$name hinzufügen") else tr("Edit $name", "$name bearbeiten")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                fields.forEach { f ->
                    val error = when {
                        f.key !in invalid -> null
                        f.kind == FieldKind.NUMBER -> tr("must be a number", "muss eine Zahl sein")
                        else -> tr("must be true or false", "muss true oder false sein")
                    }
                    FieldInput(name, f, texts[f.key].orEmpty(), error) { texts[f.key] = it }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = invalid.isEmpty(),
                onClick = {
                    // Start from what the section has, so values the dialog does not show (tables, lists) stay.
                    val result = LinkedHashMap<String, JsonElement>(values.orEmpty())
                    fields.forEach { f ->
                        val raw = texts[f.key].orEmpty()
                        // Text is kept as typed (passwords may have spaces); numbers and booleans are trimmed.
                        val t = if (f.kind == FieldKind.STRING) raw else raw.trim()
                        val value = if (t.isEmpty()) null else LuaJson.typed(t, f.kind)
                        if (value == null) result.remove(f.key) else result[f.key] = value
                    }
                    onSave(JsonObject(result))
                },
            ) { Text(tr("Save", "Speichern")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "Abbrechen")) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FieldInput(section: String, f: EditField, text: String, error: String?, onChange: (String) -> Unit) {
    val support = listOfNotNull(error, f.description).joinToString(" · ").takeIf { it.isNotEmpty() }
    when {
        f.kind == FieldKind.BOOLEAN -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(breakable(f.key))
                Text(listOfNotNull(text.ifEmpty { tr("not set", "nicht gesetzt") }, f.description).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
            }
            // "not set" is a value of its own (e.g. control.rpi: unset = autodetect).
            if (text.isNotEmpty()) TextButton(onClick = { onChange("") }) { Text(tr("Unset", "Zurücksetzen")) }
            Switch(checked = text == "true", onCheckedChange = { onChange(it.toString()) })
        }
        f.choices != null -> {
            var expanded by remember { mutableStateOf(false) }
            val current = ConfigChoices.find("$section.${f.key}", text)
            ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                OutlinedTextField(
                    value = current?.label ?: text,
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    label = { Text(breakable(f.key), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    placeholder = f.hint?.let { { Text(it) } },
                    supportingText = support?.let { { Text(it) } },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                    modifier = Modifier
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth(),
                )
                ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    if (text.isNotEmpty()) {
                        DropdownMenuItem(text = { Text(tr("(not set)", "(nicht gesetzt)")) }, onClick = {
                            onChange("")
                            expanded = false
                        })
                    }
                    f.choices.forEach { choice ->
                        DropdownMenuItem(text = { Text(choice.label) }, onClick = {
                            onChange(choice.value.toString())
                            expanded = false
                        })
                    }
                }
            }
        }
        else -> {
            var visible by remember { mutableStateOf(false) }
            OutlinedTextField(
                value = text,
                onValueChange = onChange,
                label = { Text(breakable(f.key), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                placeholder = f.hint?.let { { Text(it) } },
                supportingText = support?.let { { Text(it) } },
                isError = error != null,
                singleLine = true,
                visualTransformation = if (f.secret && !visible) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(
                    keyboardType = when {
                        f.secret -> KeyboardType.Password
                        f.kind == FieldKind.NUMBER -> KeyboardType.Decimal
                        f.key.contains("url") -> KeyboardType.Uri
                        else -> KeyboardType.Text
                    },
                    autoCorrectEnabled = false,
                ),
                trailingIcon = if (f.secret) ({
                    IconButton(onClick = { visible = !visible }) {
                        Icon(if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = tr("Show", "Anzeigen"))
                    }
                }) else null,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
