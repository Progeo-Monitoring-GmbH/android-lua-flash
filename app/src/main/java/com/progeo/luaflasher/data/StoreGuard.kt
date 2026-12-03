package com.progeo.luaflasher.data

import com.progeo.lang.tr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** A store refuses to write because its file could not be read: writing would overwrite what is in it. */
class StoreUnreadableException(val fileName: String, detail: String?) :
    IOException(
        (detail?.let { " ($it)" } ?: "").let {
            tr(
                "$fileName could not be read$it. Nothing was saved, so the existing data stays as it is.",
                "$fileName konnte nicht gelesen werden$it. Es wurde nichts gespeichert, die vorhandenen Daten bleiben " +
                    "unverändert.",
            )
        },
    )

/**
 * Keeps an encrypted store from overwriting its file after a failed load. A store starts with an
 * empty list in memory; if it wrote before the file was read (app start) or after reading failed
 * (Keystore key gone, damaged file), every entry on disk would be lost.
 *
 * Rule: a store writes only after a successful load. A failed load keeps a copy of the file
 * (`<name>.unreadable-<time>`) and shows [error] until a later load succeeds.
 */
class StoreGuard(private val file: File) {
    private val _error = MutableStateFlow<String?>(null)

    /** Why the file could not be read; null when it was read (or does not exist yet). */
    val error: StateFlow<String?> = _error.asStateFlow()

    var loaded = false
        private set

    fun loadedOk() {
        loaded = true
        _error.value = null
    }

    fun loadFailed(e: Throwable) {
        loaded = false
        val name = file.name
        val type = e.javaClass.simpleName
        _error.value = tr(
            "$name could not be read ($type). The app does not change it; " +
                "the data is still on the phone. Do not uninstall the app or clear its data.",
            "$name konnte nicht gelesen werden ($type). Die App ändert die Datei nicht; " +
                "die Daten sind noch auf dem Handy. Deinstalliere die App nicht und lösche nicht ihre Daten.",
        )
        keepCopy()
    }

    /** Call under the store's lock before writing; [load] reads the file first if that has not happened yet. */
    fun checkWritable(load: () -> Unit) {
        if (!loaded) load()
        if (!loaded) {
            throw StoreUnreadableException(
                file.name,
                _error.value?.let { tr("see the message on screen", "siehe die Meldung auf dem Bildschirm") },
            )
        }
    }

    private fun keepCopy() {
        if (!file.isFile) return
        val dir = file.parentFile ?: return
        // One copy per file content is enough: do not fill the disk on every app start.
        if (dir.listFiles().orEmpty().any { it.name.startsWith(file.name + ".unreadable-") && it.length() == file.length() }) return
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        runCatching { file.copyTo(File(dir, "${file.name}.unreadable-$stamp")) }
    }
}
