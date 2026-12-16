package ru.diary.pitaniya.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.ColumnInfo
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

@androidx.room.Entity(
    tableName = "meal_entries",
    indices = [Index(value = ["productId"])],
    foreignKeys = [
        ForeignKey(
            entity = ProductEntity::class,
            parentColumns = ["id"],
            childColumns = ["productId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
)
@Serializable
data class MealEntry(
    val name: String,
    val detail: String,
    val calories: Double?,
    val protein: Double?,
    val fat: Double?,
    val carbs: Double?,
    val meal: String,
    val quantity: Double = 100.0,
    val unit: String = "г",
    val createdAtMillis: Long = System.currentTimeMillis(),
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val productId: Long? = null,
    val caloriesPer100: Double? = null,
    val proteinPer100: Double? = null,
    val fatPer100: Double? = null,
    val carbsPer100: Double? = null,
    val fiber: Double? = null,
    val sugar: Double? = null,
    val salt: Double? = null,
    val saturatedFat: Double? = null,
    val fiberPer100: Double? = null,
    val sugarPer100: Double? = null,
    val saltPer100: Double? = null,
    val saturatedFatPer100: Double? = null,
    val nutritionUnit: String? = null,
    val unitEquivalent: Double? = null,
    val densityGramsPerMl: Double? = null,
    @ColumnInfo(defaultValue = "0") val caloriesIncomplete: Boolean = false,
    @ColumnInfo(defaultValue = "0") val proteinIncomplete: Boolean = false,
    @ColumnInfo(defaultValue = "0") val fatIncomplete: Boolean = false,
    @ColumnInfo(defaultValue = "0") val carbsIncomplete: Boolean = false,
    @ColumnInfo(defaultValue = "0") val fiberIncomplete: Boolean = false,
    @ColumnInfo(defaultValue = "0") val sugarIncomplete: Boolean = false,
    @ColumnInfo(defaultValue = "0") val saltIncomplete: Boolean = false,
    @ColumnInfo(defaultValue = "0") val saturatedFatIncomplete: Boolean = false,
)

@androidx.room.Entity(tableName = "water_entries")
@Serializable
data class WaterEntry(
    val amountMl: Int,
    val createdAtMillis: Long,
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
)

@androidx.room.Entity(tableName = "app_settings")
@Serializable
data class AppSetting(
    @PrimaryKey val key: String,
    val value: String,
    val updatedAtMillis: Long = System.currentTimeMillis(),
)

@Dao
interface DiaryDao {
    @Query("SELECT * FROM meal_entries ORDER BY createdAtMillis ASC, id ASC")
    fun observeMeals(): Flow<List<MealEntry>>

    @Query("SELECT * FROM meal_entries ORDER BY createdAtMillis ASC, id ASC")
    suspend fun getAllMeals(): List<MealEntry>

    @Query("SELECT * FROM meal_entries WHERE id = :id")
    suspend fun getMeal(id: Long): MealEntry?

    @Query("SELECT COUNT(*) FROM meal_entries")
    suspend fun getMealCount(): Int

    @Insert
    suspend fun insertMeal(entry: MealEntry): Long

    @Insert
    suspend fun insertMeals(entries: List<MealEntry>)

    @Update
    suspend fun updateMeal(entry: MealEntry)

    @Query("DELETE FROM meal_entries WHERE id = :id")
    suspend fun deleteMeal(id: Long)

    @Query("DELETE FROM meal_entries")
    suspend fun deleteAllMeals()

    @Query("SELECT * FROM water_entries ORDER BY createdAtMillis ASC, id ASC")
    fun observeWaterEntries(): Flow<List<WaterEntry>>

    @Query("SELECT * FROM water_entries ORDER BY createdAtMillis ASC, id ASC")
    suspend fun getAllWaterEntries(): List<WaterEntry>

    @Query("SELECT * FROM water_entries ORDER BY createdAtMillis DESC, id DESC LIMIT 1")
    suspend fun getLatestWaterEntry(): WaterEntry?

    @Insert
    suspend fun insertWaterEntry(entry: WaterEntry): Long

    @Insert
    suspend fun insertAllWaterEntries(entries: List<WaterEntry>)

    @Update
    suspend fun updateWaterEntry(entry: WaterEntry)

    @Query("DELETE FROM water_entries WHERE id = :id")
    suspend fun deleteWaterEntry(id: Long)

    @Query("DELETE FROM water_entries")
    suspend fun deleteAllWaterEntries()

    @Query("SELECT * FROM app_settings ORDER BY `key`")
    fun observeSettings(): Flow<List<AppSetting>>

    @Query("SELECT * FROM app_settings ORDER BY `key`")
    suspend fun getAllSettings(): List<AppSetting>

    @Query("SELECT * FROM app_settings WHERE `key` = :key")
    suspend fun getSetting(key: String): AppSetting?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSetting(setting: AppSetting)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSettings(settings: List<AppSetting>)

    @Query("DELETE FROM app_settings")
    suspend fun deleteAllSettings()
}

@Database(
    entities = [
        MealEntry::class,
        WaterEntry::class,
        AppSetting::class,
        ProductEntity::class,
        RecipeEntity::class,
        RecipeIngredientEntity::class,
        WeightEntry::class,
        BodyMeasurement::class,
    ],
    version = 5,
    exportSchema = true,
)
abstract class DiaryDatabase : RoomDatabase() {
    abstract fun diaryDao(): DiaryDao
    abstract fun productDao(): ProductDao
    abstract fun recipeDao(): RecipeDao
    abstract fun bodyMetricsDao(): BodyMetricsDao

    companion object {
        private const val DATABASE_NAME = "nutrition_diary.db"

        @Volatile
        private var instance: DiaryDatabase? = null

        fun getInstance(context: Context): DiaryDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    DiaryDatabase::class.java,
                    DATABASE_NAME,
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .build().also { instance = it }
            }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `weight_entries` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `date` TEXT NOT NULL,
                        `weightKg` REAL NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                database.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_weight_entries_date` ON `weight_entries` (`date`)",
                )
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `body_measurements` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `date` TEXT NOT NULL,
                        `parameterName` TEXT NOT NULL,
                        `parameterKey` TEXT NOT NULL,
                        `valueCm` REAL NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_body_measurements_parameterKey` ON `body_measurements` (`parameterKey`)",
                )
                database.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_body_measurements_date_parameterKey` ON `body_measurements` (`date`, `parameterKey`)",
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                listOf(
                    "caloriesIncomplete",
                    "proteinIncomplete",
                    "fatIncomplete",
                    "carbsIncomplete",
                    "fiberIncomplete",
                    "sugarIncomplete",
                    "saltIncomplete",
                    "saturatedFatIncomplete",
                ).forEach { column ->
                    database.execSQL(
                        "ALTER TABLE `meal_entries` ADD COLUMN `$column` INTEGER NOT NULL DEFAULT 0",
                    )
                }
                database.execSQL(
                    """
                    CREATE TABLE `recipes` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `servings` REAL NOT NULL,
                        `cookedWeightGrams` REAL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        `isFavorite` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                database.execSQL("CREATE INDEX `index_recipes_name` ON `recipes` (`name`)")
                database.execSQL(
                    """
                    CREATE TABLE `recipe_ingredients` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `recipeId` INTEGER NOT NULL,
                        `productId` INTEGER NOT NULL,
                        `productName` TEXT NOT NULL,
                        `productBrand` TEXT,
                        `quantity` REAL NOT NULL,
                        `unit` TEXT NOT NULL,
                        `nutritionUnit` TEXT NOT NULL,
                        `unitEquivalent` REAL NOT NULL,
                        `densityGramsPerMl` REAL,
                        `caloriesPer100` REAL,
                        `proteinPer100` REAL,
                        `fatPer100` REAL,
                        `carbsPer100` REAL,
                        `fiberPer100` REAL,
                        `sugarPer100` REAL,
                        `saltPer100` REAL,
                        `saturatedFatPer100` REAL,
                        FOREIGN KEY(`recipeId`) REFERENCES `recipes`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`productId`) REFERENCES `products`(`id`)
                            ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent(),
                )
                database.execSQL("CREATE INDEX `index_recipe_ingredients_recipeId` ON `recipe_ingredients` (`recipeId`)")
                database.execSQL("CREATE INDEX `index_recipe_ingredients_productId` ON `recipe_ingredients` (`productId`)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE `products` ADD COLUMN `saturatedFatPer100` REAL")
                database.execSQL(
                    """
                    CREATE TABLE `meal_entries_new` (
                        `name` TEXT NOT NULL,
                        `detail` TEXT NOT NULL,
                        `calories` REAL,
                        `protein` REAL,
                        `fat` REAL,
                        `carbs` REAL,
                        `meal` TEXT NOT NULL,
                        `quantity` REAL NOT NULL,
                        `unit` TEXT NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `productId` INTEGER,
                        `caloriesPer100` REAL,
                        `proteinPer100` REAL,
                        `fatPer100` REAL,
                        `carbsPer100` REAL,
                        `fiber` REAL,
                        `sugar` REAL,
                        `salt` REAL,
                        `saturatedFat` REAL,
                        `fiberPer100` REAL,
                        `sugarPer100` REAL,
                        `saltPer100` REAL,
                        `saturatedFatPer100` REAL,
                        `nutritionUnit` TEXT,
                        `unitEquivalent` REAL,
                        `densityGramsPerMl` REAL,
                        FOREIGN KEY(`productId`) REFERENCES `products`(`id`)
                            ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent(),
                )
                database.execSQL(
                    """
                    INSERT INTO `meal_entries_new` (
                        `name`, `detail`, `calories`, `protein`, `fat`, `carbs`, `meal`,
                        `quantity`, `unit`, `createdAtMillis`, `id`, `productId`,
                        `caloriesPer100`, `proteinPer100`, `fatPer100`, `carbsPer100`,
                        `nutritionUnit`, `unitEquivalent`
                    )
                    SELECT
                        `name`, `detail`, `calories`, `protein`, `fat`, `carbs`, `meal`,
                        `quantity`, `unit`, `createdAtMillis`, `id`, `productId`,
                        `caloriesPer100`, `proteinPer100`, `fatPer100`, `carbsPer100`,
                        CASE WHEN `unit` IN ('г', 'мл') AND (
                            `caloriesPer100` IS NOT NULL OR `proteinPer100` IS NOT NULL OR
                            `fatPer100` IS NOT NULL OR `carbsPer100` IS NOT NULL
                        ) THEN `unit` ELSE NULL END,
                        CASE WHEN `unit` IN ('г', 'мл') AND (
                            `caloriesPer100` IS NOT NULL OR `proteinPer100` IS NOT NULL OR
                            `fatPer100` IS NOT NULL OR `carbsPer100` IS NOT NULL
                        ) THEN 1.0 ELSE NULL END
                    FROM `meal_entries`
                    """.trimIndent(),
                )
                database.execSQL("DROP TABLE `meal_entries`")
                database.execSQL("ALTER TABLE `meal_entries_new` RENAME TO `meal_entries`")
                database.execSQL("CREATE INDEX `index_meal_entries_productId` ON `meal_entries` (`productId`)")
            }
        }

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `products` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `barcode` TEXT,
                        `name` TEXT NOT NULL,
                        `nameKey` TEXT NOT NULL,
                        `brand` TEXT,
                        `brandKey` TEXT,
                        `category` TEXT,
                        `caloriesPer100` REAL,
                        `proteinPer100` REAL,
                        `fatPer100` REAL,
                        `carbsPer100` REAL,
                        `fiberPer100` REAL,
                        `sugarPer100` REAL,
                        `saltPer100` REAL,
                        `packageQuantity` REAL,
                        `packageUnit` TEXT,
                        `unit` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `sourceId` TEXT,
                        `updatedAtMillis` INTEGER NOT NULL,
                        `isManuallyEdited` INTEGER NOT NULL,
                        `isFavorite` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_products_barcode` ON `products` (`barcode`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_products_nameKey` ON `products` (`nameKey`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_products_brandKey` ON `products` (`brandKey`)")
                database.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_products_source_sourceId` ON `products` (`source`, `sourceId`)",
                )
                database.execSQL(
                    """
                    CREATE TABLE `meal_entries_new` (
                        `name` TEXT NOT NULL,
                        `detail` TEXT NOT NULL,
                        `calories` INTEGER,
                        `protein` INTEGER,
                        `fat` INTEGER,
                        `carbs` INTEGER,
                        `meal` TEXT NOT NULL,
                        `quantity` REAL NOT NULL,
                        `unit` TEXT NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `productId` INTEGER,
                        `caloriesPer100` REAL,
                        `proteinPer100` REAL,
                        `fatPer100` REAL,
                        `carbsPer100` REAL,
                        FOREIGN KEY(`productId`) REFERENCES `products`(`id`)
                            ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent(),
                )
                database.execSQL(
                    """
                    INSERT INTO `meal_entries_new` (
                        `name`, `detail`, `calories`, `protein`, `fat`, `carbs`, `meal`,
                        `quantity`, `unit`, `createdAtMillis`, `id`,
                        `productId`, `caloriesPer100`, `proteinPer100`, `fatPer100`, `carbsPer100`
                    )
                    SELECT `name`, `detail`, `calories`, `protein`, `fat`, `carbs`, `meal`,
                        `quantity`, `unit`, `createdAtMillis`, `id`, NULL, NULL, NULL, NULL, NULL
                    FROM `meal_entries`
                    """.trimIndent(),
                )
                database.execSQL("DROP TABLE `meal_entries`")
                database.execSQL("ALTER TABLE `meal_entries_new` RENAME TO `meal_entries`")
                database.execSQL("CREATE INDEX `index_meal_entries_productId` ON `meal_entries` (`productId`)")
            }
        }
    }
}
