package com.progeo.luaflasher.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.progeo.core.ui.MessageCard
import com.progeo.lang.tr
import com.progeo.core.ui.Section
import com.progeo.luaflasher.data.BackupContent
import com.progeo.luaflasher.data.BackupCrypto
import com.progeo.luaflasher.data.BackupExport
import com.progeo.luaflasher.data.BackupFormatException
import com.progeo.luaflasher.data.StoreUnreadableException
import com.progeo.luaflasher.data.WrongPasswordException
import com.progeo.luaflasher.graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

private const val MIN_PASSWORD = 10
private const val MAX_FILE = 10 * 1024 * 1024

/**
 * Backup of everything only this phone knows (profiles, M5 profiles, routers with their passwords,
 * router changes not yet on the server) into one file, encrypted with a password; and the restore.
 */
@Composable
fun BackupSection() {
    val context = LocalContext.current
    val graph = context.graph
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var askExportPassword by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<BackupExport?>(null) }
    var pendingImport by remember { mutableStateOf<List<String>?>(null) }

    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        val export = pendingExport
        pendingExport = null
        if (uri == null || export == null) return@rememberLauncherForActivityResult
        busy = tr("Saving the backup", "Sicherung wird gespeichert")
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(export.text.toByteArray(Charsets.UTF_8)) }
                    // Read it back: what is on the storage must be exactly what was encrypted and checked.
                    val back = context.contentResolver.openInputStream(uri)!!.use { String(it.readBytes(), Charsets.UTF_8) }
                    check(back == export.text) { tr("the saved file differs from the backup", "die gespeicherte Datei weicht von der Sicherung ab") }
                }
                val missing = if (export.missing.isEmpty()) "" else
                    tr(
                        " NOT in it, because they could not be read: ${export.missing.joinToString()}.",
                        " NICHT enthalten, weil sie nicht gelesen werden konnten: ${export.missing.joinToString()}.",
                    )
                message = tr(
                    "Backup saved and checked: ${export.content.summary()}.$missing Keep the file and its password apart.",
                    "Sicherung gespeichert und geprüft: ${export.content.summary()}.$missing Bewahre die Datei und ihr Passwort getrennt auf.",
                ) to export.missing.isNotEmpty()
            } catch (e: Exception) {
                message = tr("The backup could not be saved", "Die Sicherung konnte nicht gespeichert werden") +
                    ": ${e.message ?: e.javaClass.simpleName}" to true
            } finally {
                busy = null
            }
        }
    }

    fun restore(texts: List<String>, password: CharArray?) {
        busy = tr("Restoring", "Wird wiederhergestellt")
        scope.launch {
            try {
                val content = withContext(Dispatchers.Default) {
                    texts.map { BackupContent.read(it, password) ?: throw WrongPasswordException() }.reduce(BackupContent::plus)
                }
                message = if (content.isEmpty) {
                    tr("The files hold no profiles or routers.", "Die Dateien enthalten keine Profile oder Router.") to true
                } else {
                    graph.backup.restore(content).message() to false
                }
            } catch (e: WrongPasswordException) {
                message = e.message!! to true
            } catch (e: BackupFormatException) {
                message = e.message!! to true
            } catch (e: StoreUnreadableException) {
                message = e.message!! to true
            } catch (e: Exception) {
                message = tr("Restore failed", "Wiederherstellen fehlgeschlagen") + ": ${e.message ?: e.javaClass.simpleName}" to true
            } finally {
                password?.fill(' ')
                busy = null
            }
        }
    }

    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val texts = withContext(Dispatchers.IO) {
                    uris.map { uri ->
                        context.contentResolver.openInputStream(uri)!!.use { input ->
                            val out = java.io.ByteArrayOutputStream()
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                out.write(buffer, 0, n)
                                if (out.size() > MAX_FILE) throw BackupFormatException(tr("A file is too large to be a backup.", "Eine Datei ist zu groß für eine Sicherung."))
                            }
                            out.toString(Charsets.UTF_8.name())
                        }
                    }
                }
                val sealed = texts.any { t -> runCatching { BackupCrypto.isSealed(kotlinx.serialization.json.Json.parseToJsonElement(t)) }.getOrDefault(false) }
                if (sealed) pendingImport = texts else restore(texts, null)
            } catch (e: Exception) {
                message = (e.message ?: e.javaClass.simpleName) to true
            }
        }
    }

    Section(tr("Backup", "Sicherung")) {
        Text(
            tr(
                "Profiles, M5 profiles and routers (with their passwords and the changes the server has not got yet) are " +
                    "only on this phone. Uninstalling the app deletes them. Back them up into a file encrypted with a password, " +
                    "and keep the file somewhere other than this phone.",
                "Profile, M5-Profile und Router (mit ihren Passwörtern und den Änderungen, die der Server noch nicht hat) sind " +
                    "nur auf diesem Handy. Beim Deinstallieren der App werden sie gelöscht. Sichere sie in eine mit einem Passwort " +
                    "verschlüsselte Datei und bewahre die Datei woanders als auf diesem Handy auf.",
            ),
            style = MaterialTheme.typography.bodySmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { message = null; askExportPassword = true }, enabled = busy == null, modifier = Modifier.weight(1f)) { Text(tr("Back up…", "Sichern…")) }
            OutlinedButton(
                onClick = { message = null; open.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) },
                enabled = busy == null,
                modifier = Modifier.weight(1f),
            ) { Text(tr("Restore…", "Wiederherstellen…")) }
        }
        Text(
            tr(
                "Restoring adds what is not on the phone yet; nothing on the phone is replaced. It also reads the single " +
                    "profile and router files of a rescue export.",
                "Das Wiederherstellen ergänzt, was noch nicht auf dem Handy ist; auf dem Handy wird nichts ersetzt. Es liest " +
                    "auch die einzelnen Profil- und Router-Dateien eines Rettungsexports.",
            ),
            style = MaterialTheme.typography.bodySmall,
        )
        busy?.let {
            Text("$it…", style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        message?.let { (text, error) -> MessageCard(text, error = error) }
    }

    if (askExportPassword) {
        PasswordDialog(
            title = tr("Backup password", "Passwort der Sicherung"),
            text = tr(
                "The backup holds Wi-Fi passwords, server tokens and router passwords. It is encrypted with this password; " +
                    "without it nobody can open the file, also not ProGeo. At least $MIN_PASSWORD characters.",
                "Die Sicherung enthält WLAN-Passwörter, Server-Tokens und Router-Passwörter. Sie wird mit diesem Passwort " +
                    "verschlüsselt; ohne es kann niemand die Datei öffnen, auch ProGeo nicht. Mindestens $MIN_PASSWORD Zeichen.",
            ),
            confirm = tr("Encrypt", "Verschlüsseln"),
            repeat = true,
            onDismiss = { askExportPassword = false },
            onConfirm = { password ->
                askExportPassword = false
                busy = tr("Encrypting", "Wird verschlüsselt")
                scope.launch {
                    try {
                        val export = graph.backup.export(password)
                        // Open it again before it is saved: a backup that cannot be read back is no backup.
                        val readBack = withContext(Dispatchers.Default) { BackupContent.read(export.text, password) }
                        check(readBack == export.content) {
                            tr("the encrypted backup does not read back the same", "die verschlüsselte Sicherung liest sich nicht gleich zurück")
                        }
                        pendingExport = export
                        create.launch("luaflasher-backup-${LocalDate.now()}.json")
                    } catch (e: Exception) {
                        message = tr("The backup could not be made", "Die Sicherung konnte nicht erstellt werden") +
                            ": ${e.message ?: e.javaClass.simpleName}" to true
                    } finally {
                        password.fill(' ')
                        busy = null
                    }
                }
            },
        )
    }

    pendingImport?.let { texts ->
        PasswordDialog(
            title = tr("Password of the backup", "Passwort der Sicherung"),
            text = tr("The password that was set when the backup was made.", "Das Passwort, das beim Erstellen der Sicherung gesetzt wurde."),
            confirm = tr("Restore", "Wiederherstellen"),
            repeat = false,
            onDismiss = { pendingImport = null },
            onConfirm = { password ->
                pendingImport = null
                restore(texts, password)
            },
        )
    }
}

@Composable
private fun PasswordDialog(
    title: String,
    text: String,
    confirm: String,
    repeat: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val problem = when {
        !repeat -> if (password.isEmpty()) "" else null
        password.length < MIN_PASSWORD -> tr("At least $MIN_PASSWORD characters.", "Mindestens $MIN_PASSWORD Zeichen.")
        again != password -> tr("The two entries differ.", "Die beiden Eingaben unterscheiden sich.")
        else -> null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text, style = MaterialTheme.typography.bodySmall)
                val transformation = if (visible) VisualTransformation.None else PasswordVisualTransformation()
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(tr("Password", "Passwort")) },
                    singleLine = true,
                    visualTransformation = transformation,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    trailingIcon = {
                        IconButton(onClick = { visible = !visible }) {
                            Icon(if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = tr("Show", "Anzeigen"))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (repeat) {
                    OutlinedTextField(
                        value = again,
                        onValueChange = { again = it },
                        label = { Text(tr("Repeat the password", "Passwort wiederholen")) },
                        singleLine = true,
                        visualTransformation = transformation,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (!problem.isNullOrEmpty() && password.isNotEmpty()) {
                    Text(problem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(password.toCharArray()) }, enabled = problem == null) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "Abbrechen")) } },
    )
}
