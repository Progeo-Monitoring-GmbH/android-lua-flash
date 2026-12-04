package com.progeo.luaflasher.platform

import okio.FileSystem
import okio.Path

// java.io.File conveniences for Okio, so the stores read the same on both platforms.

fun FileSystem.readText(path: Path): String = read(path) { readUtf8() }

fun FileSystem.writeText(path: Path, text: String) = write(path) { writeUtf8(text) }

fun FileSystem.readBytes(path: Path): ByteArray = read(path) { readByteArray() }

fun FileSystem.writeBytes(path: Path, bytes: ByteArray) = write(path) { write(bytes) }

fun FileSystem.isFile(path: Path): Boolean = metadataOrNull(path)?.isRegularFile == true

fun FileSystem.isDirectory(path: Path): Boolean = metadataOrNull(path)?.isDirectory == true

/** The file's size, 0 if it does not exist (like `File.length()`). */
fun FileSystem.sizeOf(path: Path): Long = metadataOrNull(path)?.size ?: 0L

/** The entries of [dir]; none if it does not exist. */
fun FileSystem.children(dir: Path): List<Path> = listOrNull(dir).orEmpty()

/** Deletes [path] and everything below it, if it exists. */
fun FileSystem.deleteAll(path: Path) = deleteRecursively(path, mustExist = false)

/**
 * Writes [bytes] to a temporary file next to [path] and moves it over [path], so a crash never
 * leaves half a file. With [sync] the data is on the disk before the move.
 */
fun FileSystem.writeAtomically(path: Path, bytes: ByteArray, sync: Boolean = false) {
    val dir = requireNotNull(path.parent) { "$path has no directory" }
    createDirectories(dir)
    val tmp = dir / (path.name + ".tmp")
    if (sync) {
        val handle = openReadWrite(tmp)
        try {
            handle.resize(0)
            handle.write(0, bytes, 0, bytes.size)
            handle.flush()
        } finally {
            handle.close()
        }
    } else {
        write(tmp) { write(bytes) }
    }
    atomicMove(tmp, path)
}
