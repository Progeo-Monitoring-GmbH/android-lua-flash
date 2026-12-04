package com.progeo.teltonika.platform

import okio.FileSystem
import java.security.SecureRandom
import kotlin.random.Random
import kotlin.random.asKotlinRandom

internal actual val systemFileSystem: FileSystem get() = FileSystem.SYSTEM

internal actual fun secureRandom(): Random = SecureRandom().asKotlinRandom()
