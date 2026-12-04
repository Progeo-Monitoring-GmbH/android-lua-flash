package com.progeo.luaflasher

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toOkioPath
import java.io.File

/** The app's HTTP client on the JVM, as AndroidPlatform builds it. */
fun testHttpClient(): HttpClient = HttpClient(OkHttp)

val testFs: FileSystem = FileSystem.SYSTEM

val File.okio: Path get() = toOkioPath()
