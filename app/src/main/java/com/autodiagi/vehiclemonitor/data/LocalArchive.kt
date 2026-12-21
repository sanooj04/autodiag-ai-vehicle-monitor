package com.autodiagi.vehiclemonitor.data

import android.database.Cursor
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.*
import java.security.SecureRandom
import java.util.zip.*
import javax.crypto.*
import javax.crypto.spec.*

// Export typed values only. Never execute SQL or use identifiers supplied by an archive.
internal object LocalArchive {
    private const val MAGIC = 0x41444936
    private const val LIMIT = 16 * 1024 * 1024
    private val tables = listOf("vehicle_profile","trips","sensor_samples","baselines","maintenance_logs",
        "recording_sessions","telemetry_samples","recording_evidence","diagnostic_scans","maintenance_schedules",
        "maintenance_events","vehicle_alerts","vehicle_abnormality_events","fill_ups")
    private fun cipher(password: String, salt: ByteArray, mode: Int, iv: ByteArray? = null): Cipher {
        require(password.length >= 12) { "Use at least 12 characters" }
        val spec = PBEKeySpec(password.toCharArray(), salt, 210000, 256)
        val secret = try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
            finally { spec.clearPassword() }
        val key = SecretKeySpec(secret, "AES")
        secret.fill(0)
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            if (iv == null) init(mode, key) else init(mode, key, GCMParameterSpec(128,iv))
        }
    }
    private fun fields(db: SupportSQLiteDatabase, table: String) =
        db.query("SELECT * FROM $table LIMIT 0").use { it.columnNames.sorted() }
    private fun size(db: SupportSQLiteDatabase, table: String) =
        db.query("SELECT COUNT(*) FROM $table").use { it.moveToFirst(); it.getLong(0) }
    private fun columns(names: List<String>) = names.joinToString(",") { "\"$it\"" }

    suspend fun backup(room: AppDatabase, password: String, target: OutputStream) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val aes = cipher(password,salt,Cipher.ENCRYPT_MODE)
        val packed = ByteArrayOutputStream()
        room.withTransaction {
            require(room.recordingSessionDao().getActiveSession() == null) { "Stop recording first" }
            val db = room.openHelper.writableDatabase
            DataOutputStream(GZIPOutputStream(packed)).use { out ->
                for (table in tables) {
                    val names = fields(db,table)
                    out.writeUTF(table)
                    out.writeUTF(columns(names))
                    out.writeLong(size(db,table))
                    db.query("SELECT "+columns(names)+" FROM $table").use { cursor ->
                        while (cursor.moveToNext()) {
                            for (i in names.indices) {
                                val type = cursor.getType(i)
                                out.writeByte(type)
                                when(type) {
                                    Cursor.FIELD_TYPE_INTEGER -> out.writeLong(cursor.getLong(i))
                                    Cursor.FIELD_TYPE_FLOAT -> out.writeDouble(cursor.getDouble(i))
                                    Cursor.FIELD_TYPE_STRING -> {
                                        val bytes = cursor.getString(i).toByteArray()
                                        out.writeInt(bytes.size)
                                        out.write(bytes)
                                    }
                                    else -> require(type == Cursor.FIELD_TYPE_NULL)
                                }
                            }
                            require(packed.size() < LIMIT && out.size() < 256 * 1024 * 1024) { "Archive too large. Export recordings individually." }
                        }
                    }
                }
            }
        }
        require(aes.iv.size == 12 && packed.size() < LIMIT)
        DataOutputStream(target).apply {
            writeInt(MAGIC)
            write(salt)
            write(aes.iv)
            write(aes.doFinal(packed.toByteArray()))
            flush()
        }
    }

    suspend fun restore(room: AppDatabase, password: String, source: InputStream) {
        val raw = DataInputStream(source.buffered())
        require(raw.readInt() == MAGIC) { "Unsupported backup format" }
        val salt = ByteArray(16).also { raw.readFully(it) }
        val iv = ByteArray(12).also { raw.readFully(it) }
        val data = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = raw.read(buf)
            if (n < 0) break
            require(data.size()+n <= LIMIT+16)
            data.write(buf,0,n)
        }
        val plain = cipher(password,salt,Cipher.DECRYPT_MODE,iv).doFinal(data.toByteArray())
        DataInputStream(GZIPInputStream(plain.inputStream())).use { input ->
            room.withTransaction {
                val db = room.openHelper.writableDatabase
                require(tables.all { size(db,it) == 0L }) { "Restore requires an empty database. Existing records were retained." }
                for (table in tables) {
                    val names = fields(db,table)
                    require(input.readUTF() == table && input.readUTF() == columns(names))
                    val count = input.readLong()
                    require(count in 0..10000000L)
                    db.compileStatement("INSERT INTO $table ("+columns(names)+") VALUES ("+names.joinToString(",") { "?" }+")").use { insert ->
                        repeat(count.toInt()) {
                            names.indices.forEach { i ->
                                when (input.readUnsignedByte()) {
                                    Cursor.FIELD_TYPE_NULL -> insert.bindNull(i+1)
                                    Cursor.FIELD_TYPE_INTEGER -> insert.bindLong(i+1,input.readLong())
                                    Cursor.FIELD_TYPE_FLOAT -> insert.bindDouble(i+1,input.readDouble().also { require(it.isFinite()) })
                                    Cursor.FIELD_TYPE_STRING -> {
                                        val n = input.readInt()
                                        require(n in 0..2_000_000)
                                        insert.bindString(i+1,ByteArray(n).also { input.readFully(it) }.decodeToString())
                                    }
                                    else -> error("Invalid field")
                                }
                            }
                            insert.executeInsert()
                        }
                    }
                }
                require(input.read() == -1 && room.recordingSessionDao().getActiveSession() == null)
            }
        }
    }
}
