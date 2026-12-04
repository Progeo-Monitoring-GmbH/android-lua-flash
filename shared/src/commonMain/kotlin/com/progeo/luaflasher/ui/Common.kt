package com.progeo.luaflasher.ui

import com.progeo.luaflasher.platform.fixed

fun formatBytes(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> (bytes / 1024.0 / 1024.0).fixed(1) + " MB"
    bytes >= 1024 -> (bytes / 1024.0).fixed(0) + " KB"
    else -> "$bytes B"
}
