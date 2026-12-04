package com.progeo.luaflasher.data

import com.progeo.core.security.SecretCipher
import com.progeo.luaflasher.m5.M5ProfileStore
import com.progeo.luaflasher.m5.M5Source
import com.progeo.luaflasher.router.RouterStore
import kotlinx.coroutines.runBlocking
import com.progeo.luaflasher.okio
import com.progeo.luaflasher.testFs
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A store whose file cannot be read must never overwrite it. On the JVM there is no Android
 * Keystore, so every decrypt fails: exactly the case of a lost key on the phone.
 */
class StoreGuardTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val cipher = SecretCipher("test")

    private fun profilesFile() = tmp.newFile("profiles.json").apply {
        writeText("""{"format":2,"profiles":[{"id":"a","name":"7011-01","config":"AAAAencrypted"}]}""")
    }

    @Test
    fun `profiles that cannot be decrypted are not overwritten`() = runBlocking {
        val file = profilesFile()
        val before = file.readText()
        val store = ProfileStore(testFs, file.okio, cipher)
        store.load()
        assertNotNull(store.loadError.value)
        assertTrue(store.profiles.value.isEmpty())
        assertFailsWith<StoreUnreadableException> { store.save(Profile(name = "new")) }
        assertFailsWith<StoreUnreadableException> { store.delete("a") }
        assertEquals(before, file.readText())
        assertTrue(tmp.root.listFiles()!!.any { it.name.startsWith("profiles.json.unreadable-") })
    }

    @Test
    fun `a write before the first load reads the file first`() = runBlocking {
        val file = profilesFile()
        val before = file.readText()
        // App start: the screen saves before load() has run.
        assertFailsWith<StoreUnreadableException> { ProfileStore(testFs, file.okio, cipher).save(Profile(name = "new")) }
        assertEquals(before, file.readText())
    }

    @Test
    fun `damaged profiles file is not overwritten`() = runBlocking {
        val file = tmp.newFile("profiles.json").apply { writeText("{\"profiles\":[{\"id\":") }
        val store = ProfileStore(testFs, file.okio, cipher)
        store.load()
        assertFailsWith<StoreUnreadableException> { store.save(Profile(name = "new")) }
        assertEquals("{\"profiles\":[{\"id\":", file.readText())
    }

    @Test
    fun `routers that cannot be decrypted are not overwritten`() = runBlocking {
        val file = tmp.newFile("routers.bin").apply { writeText("AAAAencrypted-routers") }
        val store = RouterStore(testFs, file.okio, cipher)
        store.load()
        assertNotNull(store.loadError.value)
        assertFailsWith<StoreUnreadableException> { store.delete("6009511745") }
        assertEquals("AAAAencrypted-routers", file.readText())
    }

    @Test
    fun `only one copy of the same unreadable file`() = runBlocking {
        val file = tmp.newFile("routers.bin").apply { writeText("AAAAencrypted-routers") }
        repeat(3) { RouterStore(testFs, file.okio, cipher).load() }
        assertEquals(1, tmp.root.listFiles()!!.count { it.name.startsWith("routers.bin.unreadable-") })
    }

    @Test
    fun `no file yet is not an error`() = runBlocking {
        val store = RouterStore(testFs, java.io.File(tmp.root, "routers.bin").okio, cipher)
        store.load()
        assertNull(store.loadError.value)
    }

    @Test
    fun `unreadable m5 profiles are written back unchanged`() = runBlocking {
        val file = tmp.newFile("m5-profiles.json").apply {
            writeText("""{"format":1,"profiles":[{"id":"m","name":"M5-01","config":"AAAAencrypted","source":"QR","savedAt":"2026-12-01T10:00+01:00"}]}""")
        }
        val store = M5ProfileStore(testFs, file.okio, cipher)
        store.load()
        // The file itself is readable: only that one profile is not.
        assertNull(store.loadError.value)
        assertTrue(store.profiles.value.isEmpty())
        // Deleting another id writes the file: the unreadable profile must still be in it.
        store.delete("other")
        assertTrue(file.readText().contains("\"id\":\"m\""))
        assertTrue(file.readText().contains("AAAAencrypted"))
        assertEquals(M5Source.QR.name, "QR")
    }
}
