package ru.health360.app.data

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "measurements", indices = [Index("type"), Index("measuredAt")])
data class Measurement(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val value1: Double,
    val value2: Double? = null,
    val unit: String,
    val note: String = "",
    val measuredAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "medicines")
data class Medicine(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val dose: String = "",
    val instructions: String = "",
    val active: Boolean = true,
    @ColumnInfo(defaultValue = "''") val schedule: String = "",
    val structuredSchedule: String? = null
)

@Entity(tableName = "reminders")
data class Reminder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val details: String = "",
    val hour: Int,
    val minute: Int,
    val weekdaysMask: Int = 127,
    val enabled: Boolean = true,
    @ColumnInfo(defaultValue = "0") val monthDay: Int = 0,
    val actionType: String? = null,
    val medicalAt: Long? = null,
    val medicalNotifyAt: Long? = null,
    @ColumnInfo(defaultValue = "0") val reportOfferResolved: Boolean = false,
    val lastHandledOccurrence: Long? = null,
    val lastHandledStatus: String? = null
)


@Entity(tableName = "medication_intakes", indices = [Index("medicineId"), Index("takenAt")])
data class MedicationIntake(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val medicineId: Long,
    val medicineName: String,
    val dose: String = "",
    val takenAt: Long = System.currentTimeMillis(),
    val note: String = "",
    val scheduledOccurrence: Long? = null
)

@Entity(tableName = "health_documents", indices = [Index("addedAt")])
data class HealthDocument(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val uri: String,
    val mimeType: String = "application/octet-stream",
    val addedAt: Long = System.currentTimeMillis(),
    val note: String = ""
)

@Dao interface HealthDao {
    @Query("SELECT * FROM measurements ORDER BY measuredAt DESC") fun measurements(): Flow<List<Measurement>>
    @Insert suspend fun addMeasurement(item: Measurement): Long
    @Update suspend fun updateMeasurement(item: Measurement)
    @Transaction suspend fun saveMeasurements(items: List<Measurement>) {
        items.forEach { if (it.id == 0L) addMeasurement(it) else updateMeasurement(it) }
    }
    @Delete suspend fun deleteMeasurement(item: Measurement)
    @Query("SELECT * FROM medicines ORDER BY name") fun medicines(): Flow<List<Medicine>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveMedicine(item: Medicine): Long
    @Query("SELECT * FROM reminders ORDER BY hour, minute") fun reminders(): Flow<List<Reminder>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertReminder(item: Reminder): Long
    @Transaction suspend fun saveReminder(item: Reminder): Long {
        val old = reminderById(item.id)
        val sameSchedule = old != null && old.hour == item.hour && old.minute == item.minute &&
            old.weekdaysMask == item.weekdaysMask && old.monthDay == item.monthDay &&
            ru.health360.app.reminders.ReminderRoute.action(old) == ru.health360.app.reminders.ReminderRoute.action(item) &&
            old.medicalAt == item.medicalAt && old.medicalNotifyAt == item.medicalNotifyAt
        return upsertReminder(item.copy(
            lastHandledOccurrence = if (sameSchedule) old?.lastHandledOccurrence else null,
            lastHandledStatus = if (sameSchedule) old?.lastHandledStatus else null))
    }
    @Query("UPDATE reminders SET lastHandledOccurrence = :occurrence, lastHandledStatus = :status WHERE id = :id AND enabled = 1 AND (lastHandledOccurrence IS NULL OR lastHandledOccurrence < :occurrence)")
    suspend fun updateReminderOccurrence(id: Long, occurrence: Long, status: String): Int
    @Transaction suspend fun markReminderOccurrence(id: Long, occurrence: Long, status: String, now: java.time.ZonedDateTime): Boolean {
        require(status == "completed" || status == "skipped")
        val reminder = reminderById(id) ?: return false
        if (!ru.health360.app.reminders.ReminderDates.isCurrentOccurrence(now, reminder, occurrence)) return false
        if (status == "completed" && ru.health360.app.reminders.ReminderRoute.action(reminder) == ru.health360.app.reminders.ReminderRoute.MEDICINES) return false
        return updateReminderOccurrence(id, occurrence, status) == 1
    }
    /** Return true only if this save also completed the current reminder.
     * A deliberate manual measurement is still saved for expired or skipped events. */
    @Transaction suspend fun saveMeasurementsFromReminder(id: Long, occurrence: Long, items: List<Measurement>, now: java.time.ZonedDateTime): Boolean {
        val reminder = reminderById(id)
        val expected = reminder?.let { ru.health360.app.reminders.ReminderRoute.measurementType(ru.health360.app.reminders.ReminderRoute.action(it)) }
        val completed = if (occurrence > 0L && reminder != null && expected != null && items.any { it.type == expected }) {
            check(reminder.lastHandledOccurrence != occurrence || reminder.lastHandledStatus != "completed") { "Reminder already completed" }
            markReminderOccurrence(id, occurrence, "completed", now)
        } else false
        // Both the measurement and any completion marker commit in the same transaction.
        saveMeasurements(items)
        return completed
    }
    @Query("UPDATE reminders SET reportOfferResolved = 1 WHERE id = :id AND medicalAt = :eventAt") suspend fun resolveReportOffer(id: Long, eventAt: Long): Int
    @Query("DELETE FROM reminders WHERE id = :id") suspend fun deleteReminder(id: Long)
    @Query("DELETE FROM medicines WHERE id = :id") suspend fun deleteMedicine(id: Long)
    @Query("SELECT * FROM medication_intakes ORDER BY takenAt DESC") fun intakes(): Flow<List<MedicationIntake>>
    @Insert suspend fun addIntake(item: MedicationIntake): Long
    @Query("SELECT * FROM medication_intakes WHERE scheduledOccurrence = :occurrence") suspend fun intakesAt(occurrence: Long): List<MedicationIntake>
    @Transaction suspend fun confirmMedicationEvent(occurrence: Long, chosen: Map<Long, Pair<String, String>>, zone: java.time.ZoneId): Int {
        val now = System.currentTimeMillis()
        if (occurrence <= 0L || occurrence > now || now - occurrence > 24 * 60 * 60_000L) return 0
        val existing = intakesAt(occurrence).map { it.medicineId }.toSet()
        val eligible = MedicationEvents.at(exportMedicines(), occurrence, zone).entries
            .filter { it.confirm && chosen[it.medicineId] == (it.name to it.dose) && it.medicineId !in existing }
        eligible.forEach { entry ->
            addIntake(MedicationIntake(medicineId = entry.medicineId, medicineName = entry.name, dose = entry.dose,
                takenAt = now, scheduledOccurrence = occurrence))
        }
        return eligible.size
    }
    @Query("SELECT * FROM health_documents ORDER BY addedAt DESC") fun documents(): Flow<List<HealthDocument>>
    @Insert suspend fun addDocument(item: HealthDocument): Long
    @Update suspend fun updateDocument(item: HealthDocument): Int
    @Query("DELETE FROM health_documents WHERE id = :id") suspend fun deleteDocument(id: Long)
    @Query("DELETE FROM health_documents") suspend fun clearDocuments()
    @Insert suspend fun insertDocuments(items: List<HealthDocument>)
    @Transaction suspend fun replaceFullBackup(payload: ru.health360.app.BackupPayload, documents: List<HealthDocument>?) {
        replaceBackup(payload.measurements, payload.medicines, payload.reminders, payload.intakes)
        if (documents != null) { clearDocuments(); insertDocuments(documents) }
    }
    @Transaction suspend fun eraseDiary() {
        clearMeasurements(); clearMedicines(); clearReminders(); clearIntakes(); clearDocuments()
    }
    @Query("DELETE FROM measurements") suspend fun clearMeasurements()
    @Query("DELETE FROM medicines") suspend fun clearMedicines()
    @Query("DELETE FROM reminders") suspend fun clearReminders()
    @Query("DELETE FROM medication_intakes") suspend fun clearIntakes()
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertMeasurements(items: List<Measurement>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertMedicines(items: List<Medicine>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertReminders(items: List<Reminder>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertIntakes(items: List<MedicationIntake>)
    @Query("SELECT * FROM medication_intakes ORDER BY takenAt DESC") suspend fun exportIntakes(): List<MedicationIntake>
    @Query("SELECT * FROM health_documents ORDER BY addedAt DESC") suspend fun exportDocuments(): List<HealthDocument>
    @Transaction suspend fun replaceBackup(measurements: List<Measurement>, medicines: List<Medicine>, reminders: List<Reminder>, intakes: List<MedicationIntake>) {
        clearMeasurements(); clearMedicines(); clearReminders(); clearIntakes()
        if (measurements.isNotEmpty()) insertMeasurements(measurements)
        if (medicines.isNotEmpty()) insertMedicines(medicines)
        if (reminders.isNotEmpty()) insertReminders(reminders)
        if (intakes.isNotEmpty()) insertIntakes(intakes)
    }
    @Transaction suspend fun snapshotBackup(): ru.health360.app.BackupPayload =
        ru.health360.app.BackupPayload(measurements = exportMeasurements(), medicines = exportMedicines(), reminders = exportReminders(), intakes = exportIntakes())
    @Transaction suspend fun snapshotWithDocuments(): Pair<ru.health360.app.BackupPayload, List<HealthDocument>> =
        snapshotBackup() to exportDocuments()
    @Query("SELECT * FROM reminders WHERE id = :id LIMIT 1") suspend fun reminderById(id: Long): Reminder?
    @Query("SELECT * FROM measurements ORDER BY measuredAt DESC") suspend fun exportMeasurements(): List<Measurement>
    @Query("SELECT * FROM medicines ORDER BY name") suspend fun exportMedicines(): List<Medicine>
    @Query("SELECT * FROM reminders ORDER BY hour, minute") suspend fun exportReminders(): List<Reminder>
}

@Database(entities = [Measurement::class, Medicine::class, Reminder::class, MedicationIntake::class, HealthDocument::class], version = 8, exportSchema = true)
abstract class HealthDatabase : RoomDatabase() {
    abstract fun dao(): HealthDao
    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE medicines ADD COLUMN schedule TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE TABLE IF NOT EXISTS medication_intakes (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, medicineId INTEGER NOT NULL, medicineName TEXT NOT NULL, dose TEXT NOT NULL, takenAt INTEGER NOT NULL, note TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_medication_intakes_medicineId ON medication_intakes(medicineId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_medication_intakes_takenAt ON medication_intakes(takenAt)")
                db.execSQL("CREATE TABLE IF NOT EXISTS health_documents (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, uri TEXT NOT NULL, mimeType TEXT NOT NULL, addedAt INTEGER NOT NULL, note TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_health_documents_addedAt ON health_documents(addedAt)")
            }
        }
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE reminders ADD COLUMN monthDay INTEGER NOT NULL DEFAULT 0")
            }
        }
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE reminders ADD COLUMN actionType TEXT")
            }
        }
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE medicines ADD COLUMN structuredSchedule TEXT")
            }
        }
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE medication_intakes ADD COLUMN scheduledOccurrence INTEGER")
            }
        }
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE reminders ADD COLUMN medicalAt INTEGER")
                db.execSQL("ALTER TABLE reminders ADD COLUMN medicalNotifyAt INTEGER")
                db.execSQL("ALTER TABLE reminders ADD COLUMN reportOfferResolved INTEGER NOT NULL DEFAULT 0")
            }
        }
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE reminders ADD COLUMN lastHandledOccurrence INTEGER")
                db.execSQL("ALTER TABLE reminders ADD COLUMN lastHandledStatus TEXT")
            }
        }
        @Volatile private var INSTANCE: HealthDatabase? = null
        fun get(context: Context): HealthDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: openEncrypted(context.applicationContext).also { INSTANCE = it }
        }

        // Experimental integration: all callers must open on a background dispatcher.
        // Never re-create the diary from a stale plaintext source after committing.
        private fun openEncrypted(context: Context): HealthDatabase {
            val source = context.getDatabasePath("health360.db")
            val name = "health360-encrypted.db"
            val destination = context.getDatabasePath(name)
            val stateDir = java.io.File(context.noBackupFilesDir, "diary-db")
            val marker = java.io.File(stateDir, "committed")
            check(!marker.exists() || destination.isFile) { "Committed encrypted diary unavailable" }
            val envelope = DatabaseKeyEnvelope(java.io.File(stateDir, "key-envelope"), "health360-db-wrap-v1")
            val markerExists = listOf("", ".bak", ".new").any { java.io.File(marker.path + it).exists() }
            val fresh = !markerExists && !source.exists()
            val key = DatabaseCipherMigration.prepareFreshAware(source, destination, envelope, fresh)
            var room: HealthDatabase? = null
            try {
                room = Room.databaseBuilder(context, HealthDatabase::class.java, name)
                    .openHelperFactory(PreservingCipherFactory(key))
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)
                    .apply { if (fresh) setJournalMode(RoomDatabase.JournalMode.TRUNCATE) }
                    .build()
                val opened = room.openHelper.writableDatabase
                opened.query("PRAGMA integrity_check").use { cursor ->
                    check(cursor.moveToFirst() && cursor.getString(0) == "ok" && !cursor.moveToNext())
                }
                opened.query("PRAGMA wal_checkpoint(FULL)").use { cursor ->
                    check(cursor.moveToFirst() && cursor.getInt(0) == 0) { "Encrypted diary checkpoint failed" }
                }
                check(destination.isFile && destination.length() > 0) { "Encrypted diary not persisted" }
                val atomic = android.util.AtomicFile(marker)
                val stream = atomic.startWrite()
                try {
                    stream.write(byteArrayOf(1))
                    atomic.finishWrite(stream)
                } catch (e: Exception) {
                    atomic.failWrite(stream)
                    throw e
                }
                check(marker.isFile && marker.readBytes().contentEquals(byteArrayOf(1)))
                // The verified encrypted Room database is now authoritative.
                // Remove only the obsolete app-private plaintext database and SQLite sidecars.
                // Never remove documents, the committed database or its key here.
                if (listOf("", "-wal", "-shm", "-journal").any { java.io.File(source.path + it).exists() }) {
                    android.database.sqlite.SQLiteDatabase.deleteDatabase(source)
                    check(listOf("", "-wal", "-shm", "-journal").none { java.io.File(source.path + it).exists() }) {
                        "Old plaintext diary cleanup incomplete"
                    }
                }
                return room
            } catch (e: Exception) {
                room?.close()
                throw e
            } finally { key.fill(0) }
        }
    }
}
