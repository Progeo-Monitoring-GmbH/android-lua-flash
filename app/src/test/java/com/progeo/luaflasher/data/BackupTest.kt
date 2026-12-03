package com.progeo.luaflasher.data

import com.progeo.luaflasher.router.OutboxOp
import com.progeo.luaflasher.router.RouterAccess
import com.progeo.luaflasher.router.RouterRecord
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackupTest {
    // Few iterations: the tests check the format, not the work factor.
    private fun seal(text: String, pw: String) = BackupCrypto.seal(text.toByteArray(), pw.toCharArray(), iterations = 1000)

    private val content = BackupContent(
        created = "2026-12-03T12:00+01:00",
        profiles = listOf(
            Profile(
                id = "a04991f3", name = "7011-01", boardReadAt = null,
                config = buildJsonObject {
                    put("wifi", buildJsonObject { put("ssid", "site"); put("pwd", "wifi-secret") })
                    put("control", buildJsonObject { put("token", "XXXXXXXXXXXXXXXX") })
                },
            ),
        ),
        m5Profiles = listOf(M5Entry("m1", "M5-01", "QR", "2026-12-01T10:00+01:00", "DEVICE_HASH = 'M5-01'\n")),
        routers = listOf(
            RouterRecord(
                serial = "6009511745", model = "RUT901", pendingPassword = "new-router-password",
                factoryPassword = "label-password", access = RouterAccess("smartex7011-1", "wifi-key"),
            ),
        ),
        outbox = listOf(OutboxOp.SaveRecord("6009511745"), OutboxOp.SaveCredentials("6009511745")),
    )

    @Test
    fun `backup reads back the same`() {
        val text = seal(BackupContent.encode(content), "correct horse")
        assertEquals(content, BackupContent.read(text, "correct horse".toCharArray()))
    }

    @Test
    fun `secrets are not readable in the file`() {
        val text = seal(BackupContent.encode(content), "correct horse")
        listOf("wifi-secret", "XXXXXXXXXXXXXXXX", "new-router-password", "label-password", "7011-01", "6009511745").forEach {
            assertFalse(it in text, "$it is in the file")
        }
        assertTrue(BackupCrypto.isSealed(Json.parseToJsonElement(text)))
    }

    @Test
    fun `wrong password`() {
        val text = seal(BackupContent.encode(content), "correct horse")
        assertFailsWith<WrongPasswordException> { BackupContent.read(text, "wrong horse".toCharArray()) }
    }

    @Test
    fun `encrypted backup without a password asks for one`() {
        assertNull(BackupContent.read(seal(BackupContent.encode(content), "correct horse"), null))
    }

    @Test
    fun `changed iteration count is refused`() {
        val sealed = Json.parseToJsonElement(seal("x", "correct horse")).jsonObject
        val tampered = JsonObject(sealed + ("iterations" to JsonPrimitive(1))).toString()
        assertFailsWith<WrongPasswordException> { BackupContent.read(tampered, "correct horse".toCharArray()) }
    }

    @Test
    fun `newer format is refused with a clear message`() {
        val sealed = Json.parseToJsonElement(seal("x", "pw")).jsonObject
        val newer = JsonObject(sealed + ("format" to JsonPrimitive(2))).toString()
        val e = assertFailsWith<BackupFormatException> { BackupContent.read(newer, "pw".toCharArray()) }
        assertTrue("newer" in e.message!!)
    }

    @Test
    fun `rescue files - profile, router, outbox`() {
        val profile = """{"kind":"luaflasher-profile","format":1,"id":"a04991f3","name":"7011-01","config":{"wifi":{"ssid":"site"}}}"""
        val router = """{"serial":"6009511745","model":"RUT901","username":"admin","pending_password":"pw","access":{"ssid":"smartex7011-1"}}"""
        val outbox = """[{"op":"record","serial":"6009511745"},{"op":"credentials","serial":"6009511745"}]"""
        val all = listOf(profile, router, outbox).map { BackupContent.read(it, null)!! }.reduce(BackupContent::plus)
        assertEquals("7011-01", all.profiles.single().name)
        assertEquals("pw", all.routers.single().pendingPassword)
        assertEquals("smartex7011-1", all.routers.single().access?.ssid)
        assertEquals(2, all.outbox.size)
    }

    @Test
    fun `other json is no backup`() {
        assertFailsWith<BackupFormatException> { BackupContent.read("""{"hello":1}""", null) }
        assertFailsWith<BackupFormatException> { BackupContent.read("not json", null) }
    }

    @Test
    fun `restore message`() {
        assertEquals(
            "Restored: 7 profiles, 8 routers. Already on the phone and left as they are: 1.",
            RestoreResult(7, 1, 0, 0, 8, 0).message(),
        )
    }
}
