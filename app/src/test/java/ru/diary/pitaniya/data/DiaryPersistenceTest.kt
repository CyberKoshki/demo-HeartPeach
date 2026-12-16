package ru.diary.pitaniya.data

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import ru.diary.pitaniya.backup.DiaryBackup
import ru.diary.pitaniya.backup.DiaryBackupCodec
import ru.diary.pitaniya.backup.DiaryBackupManager
import ru.diary.pitaniya.backup.EmptyBackupException
import ru.diary.pitaniya.backup.InvalidBackupException
import ru.diary.pitaniya.backup.UnsupportedBackupVersionException
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class DiaryPersistenceTest {
    private val context: Context
        get() = RuntimeEnvironment.getApplication()
    private val databaseNames = mutableListOf<String>()
    private val databases = mutableListOf<DiaryDatabase>()

    @After
    fun closeDatabases() {
        databases.forEach { it.close() }
        databaseNames.forEach { context.deleteDatabase(it) }
    }

    @Test
    fun mealCanBeReadAfterDatabaseReopensAndThenUpdatedAndDeleted() = runBlocking {
        val name = "diary-${UUID.randomUUID()}.db"
        val database = openDatabase(name)
        val entry = sampleMeal()
        val id = database.diaryDao().insertMeal(entry)
        assertEquals(entry.copy(id = id), database.diaryDao().getMeal(id))

        database.close()
        val reopened = openDatabase(name)
        val loaded = reopened.diaryDao().getMeal(id)
        assertNotNull(loaded)
        assertEquals(entry.copy(id = id), loaded)

        reopened.diaryDao().updateMeal(loaded!!.copy(quantity = 240.0, meal = "Ужин"))
        assertEquals(240.0, reopened.diaryDao().getMeal(id)!!.quantity, 0.0)
        assertEquals("Ужин", reopened.diaryDao().getMeal(id)!!.meal)

        reopened.diaryDao().deleteMeal(id)
        assertNull(reopened.diaryDao().getMeal(id))
    }

    @Test
    fun waterIsPersistedAndCanBeReducedAcrossEntries() = runBlocking {
        val name = "water-${UUID.randomUUID()}.db"
        val database = openDatabase(name)
        val repository = DiaryRepository(database)
        repository.addWater(100)
        repository.addWater(250)

        database.close()
        val reopened = openDatabase(name)
        val reopenedRepository = DiaryRepository(reopened)
        assertEquals(350, reopened.diaryDao().observeWaterEntries().first().sumOf { it.amountMl })

        reopenedRepository.removeWater(250)
        assertEquals(100, reopened.diaryDao().observeWaterEntries().first().sumOf { it.amountMl })
        assertEquals(1, reopened.diaryDao().getAllWaterEntries().size)
    }

    @Test
    fun firstInitializationDoesNotSeedPlaceholderMealsOrWaterAndMigratesTheme() = runBlocking {
        val database = openDatabase()
        DiaryRepository(database).initialize("dark")

        assertTrue(database.diaryDao().getAllMeals().isEmpty())
        assertTrue(database.diaryDao().getAllWaterEntries().isEmpty())
        assertEquals("dark", database.diaryDao().getSetting(DiaryRepository.THEME_KEY)?.value)

        DiaryRepository(database).initialize("pink")
        assertTrue(database.diaryDao().getAllMeals().isEmpty())
        assertEquals("dark", database.diaryDao().getSetting(DiaryRepository.THEME_KEY)?.value)
    }

    @Test
    fun backupExportsAndRestoresMealsWaterAndSettings() = runBlocking {
        val source = openDatabase()
        val sourceDao = source.diaryDao()
        DiaryRepository(source).setDailyGoals(DailyGoals(calories = 1800.0, protein = 90.0, fat = 70.0))
        val meal = sampleMeal()
        val mealId = sourceDao.insertMeal(meal)
        val water = WaterEntry(amountMl = 375, createdAtMillis = 1_700_000_000_000)
        val waterId = sourceDao.insertWaterEntry(water)
        sourceDao.putSetting(AppSetting(DiaryRepository.THEME_KEY, "light", 1_700_000_000_000))
        val sourceMetrics = BodyMetricsRepository(source.bodyMetricsDao())
        sourceMetrics.addWeight(LocalDate.of(2026, 5, 5), 71.2)
        sourceMetrics.addMeasurement(LocalDate.of(2026, 5, 5), "Талия", 82.5)

        val manager = DiaryBackupManager(source)
        val json = manager.createBackup()
        assertEquals(DiaryBackupCodec.FORMAT_VERSION, manager.parseBackup(json).formatVersion)
        assertNotNull(manager.parseBackup(json).createdAt)

        val destination = openDatabase()
        val restoredManager = DiaryBackupManager(destination)
        restoredManager.restoreBackup(restoredManager.parseBackup(json))

        assertEquals(listOf(meal.copy(id = mealId)), destination.diaryDao().getAllMeals())
        assertEquals(listOf(water.copy(id = waterId)), destination.diaryDao().getAllWaterEntries())
        assertEquals(71.2, destination.bodyMetricsDao().getAllWeights().single().weightKg, 0.0)
        assertEquals(82.5, destination.bodyMetricsDao().getAllMeasurements().single().valueCm, 0.0)
        assertEquals("light", destination.diaryDao().getSetting(DiaryRepository.THEME_KEY)?.value)
        assertEquals(
            DailyGoals(calories = 1800.0, protein = 90.0, fat = 70.0),
            NutritionCalculator.goalsFromSettings(destination.diaryDao().getAllSettings()),
        )
    }

    @Test
    fun malformedEmptyAndUnsupportedBackupsAreRejected() {
        assertThrows(InvalidBackupException::class.java) {
            DiaryBackupCodec.decode("{broken")
        }
        assertThrows(InvalidBackupException::class.java) {
            DiaryBackupCodec.validate(
                DiaryBackup(
                    formatVersion = DiaryBackupCodec.FORMAT_VERSION,
                    createdAt = "2026-12-16T00:00:00Z",
                    meals = listOf(sampleMeal().copy(id = 1)),
                    waterEntries = emptyList(),
                    settings = listOf(
                        AppSetting(DiaryRepository.THEME_KEY, "pink", 1),
                        AppSetting(NutritionCalculator.GOAL_CALORIES, "-1", 1),
                    ),
                ),
            )
        }
        assertThrows(EmptyBackupException::class.java) {
            DiaryBackupCodec.decode(
                """{"formatVersion":1,"createdAt":"2026-12-16T00:00:00Z","meals":[],"waterEntries":[],"settings":[]}""",
            )
        }
        assertThrows(UnsupportedBackupVersionException::class.java) {
            DiaryBackupCodec.decode(
                """{"formatVersion":6,"createdAt":"2026-12-16T00:00:00Z","meals":[],"waterEntries":[],"settings":[]}""",
            )
        }
    }

    @Test
    fun versionOneBackupRemainsReadableWithoutCatalogProducts() {
        val backup = DiaryBackupCodec.decode(
            """
            {
              "formatVersion": 1,
              "createdAt": "2026-12-16T00:00:00Z",
              "meals": [{
                "name": "Старый продукт", "detail": "Демо", "calories": 100,
                "protein": 3, "fat": 2, "carbs": 12, "meal": "Завтрак",
                "quantity": 100, "unit": "г", "createdAtMillis": 1, "id": 1
              }],
              "waterEntries": [],
              "settings": [{"key": "theme", "value": "pink", "updatedAtMillis": 1}]
            }
            """.trimIndent(),
        )

        assertEquals(DiaryBackupCodec.FORMAT_VERSION, backup.formatVersion)
        assertEquals(1, backup.meals.size)
        assertTrue(backup.products.isEmpty())
        assertTrue(backup.weightEntries.isEmpty())
        assertTrue(backup.bodyMeasurements.isEmpty())
    }

    @Test
    fun backupVersionsTwoThroughFourRemainReadableWithoutBodyMetrics() {
        (2..4).forEach { version ->
            val backup = DiaryBackupCodec.decode(
                """
                {
                  "formatVersion": $version,
                  "createdAt": "2026-12-16T00:00:00Z",
                  "meals": [],
                  "waterEntries": [],
                  "settings": [{"key":"theme","value":"pink","updatedAtMillis":1}]
                }
                """.trimIndent(),
            )
            assertEquals(DiaryBackupCodec.FORMAT_VERSION, backup.formatVersion)
            assertTrue(backup.weightEntries.isEmpty())
            assertTrue(backup.bodyMeasurements.isEmpty())
        }
    }

    @Test
    fun invalidLegacyNutritionIsReportedAsBackupError() {
        val content = """
            {
              "formatVersion": 1,
              "createdAt": "2026-12-16T00:00:00Z",
              "meals": [{
                "name": "Старый продукт", "detail": "", "calories": 100,
                "protein": 3, "fat": 2, "carbs": 12, "meal": "Завтрак",
                "quantity": -1, "unit": "г", "createdAtMillis": 1, "id": 1,
                "caloriesPer100": 100
              }],
              "waterEntries": [],
              "settings": [{"key":"theme","value":"pink","updatedAtMillis":1}]
            }
        """.trimIndent()

        assertThrows(InvalidBackupException::class.java) {
            DiaryBackupCodec.decode(content)
        }
    }

    @Test
    fun failedRestoreRollsBackExistingDatabaseContents() {
        val database = openDatabase()
        val dao = database.diaryDao()
        val existingMeal = sampleMeal(name = "Сохранённая запись")
        val existingWater = WaterEntry(amountMl = 500, createdAtMillis = 1_700_000_000_000)
        val existingId = runBlocking {
            val id = dao.insertMeal(existingMeal)
            dao.insertWaterEntry(existingWater)
            dao.putSetting(AppSetting(DiaryRepository.THEME_KEY, "dark"))
            val metrics = BodyMetricsRepository(database.bodyMetricsDao())
            metrics.addWeight(LocalDate.of(2026, 1, 3), 70.0)
            metrics.addMeasurement(LocalDate.of(2026, 1, 3), "Талия", 80.0)
            id
        }

        val replacement = DiaryBackup(
            formatVersion = DiaryBackupCodec.FORMAT_VERSION,
            createdAt = Instant.now().toString(),
            meals = listOf(sampleMeal(name = "Новая запись").copy(id = 100)),
            waterEntries = listOf(WaterEntry(amountMl = 250, createdAtMillis = 1_700_000_000_001, id = 100)),
            settings = listOf(AppSetting(DiaryRepository.THEME_KEY, "pink")),
        )
        database.openHelper.writableDatabase.execSQL(
            """
            CREATE TRIGGER reject_restore_meal
            BEFORE INSERT ON meal_entries
            BEGIN
                SELECT RAISE(ABORT, 'forced restore failure');
            END
            """.trimIndent(),
        )

        assertThrows(SQLiteConstraintException::class.java) {
            runBlocking { DiaryBackupManager(database).restoreBackup(replacement) }
        }

        runBlocking {
            assertEquals("Сохранённая запись", dao.getMeal(existingId)?.name)
            assertEquals(listOf(existingWater.copy(id = 1)), dao.getAllWaterEntries())
            assertEquals("dark", dao.getSetting(DiaryRepository.THEME_KEY)?.value)
            assertEquals(70.0, database.bodyMetricsDao().getAllWeights().single().weightKg, 0.0)
            assertEquals(80.0, database.bodyMetricsDao().getAllMeasurements().single().valueCm, 0.0)
        }
    }

    private fun openDatabase(name: String = "diary-${UUID.randomUUID()}.db"): DiaryDatabase {
        databaseNames += name
        return Room.databaseBuilder(context, DiaryDatabase::class.java, name)
            .allowMainThreadQueries()
            .build()
            .also(databases::add)
    }

    private fun sampleMeal(name: String = "Тестовый продукт") = MealEntry(
        name = name,
        detail = "Тест",
        calories = 120.0,
        protein = 10.0,
        fat = 4.0,
        carbs = 12.0,
        meal = "Завтрак",
        quantity = 150.0,
        unit = "г",
        createdAtMillis = 1_700_000_000_000,
    )
}
