package com.progeo.luaflasher.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.progeo.luaflasher.platform.toByteArray
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path.Companion.toPath
import platform.AudioToolbox.AudioServicesPlaySystemSound
import platform.Foundation.NSData
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUUID
import platform.Foundation.dataWithContentsOfURL
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIAlertController
import platform.UIKit.UIAlertControllerStyleAlert
import platform.UIKit.UIApplication
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UniformTypeIdentifiers.UTType
import platform.UniformTypeIdentifiers.UTTypeData
import platform.darwin.NSObject
import platform.darwin.dispatch_after
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_time
import platform.darwin.DISPATCH_TIME_NOW

/** The view controller on top, to present system sheets from. */
internal fun topViewController(): UIViewController? {
    val app = UIApplication.sharedApplication
    @Suppress("DEPRECATION")
    val window = app.keyWindow ?: app.windows.firstOrNull() as? UIWindow
    var vc = window?.rootViewController
    while (vc?.presentedViewController != null) vc = vc.presentedViewController
    return vc
}

/** A new empty directory in the app's temporary directory. */
private fun tempDir(): String {
    val dir = NSTemporaryDirectory().trimEnd('/') + "/" + NSUUID().UUIDString
    FileSystem.SYSTEM.createDirectories(dir.toPath())
    return dir
}

@Composable
actual fun rememberShareText(): (fileName: String, text: String) -> Unit = remember {
    { fileName, text ->
        val path = tempDir() + "/" + fileName
        FileSystem.SYSTEM.write(path.toPath()) { writeUtf8(text) }
        val sheet = UIActivityViewController(activityItems = listOf(NSURL.fileURLWithPath(path)), applicationActivities = null)
        topViewController()?.presentViewController(sheet, animated = true, completion = null)
    }
}

@Composable
actual fun KeepScreenOn(on: Boolean) {
    DisposableEffect(on) {
        if (on) UIApplication.sharedApplication.idleTimerDisabled = true
        onDispose { UIApplication.sharedApplication.idleTimerDisabled = false }
    }
}

private class UrlDocument(private val url: NSURL) : PickedDocument {
    override val name: String? get() = url.lastPathComponent

    override suspend fun readBytes(limit: Long): ByteArray = withContext(Dispatchers.IO) {
        val data = NSData.dataWithContentsOfURL(url) ?: error("cannot read ${url.lastPathComponent}")
        if (data.length.toLong() > limit) throw DocumentTooLargeException()
        data.toByteArray()
    }
}

/** Keeps the picker's delegate alive while it is shown (UIKit holds it weakly). */
private class PickerDelegate(
    private val onPicked: (List<NSURL>) -> Unit,
    private val onCancel: () -> Unit,
) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
        onPicked(didPickDocumentsAtURLs.filterIsInstance<NSURL>())
    }

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) = onCancel()
}

private fun contentTypes(mimeTypes: List<String>): List<UTType> =
    mimeTypes.mapNotNull { UTType.typeWithMIMEType(it) }.ifEmpty { listOf(UTTypeData) }

@Composable
actual fun rememberDocumentPicker(
    mimeTypes: List<String>,
    multiple: Boolean,
    onPicked: (List<PickedDocument>) -> Unit,
): () -> Unit {
    val callback by rememberUpdatedState(onPicked)
    val holder = remember { arrayOfNulls<PickerDelegate>(1) }
    return {
        val picker = UIDocumentPickerViewController(forOpeningContentTypes = contentTypes(mimeTypes), asCopy = true)
        picker.allowsMultipleSelection = multiple
        val delegate = PickerDelegate(
            onPicked = { urls -> holder[0] = null; callback(urls.map(::UrlDocument)) },
            onCancel = { holder[0] = null; callback(emptyList()) },
        )
        holder[0] = delegate
        picker.delegate = delegate
        topViewController()?.presentViewController(picker, animated = true, completion = null)
    }
}

@Composable
actual fun rememberDocumentSaver(
    mimeType: String,
    onResult: (SaveResult) -> Unit,
): (suggestedName: String, content: ByteArray) -> Unit {
    val callback by rememberUpdatedState(onResult)
    val holder = remember { arrayOfNulls<PickerDelegate>(1) }
    return { name, content ->
        try {
            val path = tempDir() + "/" + name
            FileSystem.SYSTEM.write(path.toPath()) { write(content) }
            val picker = UIDocumentPickerViewController(forExportingURLs = listOf(NSURL.fileURLWithPath(path)), asCopy = true)
            val delegate = PickerDelegate(
                onPicked = { holder[0] = null; callback(SaveResult.Saved) },
                onCancel = { holder[0] = null; callback(SaveResult.Cancelled) },
            )
            holder[0] = delegate
            picker.delegate = delegate
            topViewController()?.presentViewController(picker, animated = true, completion = null)
                ?: callback(SaveResult.Failed(IllegalStateException("no window")))
        } catch (e: Exception) {
            callback(SaveResult.Failed(e))
        }
    }
}

@Composable
actual fun rememberConfigurationChange(): () -> Boolean = remember { { false } }

@Composable
actual fun rememberToast(): (String) -> Unit = remember {
    { text ->
        val alert = UIAlertController.alertControllerWithTitle(title = null, message = text, preferredStyle = UIAlertControllerStyleAlert)
        topViewController()?.presentViewController(alert, animated = true, completion = null)
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, 2_500_000_000L), dispatch_get_main_queue()) {
            alert.dismissViewControllerAnimated(true, completion = null)
        }
    }
}

actual fun createBeeper(): Beeper = object : Beeper {
    // System sound 1057 ("Tink"): short and quiet enough to repeat.
    override fun beep(durationMs: Int) = AudioServicesPlaySystemSound(1057u)
    override fun release() = Unit
}
