package com.progeo.teltonika.platform

import okio.FileSystem
import kotlin.random.Random

/** The device's file system (Okio has none in common code). */
internal expect val systemFileSystem: FileSystem

/** A cryptographically secure random source (for passwords). */
internal expect fun secureRandom(): Random
