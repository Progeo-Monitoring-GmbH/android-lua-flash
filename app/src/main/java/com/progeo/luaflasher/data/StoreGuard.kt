package com.progeo.luaflasher.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** A store refuses to write because its file could not be read: writing would overwrite what is in it. */
class StoreUnreadableException(val fileName: String, detail: String?) :
    IOException("$fileName could not be read${detail?.let { " ($it)" } ?: ""}. Nothing was saved, so the existing data stays as it is.")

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
        _error.value = "${file.name} could not be read (${e.javaClass.simpleName}). The app does not change it; " +
            "the data is still on the phone. Do not uninstall the app or clear its data."
        keepCopy()
    }

    /** Call under the store's lock before writing; [load] reads the file first if that has not happened yet. */
    fun checkWritable(load: () -> Unit) {
        if (!loaded) load()
        if (!loaded) throw StoreUnreadableException(file.name, _error.value?.let { "see the message on screen" })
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
