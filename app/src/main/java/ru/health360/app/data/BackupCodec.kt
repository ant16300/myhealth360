package ru.health360.app.data

import com.google.gson.Gson
import com.google.gson.JsonParser
import ru.health360.app.BackupPayload
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Versioned, authenticated, portable backup. No device-specific keys. */
object BackupCodec {
    private val magic = "MZBACKUP2".toByteArray(Charsets.US_ASCII)
    private const val maxBytes = 16 * 1024 * 1024
    private const val saltLength = 16
    private const val nonceLength = 12
    private val random = SecureRandom()

    fun isEncrypted(bytes: ByteArray): Boolean = bytes.size >= magic.size &&
        bytes.copyOfRange(0, magic.size).contentEquals(magic)

    fun readLimited(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            require(out.size() + n <= maxBytes) { "Файл слишком большой" }
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private fun cipher(mode: Int, password: String, salt: ByteArray, nonce: ByteArray): Cipher {
        val spec = PBEKeySpec(password.toCharArray(), salt, 600_000, 256)
        val key = try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
            finally { spec.clearPassword() }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
                updateAAD(magic + salt + nonce)
            }
        } finally { key.fill(0) }
    }

    fun encrypt(json: String, password: String): ByteArray {
        require(password.length >= 8)
        val plain = json.toByteArray(Charsets.UTF_8)
        require(plain.size <= maxBytes - magic.size - saltLength - nonceLength - 16)
        val salt = ByteArray(saltLength).also(random::nextBytes)
        val nonce = ByteArray(nonceLength).also(random::nextBytes)
        return try { magic + salt + nonce + cipher(Cipher.ENCRYPT_MODE, password, salt, nonce).doFinal(plain) }
        finally { plain.fill(0) }
    }

    fun decrypt(bytes: ByteArray, password: String): String {
        val offset = magic.size + saltLength + nonceLength
        require(isEncrypted(bytes) && bytes.size in (offset + 16)..maxBytes)
        val salt = bytes.copyOfRange(magic.size, magic.size + saltLength)
        val nonce = bytes.copyOfRange(magic.size + saltLength, offset)
        val plain = cipher(Cipher.DECRYPT_MODE, password, salt, nonce).doFinal(bytes, offset, bytes.size - offset)
        return try { plain.toString(Charsets.UTF_8) } finally { plain.fill(0) }
    }

    fun parse(json: String): BackupPayload {
        val root = JsonParser.parseString(json).asJsonObject
        val version = root.get("formatVersion")?.asInt
        require(version == 1 || version == 2)
        if (version == 2) require(root.get("archive")?.isJsonArray == true)
        else require(!root.has("archive") || root.get("archive").isJsonNull)
        val fields = mapOf(
            "measurements" to listOf("id", "type", "value1", "unit", "note", "measuredAt"),
            "medicines" to listOf("id", "name", "dose", "instructions", "active", "schedule"),
            "reminders" to listOf("id", "title", "details", "hour", "minute", "weekdaysMask", "enabled"),
            "intakes" to listOf("id", "medicineId", "medicineName", "dose", "takenAt", "note")
        )
        fields.forEach { (name, required) ->
            val rows = root.getAsJsonArray(name) ?: error("Отсутствует раздел")
            require(rows.size() <= 100_000)
            val ids = HashSet<Long>()
            rows.forEach { row ->
                val obj = row.asJsonObject
                require(required.all { obj.has(it) && obj.get(it).isJsonPrimitive })
                val id = obj.get("id").asLong
                require(id > 0 && ids.add(id))
            }
        }
        val payload = Gson().fromJson(root, BackupPayload::class.java)
        require(payload.appearanceMode == null || payload.appearanceMode in setOf("light", "dark", "system"))
        require(payload.measurements.all { it.type.isNotBlank() && it.value1.isFinite() && (it.value2?.isFinite() != false) && it.measuredAt > 0 })
        require(payload.medicines.all { it.name.isNotBlank() })
        payload.medicines.forEach { MedicationSchedules.decode(it.structuredSchedule) }
        require(payload.reminders.all { it.title.isNotBlank() && it.hour in 0..23 && it.minute in 0..59 && it.weekdaysMask in 0..127 && it.monthDay in 0..31 })
        require(payload.reminders.all { ru.health360.app.reminders.MedicalEvents.valid(it) })
        require(payload.reminders.all {
            (it.lastHandledOccurrence == null && it.lastHandledStatus == null) ||
                ((it.lastHandledOccurrence ?: 0L) > 0L && it.lastHandledStatus in setOf("completed", "skipped"))
        })
        require(payload.intakes.all { it.takenAt > 0 && (it.scheduledOccurrence == null || it.scheduledOccurrence in 1L..it.takenAt) })
        if (version == 2) ArchiveBackup.validate(requireNotNull(payload.archive))
        return payload
    }
}
