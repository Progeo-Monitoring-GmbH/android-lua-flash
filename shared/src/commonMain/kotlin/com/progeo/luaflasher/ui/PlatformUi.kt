package com.progeo.luaflasher.ui

import androidx.compose.runtime.Composable

// What the screens need from the platform's UI: share sheet, documents, screen lock, toast, sound.

/** Shares a text file (log, boot log) through the system share sheet. */
@Composable
expect fun rememberShareText(): (fileName: String, text: String) -> Unit

/** Keeps the screen on while [on] (a sleeping phone may suspend USB or Wi-Fi). */
@Composable
expect fun KeepScreenOn(on: Boolean)

/** A document the user picked; read it with [readBytes]. */
interface PickedDocument {
    val name: String?

    /** The content; [DocumentTooLargeException] if it has more than [limit] bytes. */
    suspend fun readBytes(limit: Long = Long.MAX_VALUE): ByteArray
}

class DocumentTooLargeException : Exception("document too large")

/**
 * The system's document picker for [mimeTypes]; [onPicked] gets the chosen documents (empty if
 * cancelled). Call the returned function to open it.
 */
@Composable
expect fun rememberDocumentPicker(
    mimeTypes: List<String>,
    multiple: Boolean,
    onPicked: (List<PickedDocument>) -> Unit,
): () -> Unit

sealed interface SaveResult {
    data object Saved : SaveResult
    data object Cancelled : SaveResult
    data class Failed(val error: Throwable) : SaveResult
}

/**
 * Lets the user save a document (Android: "create document", iOS: export to Files). The returned
 * function takes the suggested name and the content; [onResult] says what happened. Android reads
 * the file back and fails if it differs.
 */
@Composable
expect fun rememberDocumentSaver(
    mimeType: String,
    onResult: (SaveResult) -> Unit,
): (suggestedName: String, content: ByteArray) -> Unit

/** Whether the screen is only being recreated (Android: rotation); then a job must not end. */
@Composable
expect fun rememberConfigurationChange(): () -> Boolean

/** A short message that does not need a place on the screen (Android: toast). */
@Composable
expect fun rememberToast(): (String) -> Unit

/** Short beeps for the antenna mode. */
interface Beeper {
    fun beep(durationMs: Int)
    fun release()
}

expect fun createBeeper(): Beeper
