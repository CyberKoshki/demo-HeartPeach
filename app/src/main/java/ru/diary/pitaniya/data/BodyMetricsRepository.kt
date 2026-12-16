package ru.diary.pitaniya.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.Locale

@Entity(
    tableName = "weight_entries",
    indices = [Index(value = ["date"], unique = true)],
)
@Serializable
data class WeightEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: String,
    val weightKg: Double,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

@Entity(
    tableName = "body_measurements",
    indices = [
        Index(value = ["parameterKey"]),
        Index(value = ["date", "parameterKey"], unique = true),
    ],
)
@Serializable
data class BodyMeasurement(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: String,
    val parameterName: String,
    val parameterKey: String,
    val valueCm: Double,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

@Dao
interface BodyMetricsDao {
    @Query("SELECT * FROM weight_entries ORDER BY date ASC, id ASC")
    fun observeWeights(): Flow<List<WeightEntry>>

    @Query("SELECT * FROM weight_entries ORDER BY date ASC, id ASC")
    suspend fun getAllWeights(): List<WeightEntry>

    @Query("SELECT * FROM weight_entries WHERE date = :date LIMIT 1")
    suspend fun getWeightForDate(date: String): WeightEntry?

    @Query("SELECT * FROM weight_entries WHERE id = :id LIMIT 1")
    suspend fun getWeight(id: Long): WeightEntry?

    @Insert
    suspend fun insertWeight(entry: WeightEntry): Long

    @Insert
    suspend fun insertWeights(entries: List<WeightEntry>)

    @Update
    suspend fun updateWeight(entry: WeightEntry)

    @Query("DELETE FROM weight_entries WHERE id = :id")
    suspend fun deleteWeight(id: Long)

    @Query("DELETE FROM weight_entries")
    suspend fun deleteAllWeights()

    @Query("SELECT * FROM body_measurements ORDER BY date ASC, parameterKey ASC, id ASC")
    fun observeMeasurements(): Flow<List<BodyMeasurement>>

    @Query("SELECT * FROM body_measurements ORDER BY date ASC, parameterKey ASC, id ASC")
    suspend fun getAllMeasurements(): List<BodyMeasurement>

    @Query("SELECT * FROM body_measurements WHERE date = :date AND parameterKey = :parameterKey LIMIT 1")
    suspend fun getMeasurementForDate(date: String, parameterKey: String): BodyMeasurement?

    @Query("SELECT * FROM body_measurements WHERE id = :id LIMIT 1")
    suspend fun getMeasurement(id: Long): BodyMeasurement?

    @Insert
    suspend fun insertMeasurement(entry: BodyMeasurement): Long

    @Insert
    suspend fun insertMeasurements(entries: List<BodyMeasurement>)

    @Update
    suspend fun updateMeasurement(entry: BodyMeasurement)

    @Query("DELETE FROM body_measurements WHERE id = :id")
    suspend fun deleteMeasurement(id: Long)

    @Query("DELETE FROM body_measurements")
    suspend fun deleteAllMeasurements()
}

class DuplicateTrackingEntryException(message: String) : IllegalArgumentException(message)

class BodyMetricsRepository(private val dao: BodyMetricsDao) {
    fun observeWeights(): Flow<List<WeightEntry>> = dao.observeWeights()

    fun observeMeasurements(): Flow<List<BodyMeasurement>> = dao.observeMeasurements()

    suspend fun addWeight(date: LocalDate, weightKg: Double) {
        requirePositiveFinite(weightKg, "Вес должен быть положительным числом.")
        if (dao.getWeightForDate(date.toString()) != null) {
            throw DuplicateTrackingEntryException("За эту дату вес уже записан.")
        }
        val now = System.currentTimeMillis()
        dao.insertWeight(
            WeightEntry(
                date = date.toString(),
                weightKg = weightKg,
                createdAtMillis = now,
                updatedAtMillis = now,
            ),
        )
    }

    suspend fun updateWeight(id: Long, date: LocalDate, weightKg: Double) {
        require(id > 0) { "Не удалось определить запись веса." }
        requirePositiveFinite(weightKg, "Вес должен быть положительным числом.")
        val current = dao.getWeight(id) ?: throw IllegalArgumentException("Запись веса не найдена.")
        val duplicate = dao.getWeightForDate(date.toString())
        if (duplicate != null && duplicate.id != id) {
            throw DuplicateTrackingEntryException("За эту дату вес уже записан.")
        }
        dao.updateWeight(current.copy(date = date.toString(), weightKg = weightKg, updatedAtMillis = System.currentTimeMillis()))
    }

    suspend fun deleteWeight(id: Long) {
        require(id > 0) { "Не удалось определить запись веса." }
        dao.deleteWeight(id)
    }

    suspend fun addMeasurement(date: LocalDate, parameterName: String, valueCm: Double) {
        requirePositiveFinite(valueCm, "Замер должен быть положительным числом.")
        val name = normalizeParameterName(parameterName)
        val key = parameterKey(name)
        if (dao.getMeasurementForDate(date.toString(), key) != null) {
            throw DuplicateTrackingEntryException("Этот замер за выбранную дату уже записан.")
        }
        val now = System.currentTimeMillis()
        dao.insertMeasurement(
            BodyMeasurement(
                date = date.toString(),
                parameterName = name,
                parameterKey = key,
                valueCm = valueCm,
                createdAtMillis = now,
                updatedAtMillis = now,
            ),
        )
    }

    suspend fun updateMeasurement(
        id: Long,
        date: LocalDate,
        parameterName: String,
        valueCm: Double,
    ) {
        require(id > 0) { "Не удалось определить запись замера." }
        requirePositiveFinite(valueCm, "Замер должен быть положительным числом.")
        val name = normalizeParameterName(parameterName)
        val key = parameterKey(name)
        val current = dao.getMeasurement(id)
            ?: throw IllegalArgumentException("Запись замера не найдена.")
        val duplicate = dao.getMeasurementForDate(date.toString(), key)
        if (duplicate != null && duplicate.id != id) {
            throw DuplicateTrackingEntryException("Этот замер за выбранную дату уже записан.")
        }
        dao.updateMeasurement(
            current.copy(
                date = date.toString(),
                parameterName = name,
                parameterKey = key,
                valueCm = valueCm,
                updatedAtMillis = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun deleteMeasurement(id: Long) {
        require(id > 0) { "Не удалось определить запись замера." }
        dao.deleteMeasurement(id)
    }

    suspend fun getAllWeights(): List<WeightEntry> = dao.getAllWeights()

    suspend fun getAllMeasurements(): List<BodyMeasurement> = dao.getAllMeasurements()

    companion object {
        fun normalizeParameterName(name: String): String {
            val normalized = name.trim().replace(Regex("\\s+"), " ")
            require(normalized.isNotBlank()) { "Укажите название замера." }
            require(normalized.length <= 60) { "Название замера не должно превышать 60 символов." }
            return normalized
        }

        fun parameterKey(name: String): String = normalizeParameterName(name).lowercase(Locale.ROOT)

        private fun requirePositiveFinite(value: Double, message: String) {
            require(value.isFinite() && value > 0) { message }
        }
    }
}

enum class TrackingPeriod(val label: String, private val days: Long?) {
    DAYS_30("30 дней", 30),
    DAYS_90("90 дней", 90),
    DAYS_365("1 год", 365),
    ALL("Всё время", null);

    fun startDate(today: LocalDate): LocalDate? = days?.let { today.minusDays(it - 1) }
}

data class TrackingSummary(
    val firstValue: Double,
    val latestValue: Double,
    val changeFromFirst: Double,
    val changeFromPrevious: Double?,
)

object BodyTrackingStatistics {
    fun weightsInPeriod(
        entries: List<WeightEntry>,
        period: TrackingPeriod,
        today: LocalDate,
    ): List<WeightEntry> {
        val start = period.startDate(today)
        return entries.filter { entry -> start == null || parseDate(entry.date) >= start }
            .sortedBy { it.date }
    }

    fun measurementsInPeriod(
        entries: List<BodyMeasurement>,
        period: TrackingPeriod,
        today: LocalDate,
    ): List<BodyMeasurement> {
        val start = period.startDate(today)
        return entries.filter { entry -> start == null || parseDate(entry.date) >= start }
            .sortedWith(compareBy(BodyMeasurement::date, BodyMeasurement::parameterKey))
    }

    fun weightSummary(entries: List<WeightEntry>): TrackingSummary? =
        summarize(entries.sortedBy { it.date }.map { it.weightKg })

    fun measurementSummary(entries: List<BodyMeasurement>, parameterName: String): TrackingSummary? {
        val key = BodyMetricsRepository.parameterKey(parameterName)
        return summarize(
            entries.filter { it.parameterKey == key }
                .sortedBy { it.date }
                .map { it.valueCm },
        )
    }

    private fun summarize(values: List<Double>): TrackingSummary? {
        if (values.isEmpty()) return null
        val first = values.first()
        val latest = values.last()
        return TrackingSummary(
            firstValue = first,
            latestValue = latest,
            changeFromFirst = latest - first,
            changeFromPrevious = values.getOrNull(values.lastIndex - 1)?.let { latest - it },
        )
    }

    private fun parseDate(date: String): LocalDate = try {
        LocalDate.parse(date)
    } catch (error: DateTimeParseException) {
        throw IllegalArgumentException("Некорректная дата записи: $date", error)
    }
}
