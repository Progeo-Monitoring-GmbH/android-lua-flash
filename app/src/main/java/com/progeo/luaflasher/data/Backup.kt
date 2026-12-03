package com.progeo.luaflasher.data

import com.progeo.lang.tr
import com.progeo.luaflasher.core.m5.M5Config
import com.progeo.luaflasher.m5.M5Profile
import com.progeo.luaflasher.m5.M5ProfileStore
import com.progeo.luaflasher.m5.M5Source
import com.progeo.luaflasher.router.OutboxOp
import com.progeo.luaflasher.router.RouterRecord
import com.progeo.luaflasher.router.RouterStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.security.SecureRandom
import java.time.OffsetDateTime
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class WrongPasswordException : Exception(tr("Wrong password, or the file is damaged.", "Falsches Passwort, oder die Datei ist beschädigt."))

class BackupFormatException(message: String) : Exception(message)

/**
 * A password-encrypted file: PBKDF2-HMAC-SHA256 makes the key from the password, AES-256-GCM
 * encrypts and authenticates. The file is JSON so it is recognisable; everything but the
 * parameters is encrypted. Kind, format and iteration count are bound to the ciphertext.
 */
object BackupCrypto {
    const val KIND = "luaflasher-backup-encrypted"
    const val ITERATIONS = 310_000
    private const val FORMAT = 1

    fun seal(plain: ByteArray, password: CharArray, iterations: Int = ITERATIONS): String {
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(128, iv))
        cipher.updateAAD(aad(iterations))
        val data = cipher.doFinal(plain)
        val b64 = Base64.getEncoder()
        return buildJsonObject {
            put("kind", KIND)
            put("format", FORMAT)
            put("cipher", "AES-256-GCM")
            put("kdf", "PBKDF2WithHmacSHA256")
            put("iterations", iterations)
            put("salt", b64.encodeToString(salt))
            put("iv", b64.encodeToString(iv))
            put("data", b64.encodeToString(data))
        }.toString()
    }

    fun isSealed(json: JsonElement): Boolean = (json as? JsonObject)?.get("kind")?.jsonPrimitive?.contentOrNull == KIND

    fun open(envelope: JsonObject, password: CharArray): ByteArray {
        try {
            if (envelope["format"]?.jsonPrimitive?.int != FORMAT) {
                throw BackupFormatException(
                    tr("This backup was made by a newer app version.", "Diese Sicherung stammt von einer neueren App-Version."),
                )
            }
            val b64 = Base64.getDecoder()
            val iterations = envelope["iterations"]!!.jsonPrimitive.int
            val salt = b64.decode(envelope["salt"]!!.jsonPrimitive.content)
            val iv = b64.decode(envelope["iv"]!!.jsonPrimitive.content)
            val data = b64.decode(envelope["data"]!!.jsonPrimitive.content)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(128, iv))
            cipher.updateAAD(aad(iterations))
            return cipher.doFinal(data)
        } catch (e: AEADBadTagException) {
            throw WrongPasswordException()
        } catch (e: BackupFormatException) {
            throw e
        } catch (e: Exception) {
            val type = e.javaClass.simpleName
            throw BackupFormatException(tr("The backup file is damaged ($type).", "Die Sicherungsdatei ist beschädigt ($type)."))
        }
    }

    private fun aad(iterations: Int) = "$KIND/$FORMAT/$iterations".toByteArray()

    private fun key(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}

/** An M5 profile in a backup: its config.py as text. */
@Serializable
data class M5Entry(val id: String, val name: String, val source: String, val savedAt: String, val configPy: String)

/** Everything a backup holds. Encoded with [RouterStore.json] (snake_case), as the rescue files are. */
@Serializable
data class BackupContent(
    val kind: String = KIND,
    val format: Int = 1,
    val created: String = "",
    val profiles: List<Profile> = emptyList(),
    val m5Profiles: List<M5Entry> = emptyList(),
    val routers: List<RouterRecord> = emptyList(),
    val outbox: List<OutboxOp> = emptyList(),
) {
    val isEmpty: Boolean get() = profiles.isEmpty() && m5Profiles.isEmpty() && routers.isEmpty()

    operator fun plus(o: BackupContent) = copy(
        profiles = profiles + o.profiles,
        m5Profiles = m5Profiles + o.m5Profiles,
        routers = routers + o.routers,
        outbox = outbox + o.outbox,
    )

    fun summary(): String = listOfNotNull(
        tr("${profiles.size} profiles", "${profiles.size} Profile"),
        m5Profiles.size.takeIf { it > 0 }?.let { tr("$it M5 profiles", "$it M5-Profile") },
        tr("${routers.size} routers", "${routers.size} Router"),
    ).joinToString(", ")

    companion object {
        const val KIND = "luaflasher-backup"
        const val PROFILE_KIND = "luaflasher-profile"
        private val json get() = RouterStore.json

        fun encode(c: BackupContent): String = json.encodeToString(serializer(), c)

        /**
         * Reads one file: an encrypted backup ([password] needed), or a single file of the rescue
         * export (a profile, a router record, the router outbox). Returns null for an encrypted
         * backup without a password.
         */
        fun read(text: String, password: CharArray?): BackupContent? {
            val element = try {
                json.parseToJsonElement(text)
            } catch (e: Exception) {
                throw BackupFormatException(tr("Not a backup: the file is no JSON.", "Keine Sicherung: Die Datei ist kein JSON."))
            }
            if (BackupCrypto.isSealed(element)) {
                password ?: return null
                return read(String(BackupCrypto.open(element as JsonObject, password), Charsets.UTF_8), null)
            }
            return when {
                element is JsonArray && element.all { (it as? JsonObject)?.containsKey("op") == true } ->
                    BackupContent(outbox = json.decodeFromJsonElement(ListSerializer(OutboxOp.serializer()), element))
                element !is JsonObject -> throw BackupFormatException(notOurBackup)
                element.kind == KIND -> json.decodeFromJsonElement(serializer(), element)
                element.kind == PROFILE_KIND -> BackupContent(
                    profiles = listOf(
                        Profile(
                            id = element.str("id")
                                ?: throw BackupFormatException(tr("The profile file has no id.", "Die Profildatei hat keine ID.")),
                            name = element.str("name") ?: "unnamed",
                            config = element["config"] as? JsonObject ?: throw BackupFormatException(
                                tr("The profile file has no config.", "Die Profildatei hat keine Konfiguration."),
                            ),
                            boardReadAt = element.str("board_read_at"),
                        ),
                    ),
                )
                element.containsKey("serial") && element.containsKey("username") ->
                    BackupContent(routers = listOf(json.decodeFromJsonElement(RouterRecord.serializer(), element)))
                else -> throw BackupFormatException(notOurBackup)
            }
        }

        private val notOurBackup: String get() = tr("Not a backup of this app.", "Keine Sicherung dieser App.")

        private val JsonObject.kind get() = str("kind")
        private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    }
}

/** What a restore did. */
data class RestoreResult(
    val profilesAdded: Int,
    val profilesSkipped: Int,
    val m5Added: Int,
    val m5Skipped: Int,
    val routersAdded: Int,
    val routersSkipped: Int,
) {
    fun message(): String = buildString {
        append(tr("Restored: $profilesAdded profiles", "Wiederhergestellt: $profilesAdded Profile"))
        if (m5Added + m5Skipped > 0) append(tr(", $m5Added M5 profiles", ", $m5Added M5-Profile"))
        append(tr(", $routersAdded routers.", ", $routersAdded Router."))
        val skipped = profilesSkipped + m5Skipped + routersSkipped
        if (skipped > 0) {
            append(
                tr(
                    " Already on the phone and left as they are: $skipped.",
                    " Schon auf dem Handy und unverändert gelassen: $skipped.",
                ),
            )
        }
    }
}

/** A backup file: its text and what it holds. */
data class BackupExport(val text: String, val content: BackupContent, val missing: List<String>)

/**
 * Backup and restore of everything the phone alone knows: profiles (LUA and M5), routers with their
 * passwords, and the router changes not yet on the server.
 */
class BackupService(
    private val profiles: ProfileStore,
    private val m5Profiles: M5ProfileStore,
    private val routers: RouterStore,
) {
    /** Encrypts what the stores hold. [BackupExport.missing] names stores that could not be read. */
    suspend fun export(password: CharArray): BackupExport = withContext(Dispatchers.Default) {
        profiles.load()
        m5Profiles.load()
        routers.load()
        val missing = listOfNotNull(
            tr("profiles", "Profile").takeIf { profiles.loadError.value != null },
            tr("M5 profiles", "M5-Profile").takeIf { m5Profiles.loadError.value != null },
            tr("routers", "Router").takeIf { routers.loadError.value != null },
        )
        val content = BackupContent(
            created = OffsetDateTime.now().withNano(0).toString(),
            profiles = profiles.profiles.value,
            m5Profiles = m5Profiles.profiles.value.map { M5Entry(it.id, it.name, it.source.name, it.savedAt, it.config.render()) },
            routers = routers.routers.value,
            outbox = routers.outbox.value,
        )
        BackupExport(BackupCrypto.seal(BackupContent.encode(content).toByteArray(Charsets.UTF_8), password), content, missing)
    }

    /** Adds what the phone does not have yet; nothing on the phone is replaced. */
    suspend fun restore(content: BackupContent): RestoreResult = withContext(Dispatchers.Default) {
        // Parse everything before the first write: a broken entry stops the restore before it starts.
        val m5List = content.m5Profiles.map { e ->
            val source = runCatching { M5Source.valueOf(e.source) }.getOrDefault(M5Source.QR)
            M5Profile(e.id, e.name, M5Config.parse(e.configPy), source, e.savedAt)
        }
        val p = profiles.addMissing(content.profiles)
        val m5 = m5Profiles.addMissing(m5List)
        val r = routers.addMissing(content.routers, content.outbox)
        RestoreResult(
            profilesAdded = p, profilesSkipped = content.profiles.distinctBy { it.id }.size - p,
            m5Added = m5, m5Skipped = content.m5Profiles.distinctBy { it.id }.size - m5,
            routersAdded = r, routersSkipped = content.routers.distinctBy { it.serial }.size - r,
        )
    }
}
