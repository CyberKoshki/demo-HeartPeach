package ru.diary.pitaniya.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class BodyMetricsPersistenceTest {
    private val context: Context
        get() = RuntimeEnvironment.getApplication()
    private val databases = mutableListOf<RoomDatabase>()
    private val databaseNames = mutableListOf<String>()

    @After
    fun closeDatabases() {
        databases.forEach(RoomDatabase::close)
        databaseNames.forEach(context::deleteDatabase)
    }

    @Test
    fun weightSupportsCreateUpdateDeleteAndPreventsSameDateDuplicates() = runBlocking {
        val database = openDatabase()
        val repository = BodyMetricsRepository(database.bodyMetricsDao())
        val date = LocalDate.of(2026, 1, 10)
        repository.addWeight(date, 72.4)

        assertThrows(DuplicateTrackingEntryException::class.java) {
            runBlocking { repository.addWeight(date, 71.9) }
        }
        val entry = repository.observeWeights().first().single()
        assertEquals(72.4, entry.weightKg, 0.0)

        repository.updateWeight(entry.id, date.plusDays(1), 71.8)
        val updated = repository.observeWeights().first().single()
        assertEquals(date.plusDays(1).toString(), updated.date)
        assertEquals(71.8, updated.weightKg, 0.0)

        repository.deleteWeight(updated.id)
        assertEquals(emptyList<WeightEntry>(), repository.observeWeights().first())
    }

    @Test
    fun measurementsKeepHistoryAndAllowCustomParametersButNotDuplicateSameDay() = runBlocking {
        val repository = BodyMetricsRepository(openDatabase().bodyMetricsDao())
        val date = LocalDate.of(2026, 2, 1)
        repository.addMeasurement(date, "  верхняя   рука ", 31.5)

        assertThrows(DuplicateTrackingEntryException::class.java) {
            runBlocking { repository.addMeasurement(date, "ВЕРХНЯЯ РУКА", 32.0) }
        }
        repository.addMeasurement(date.plusDays(10), "Верхняя рука", 30.5)
        val entries = repository.observeMeasurements().first()
        assertEquals(2, entries.size)
        assertEquals("верхняя рука", entries.first().parameterKey)

        repository.updateMeasurement(entries.first().id, date, "Рука", 31.0)
        assertEquals("Рука", repository.observeMeasurements().first().first().parameterName)
        repository.deleteMeasurement(entries.first().id)
        assertEquals(1, repository.observeMeasurements().first().size)
    }

    @Test
    fun trackingEntriesRemainAfterDatabaseReopens() = runBlocking {
        val name = "body-metrics-${UUID.randomUUID()}.db"
        val database = openDatabase(name)
        val repository = BodyMetricsRepository(database.bodyMetricsDao())
        repository.addWeight(LocalDate.of(2026, 3, 5), 68.2)
        repository.addMeasurement(LocalDate.of(2026, 3, 5), "Талия", 78.0)
        database.close()

        val reopened = openDatabase(name)
        assertEquals(68.2, reopened.bodyMetricsDao().getAllWeights().single().weightKg, 0.0)
        assertEquals(78.0, reopened.bodyMetricsDao().getAllMeasurements().single().valueCm, 0.0)
    }

    @Test
    fun versionFourDatabaseMigratesWithoutChangingExistingRows() = runBlocking {
        val name = "body-v4-${UUID.randomUUID()}.db"
        databaseNames += name
        val old = Room.databaseBuilder(context, LegacyVersionFourDatabase::class.java, name)
            .allowMainThreadQueries()
            .build()
        databases += old
        val meal = MealEntry(
            name = "Сохранённый завтрак",
            detail = "Историческая запись",
            calories = 125.0,
            protein = 4.0,
            fat = 3.0,
            carbs = 18.0,
            meal = "Завтрак",
            quantity = 100.0,
            unit = "г",
            createdAtMillis = 1_700_000_000_000,
        )
        val mealId = old.diaryDao().insertMeal(meal)
        old.close()

        val migrated = Room.databaseBuilder(context, DiaryDatabase::class.java, name)
            .addMigrations(DiaryDatabase.MIGRATION_4_5)
            .allowMainThreadQueries()
            .build()
        databases += migrated

        assertEquals(meal.copy(id = mealId), migrated.diaryDao().getMeal(mealId))
        assertEquals(emptyList<WeightEntry>(), migrated.bodyMetricsDao().getAllWeights())
        assertEquals(emptyList<BodyMeasurement>(), migrated.bodyMetricsDao().getAllMeasurements())
        BodyMetricsRepository(migrated.bodyMetricsDao()).addWeight(LocalDate.of(2026, 4, 1), 67.5)
        assertEquals(67.5, migrated.bodyMetricsDao().getAllWeights().single().weightKg, 0.0)
    }

    @Test
    fun statisticsCompareFirstAndPreviousValuesAndRespectPeriod() {
        val today = LocalDate.of(2026, 6, 30)
        val entries = listOf(
            WeightEntry(1, "2026-01-01", 80.0, 1, 1),
            WeightEntry(2, "2026-06-02", 75.5, 2, 2),
            WeightEntry(3, "2026-06-20", 74.0, 3, 3),
        )

        val visible = BodyTrackingStatistics.weightsInPeriod(entries, TrackingPeriod.DAYS_30, today)
        val summary = BodyTrackingStatistics.weightSummary(visible)!!
        assertEquals(2, visible.size)
        assertEquals(-1.5, summary.changeFromFirst, 0.0)
        assertEquals(-1.5, summary.changeFromPrevious!!, 0.0)
        assertNull(BodyTrackingStatistics.weightSummary(emptyList()))
    }

    private fun openDatabase(name: String = "body-${UUID.randomUUID()}.db"): DiaryDatabase {
        databaseNames += name
        return Room.databaseBuilder(context, DiaryDatabase::class.java, name)
            .allowMainThreadQueries()
            .build()
            .also(databases::add)
    }
}

@Database(
    entities = [
        MealEntry::class,
        WaterEntry::class,
        AppSetting::class,
        ProductEntity::class,
        RecipeEntity::class,
        RecipeIngredientEntity::class,
    ],
    version = 4,
    exportSchema = false,
)
abstract class LegacyVersionFourDatabase : RoomDatabase() {
    abstract fun diaryDao(): DiaryDao
}
