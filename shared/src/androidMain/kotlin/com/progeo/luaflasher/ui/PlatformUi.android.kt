package com.progeo.luaflasher.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.provider.OpenableColumns
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.progeo.lang.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

@Composable
actual fun rememberShareText(): (fileName: String, text: String) -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { fileName, text ->
            val dir = File(context.cacheDir, "shared").apply { mkdirs() }
            val file = File(dir, fileName)
            file.writeText(text)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val intent = Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(intent, tr("Share log", "Log teilen")))
        }
    }
}

@Composable
actual fun KeepScreenOn(on: Boolean) {
    val activity = LocalContext.current.findActivity() ?: return
    DisposableEffect(on) {
        if (on) activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private class UriDocument(private val context: Context, private val uri: Uri) : PickedDocument {
    override val name: String? by lazy {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    override suspend fun readBytes(limit: Long): ByteArray = withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(uri)!!.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                if (out.size() > limit) throw DocumentTooLargeException()
            }
            out.toByteArray()
        }
    }
}

@Composable
actual fun rememberDocumentPicker(
    mimeTypes: List<String>,
    multiple: Boolean,
    onPicked: (List<PickedDocument>) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val callback by rememberUpdatedState(onPicked)
    val one = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        callback(listOfNotNull(uri).map { UriDocument(context, it) })
    }
    val many = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        callback(uris.map { UriDocument(context, it) })
    }
    val types = mimeTypes.toTypedArray()
    return { if (multiple) many.launch(types) else one.launch(types) }
}

@Composable
actual fun rememberDocumentSaver(
    mimeType: String,
    onResult: (SaveResult) -> Unit,
): (suggestedName: String, content: ByteArray) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val callback by rememberUpdatedState(onResult)
    var pending by remember { mutableStateOf<ByteArray?>(null) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mimeType)) { uri: Uri? ->
        val content = pending
        pending = null
        if (uri == null || content == null) {
            callback(SaveResult.Cancelled)
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val result = try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(content) }
                    // Read it back: what is on the storage must be exactly what was meant to be saved.
                    val back = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                    check(back.contentEquals(content)) {
                        tr("the saved file differs from the content", "die gespeicherte Datei weicht vom Inhalt ab")
                    }
                }
                SaveResult.Saved
            } catch (e: Exception) {
                SaveResult.Failed(e)
            }
            callback(result)
        }
    }
    return { name, content ->
        pending = content
        create.launch(name)
    }
}

@Composable
actual fun rememberConfigurationChange(): () -> Boolean {
    val activity = LocalContext.current.findActivity()
    return remember(activity) { { activity?.isChangingConfigurations == true } }
}

@Composable
actual fun rememberToast(): (String) -> Unit {
    val context = LocalContext.current
    return remember(context) { { text -> Toast.makeText(context, text, Toast.LENGTH_LONG).show() } }
}

actual fun createBeeper(): Beeper = object : Beeper {
    private val tone = ToneGenerator(AudioManager.STREAM_MUSIC, 80)
    override fun beep(durationMs: Int) {
        tone.startTone(ToneGenerator.TONE_PROP_BEEP, durationMs)
    }

    override fun release() = tone.release()
}
