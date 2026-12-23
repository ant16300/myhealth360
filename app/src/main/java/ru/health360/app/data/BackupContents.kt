package ru.health360.app.data

/** Counts from the successfully verified backup, not the live database. */
internal data class BackupContents(
    val measurements: Int,
    val medicines: Int,
    val documents: Int,
    val reminders: Int,
    val intakes: Int
) {
    init { require(listOf(measurements, medicines, documents, reminders, intakes).all { it >= 0 }) }

    fun encode(): String = listOf(measurements, medicines, documents, reminders, intakes).joinToString(":", prefix = "1:")

    companion object {
        fun decode(value: String?): BackupContents? {
            val parts = value?.split(':') ?: return null
            if (parts.size != 6 || parts.first() != "1") return null
            val counts = parts.drop(1).map { it.toIntOrNull() ?: return null }
            if (counts.any { it < 0 }) return null
            return BackupContents(counts[0], counts[1], counts[2], counts[3], counts[4])
        }
    }
}
