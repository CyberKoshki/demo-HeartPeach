package ru.diary.pitaniya

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.diary.pitaniya.backup.BackupException
import ru.diary.pitaniya.backup.DiaryBackup
import ru.diary.pitaniya.backup.DiaryBackupCodec
import ru.diary.pitaniya.backup.DiaryBackupManager
import ru.diary.pitaniya.data.DiaryDatabase
import ru.diary.pitaniya.data.DiaryRepository
import ru.diary.pitaniya.data.WaterTracker
import ru.diary.pitaniya.data.DailyGoals
import ru.diary.pitaniya.data.BodyMeasurement
import ru.diary.pitaniya.data.BodyMetricsRepository
import ru.diary.pitaniya.data.MealEntry as FoodEntry
import ru.diary.pitaniya.data.NutritionCalculator
import ru.diary.pitaniya.data.NutrientTotal
import ru.diary.pitaniya.data.C0rFoodSource
import ru.diary.pitaniya.data.nutritionFactsPer100
import ru.diary.pitaniya.data.OpenFoodFactsSource
import ru.diary.pitaniya.data.ProductCatalogRepository
import ru.diary.pitaniya.data.RecipeRepository
import ru.diary.pitaniya.data.WeightEntry
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import java.text.NumberFormat

data class DiaryColors(
    val background: Color,
    val surface: Color,
    val primary: Color,
    val softPink: Color,
    val text: Color,
    val muted: Color,
    val line: Color,
    val green: Color,
    val lavender: Color,
    val peach: Color,
)

private val pinkColors = DiaryColors(
    background = Color(0xFFFFF7F9),
    surface = Color(0xFFFFFCFD),
    primary = Color(0xFFD99AAA),
    softPink = Color(0xFFF8DDE5),
    text = Color(0xFF654B54),
    muted = Color(0xFF927A82),
    line = Color(0xFFF0E4E8),
    green = Color(0xFF6F927B),
    lavender = Color(0xFFF0ECF8),
    peach = Color(0xFFFFF0E8),
)

private val lightColors = DiaryColors(
    background = Color(0xFFF7F8FB),
    surface = Color.White,
    primary = Color(0xFF8193BC),
    softPink = Color(0xFFE9EDF7),
    text = Color(0xFF354052),
    muted = Color(0xFF758096),
    line = Color(0xFFE7EAF0),
    green = Color(0xFF64836F),
    lavender = Color(0xFFEEEAF7),
    peach = Color(0xFFFFF0E8),
)

private val darkColors = DiaryColors(
    background = Color(0xFF211B20),
    surface = Color(0xFF2E262C),
    primary = Color(0xFFD99AAA),
    softPink = Color(0xFF503C47),
    text = Color(0xFFF6EAF0),
    muted = Color(0xFFC0ADB6),
    line = Color(0xFF463941),
    green = Color(0xFF9AB99F),
    lavender = Color(0xFF3B3447),
    peach = Color(0xFF493831),
)

private enum class DiaryTab(val title: String) {
    Home("Главная"),
    Diary("Дневник"),
    Catalog("Каталог"),
    Recipes("Рецепты"),
    Stats("Статистика"),
    Profile("Профиль"),
}

private fun Long.toLocalDate(): LocalDate =
    Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate()

private fun formatBackupDate(value: String): String? {
    val instant = try {
        Instant.parse(value)
    } catch (_: DateTimeParseException) {
        return null
    }
    return DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
        .withZone(ZoneId.systemDefault())
        .format(instant)
}

private fun Double.nutritionText(): String =
    NumberFormat.getNumberInstance(Locale("ru")).apply {
        minimumFractionDigits = 0
        maximumFractionDigits = 2
    }.format(this)

private fun waterCaption(water: Int): String {
    val current = water.coerceAtLeast(0).toDouble().nutritionText()
    val goal = WaterTracker.GOAL_ML.toDouble().nutritionText()
    return if (water > WaterTracker.GOAL_ML) {
        val extra = (water - WaterTracker.GOAL_ML).toDouble().nutritionText()
        "$current мл · больше цели на $extra мл"
    } else {
        "$current мл из $goal мл"
    }
}

private fun NutrientTotal.label(unit: String): String {
    val amount = knownAmount ?: return "—"
    val prefix = if (isComplete) "" else "≥ "
    return "$prefix${amount.nutritionText()} $unit"
}

private suspend fun readBackupContent(context: Context, uri: Uri): String =
    withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Не удалось открыть выбранный файл.")
        input.use { stream ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var totalBytes = 0
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                totalBytes += count
                if (totalBytes > DiaryBackupCodec.MAX_BACKUP_BYTES) {
                    throw BackupException("Файл резервной копии превышает 20 МБ.")
                }
                output.write(buffer, 0, count)
            }
            String(output.toByteArray(), Charsets.UTF_8)
        }
    }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            DiaryApp()
        }
    }
}

@Composable
private fun DiaryApp() {
    val context = LocalContext.current
    val preferences = remember {
        context.getSharedPreferences("diary_settings", android.content.Context.MODE_PRIVATE)
    }
    val database = remember { DiaryDatabase.getInstance(context) }
    val repository = remember(database) { DiaryRepository(database) }
    val productCatalogRepository = remember(database) {
        ProductCatalogRepository(
            database,
            OpenFoodFactsSource(),
            C0rFoodSource(BuildConfig.C0R_PROXY_BASE_URL),
        )
    }
    val recipeRepository = remember(database) { RecipeRepository(database) }
    val bodyMetricsRepository = remember(database) { BodyMetricsRepository(database.bodyMetricsDao()) }
    val backupManager = remember(database) { DiaryBackupManager(database) }
    val coroutineScope = rememberCoroutineScope()
    val allMeals by repository.observeMeals().collectAsState(initial = emptyList())
    val allWaterEntries by repository.observeWaterEntries().collectAsState(initial = emptyList())
    val settings by repository.observeSettings().collectAsState(initial = emptyList())
    val weightEntries by bodyMetricsRepository.observeWeights().collectAsState(initial = emptyList())
    val bodyMeasurements by bodyMetricsRepository.observeMeasurements().collectAsState(initial = emptyList())
    val themeName = settings.firstOrNull { it.key == DiaryRepository.THEME_KEY }?.value ?: "pink"
    val today = LocalDate.now()
    val todayMeals = allMeals.filter { it.createdAtMillis.toLocalDate() == today }
    val todayWater = allWaterEntries
        .filter { it.createdAtMillis.toLocalDate() == today }
        .sumOf { it.amountMl }
    var selectedDiaryDate by rememberSaveable { mutableStateOf(today) }
    val diaryMeals = allMeals.filter { it.createdAtMillis.toLocalDate() == selectedDiaryDate }
    val dailyGoals = NutritionCalculator.goalsFromSettings(settings)
    val colors = when (themeName) {
        "light" -> lightColors
        "dark" -> darkColors
        else -> pinkColors
    }
    var selectedTab by rememberSaveable { mutableStateOf(DiaryTab.Home) }
    var recipeCreateRequest by rememberSaveable { mutableIntStateOf(0) }
    var showAddFood by rememberSaveable { mutableStateOf(false) }
    var addFoodMeal by rememberSaveable { mutableStateOf("Перекус") }
    var addFoodDateText by rememberSaveable { mutableStateOf(today.toString()) }
    var showSplash by rememberSaveable { mutableStateOf(true) }
    var editingFoodId by rememberSaveable { mutableStateOf<Long?>(null) }
    var deletingFoodId by rememberSaveable { mutableStateOf<Long?>(null) }
    val editingFood = editingFoodId?.let { id -> allMeals.firstOrNull { it.id == id } }
    val deletingFood = deletingFoodId?.let { id -> allMeals.firstOrNull { it.id == id } }
    var pendingRestore by remember { mutableStateOf<DiaryBackup?>(null) }
    var pendingRestoreUri by rememberSaveable { mutableStateOf<String?>(null) }
    var backupMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var goalsMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var lastBackupAt by rememberSaveable { mutableStateOf(preferences.getString("last_backup_at", null)) }
    fun requestFoodAdd(meal: String, date: LocalDate) {
        addFoodMeal = meal
        addFoodDateText = date.toString()
        showAddFood = true
    }
    val colorScheme = lightColorScheme(
        primary = colors.primary,
        onPrimary = Color.White,
        secondary = colors.green,
        background = colors.background,
        surface = colors.surface,
        onSurface = colors.text,
        onBackground = colors.text,
        outline = colors.line,
    )

    LaunchedEffect(repository) {
        try {
            repository.initialize(preferences.getString("theme", "pink"))
        } catch (error: SQLiteException) {
            backupMessage = "Не удалось загрузить локальные данные: ${error.message ?: "ошибка базы данных"}"
        }
    }

    val createBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                try {
                    val content = backupManager.createBackup().toByteArray(Charsets.UTF_8)
                    withContext(Dispatchers.IO) {
                        val output = context.contentResolver.openOutputStream(uri, "wt")
                            ?: throw IOException("Не удалось открыть выбранное место для записи.")
                        output.use { it.write(content) }
                    }
                    val createdAt = Instant.now().toString()
                    preferences.edit().putString("last_backup_at", createdAt).apply()
                    lastBackupAt = createdAt
                    backupMessage = "Резервная копия сохранена."
                } catch (error: BackupException) {
                    backupMessage = "Не удалось создать копию: ${error.message}"
                } catch (error: IOException) {
                    backupMessage = "Не удалось сохранить копию: ${error.message ?: "ошибка файла"}"
                } catch (error: SQLiteException) {
                    backupMessage = "Не удалось прочитать данные: ${error.message ?: "ошибка базы данных"}"
                } catch (error: SecurityException) {
                    backupMessage = "Нет доступа к выбранному месту сохранения."
                }
            }
        }
    }
    val restoreBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                    val content = readBackupContent(context, uri)
                    pendingRestore = backupManager.parseBackup(content)
                    pendingRestoreUri = uri.toString()
                    backupMessage = null
                } catch (error: BackupException) {
                    backupMessage = "Не удалось прочитать копию: ${error.message}"
                } catch (error: IOException) {
                    backupMessage = "Не удалось открыть файл: ${error.message ?: "ошибка файла"}"
                } catch (error: SecurityException) {
                    backupMessage = "Нет доступа к выбранному файлу."
                }
            }
        }
    }

    LaunchedEffect(pendingRestoreUri) {
        val savedUri = pendingRestoreUri ?: return@LaunchedEffect
        if (pendingRestore == null) {
            try {
                pendingRestore = backupManager.parseBackup(readBackupContent(context, Uri.parse(savedUri)))
            } catch (error: BackupException) {
                pendingRestoreUri = null
                backupMessage = "Не удалось прочитать копию: ${error.message}"
            } catch (error: IOException) {
                pendingRestoreUri = null
                backupMessage = "Не удалось открыть файл: ${error.message ?: "ошибка файла"}"
            } catch (error: SecurityException) {
                pendingRestoreUri = null
                backupMessage = "Нет доступа к выбранному файлу после поворота экрана."
            }
        }
    }

    LaunchedEffect(Unit) {
        delay(1050)
        showSplash = false
    }

    MaterialTheme(colorScheme = colorScheme) {
        val activity = context as? ComponentActivity
        SideEffect {
            activity?.window?.apply {
                statusBarColor = colors.background.toArgb()
                navigationBarColor = colors.surface.toArgb()
                WindowCompat.getInsetsController(this, decorView).apply {
                    isAppearanceLightStatusBars = themeName != "dark"
                    isAppearanceLightNavigationBars = themeName != "dark"
                }
            }
        }
        Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
            Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) {
                        when (selectedTab) {
                            DiaryTab.Home -> HomeScreen(
                                colors = colors,
                                meals = todayMeals,
                                goals = dailyGoals,
                                water = todayWater,
                                onWaterChange = { amount ->
                                    coroutineScope.launch {
                                        try {
                                            if (amount > 0) {
                                                val allowed = WaterTracker.nextAddition(todayWater)
                                                if (allowed > 0) repository.addWater(minOf(amount, allowed))
                                            } else if (amount < 0) {
                                                val allowed = WaterTracker.nextRemoval(todayWater)
                                                if (allowed > 0) repository.removeWater(minOf(-amount, allowed))
                                            }
                                        } catch (error: SQLiteException) {
                                            backupMessage = "Не удалось сохранить воду: ${error.message ?: "ошибка базы данных"}"
                                        }
                                    }
                                },
                                onAddFood = { requestFoodAdd("Перекус", today) },
                                onDiary = { selectedTab = DiaryTab.Diary },
                                onEditFood = { editingFoodId = it.id },
                                onDeleteFood = { deletingFoodId = it.id },
                            )
                            DiaryTab.Diary -> DiaryScreen(
                                colors = colors,
                                meals = diaryMeals,
                                selectedDate = selectedDiaryDate,
                                goals = dailyGoals,
                                onPreviousDay = { selectedDiaryDate = selectedDiaryDate.minusDays(1) },
                                onNextDay = { selectedDiaryDate = selectedDiaryDate.plusDays(1) },
                                canMoveForward = selectedDiaryDate < today,
                                onAddFood = { meal -> requestFoodAdd(meal, selectedDiaryDate) },
                                onEditFood = { editingFoodId = it.id },
                                onDeleteFood = { deletingFoodId = it.id },
                            )
                            DiaryTab.Catalog -> ProductCatalogScreen(
                                colors = colors,
                                repository = productCatalogRepository,
                                defaultMeal = addFoodMeal,
                                targetDate = LocalDate.parse(addFoodDateText),
                            )
                            DiaryTab.Recipes -> RecipeScreen(
                                colors = colors,
                                repository = recipeRepository,
                                productRepository = productCatalogRepository,
                                targetDate = selectedDiaryDate,
                                defaultMeal = addFoodMeal,
                                createRequest = recipeCreateRequest,
                                onCreateRequestHandled = { recipeCreateRequest = 0 },
                            )
                            DiaryTab.Stats -> StatsScreen(
                                colors = colors,
                                meals = allMeals,
                                water = todayWater,
                                weights = weightEntries,
                                measurements = bodyMeasurements,
                                bodyMetricsRepository = bodyMetricsRepository,
                            )
                            DiaryTab.Profile -> ProfileScreen(
                                colors = colors,
                                selectedTheme = themeName,
                                onThemeChange = {
                                    coroutineScope.launch {
                                        try {
                                            repository.setTheme(it)
                                        } catch (error: SQLiteException) {
                                            backupMessage = "Не удалось сохранить тему: ${error.message ?: "ошибка базы данных"}"
                                        }
                                    }
                                },
                                backupMessage = backupMessage,
                                lastBackupAt = lastBackupAt,
                                goals = dailyGoals,
                                onSaveGoals = { goals ->
                                    coroutineScope.launch {
                                        try {
                                            repository.setDailyGoals(goals)
                                            goalsMessage = "Дневные цели сохранены."
                                        } catch (error: SQLiteException) {
                                            goalsMessage = "Не удалось сохранить цели: ${error.message ?: "ошибка базы данных"}"
                                        } catch (error: IllegalArgumentException) {
                                            goalsMessage = "Не удалось сохранить цели: ${error.message ?: "проверьте значения"}"
                                        }
                                    }
                                },
                                goalsMessage = goalsMessage,
                                onGoalsEdited = { goalsMessage = null },
                                onCreateBackup = {
                                    backupMessage = null
                                    createBackupLauncher.launch(
                                        "diary-backup-${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmm"))}.json",
                                    )
                                },
                                onRestoreBackup = {
                                    backupMessage = null
                                    restoreBackupLauncher.launch(arrayOf("application/json", "text/*"))
                                },
                            )
                        }
                    }
                    BottomNavigation(
                        colors = colors,
                        selectedTab = selectedTab,
                        onSelect = { selectedTab = it },
                        onAdd = {
                            if (selectedTab == DiaryTab.Recipes) {
                                recipeCreateRequest += 1
                            } else {
                                requestFoodAdd(
                                    "Перекус",
                                    if (selectedTab == DiaryTab.Diary) selectedDiaryDate else today,
                                )
                            }
                        },
                    )
                    Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
                }

                AnimatedVisibility(
                    visible = showSplash,
                    enter = fadeIn(tween(240)) + scaleIn(
                        initialScale = 0.94f,
                        animationSpec = tween(420, easing = FastOutSlowInEasing),
                    ),
                    exit = fadeOut(tween(260)),
                ) {
                    SplashScreen(colors)
                }
            }
        }

        if (showAddFood) {
            AddFoodSheet(
                colors = colors,
                initialMeal = addFoodMeal,
                onDismiss = { showAddFood = false },
                onOpenCatalog = { meal ->
                    addFoodMeal = meal
                    showAddFood = false
                    selectedTab = DiaryTab.Catalog
                },
            )
        }

        editingFood?.let { food ->
            EditFoodDialog(
                colors = colors,
                food = food,
                onDismiss = { editingFoodId = null },
                onSave = { updated ->
                    coroutineScope.launch {
                        try {
                            repository.updateMeal(updated)
                            editingFoodId = null
                        } catch (error: SQLiteException) {
                            backupMessage = "Не удалось изменить запись: ${error.message ?: "ошибка базы данных"}"
                        }
                    }
                },
            )
        }

        deletingFood?.let { food ->
            AlertDialog(
                onDismissRequest = { deletingFoodId = null },
                title = { Text("Удалить запись?") },
                text = { Text("«${food.name}» будет удалён из дневника.") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            coroutineScope.launch {
                                try {
                                    repository.deleteMeal(food.id)
                                    deletingFoodId = null
                                } catch (error: SQLiteException) {
                                    backupMessage = "Не удалось удалить запись: ${error.message ?: "ошибка базы данных"}"
                                }
                            }
                        },
                    ) { Text("Удалить", color = colors.primary) }
                },
                dismissButton = {
                    TextButton(onClick = { deletingFoodId = null }) { Text("Отмена") }
                },
            )
        }

        pendingRestore?.let { backup ->
            AlertDialog(
                onDismissRequest = {
                    pendingRestore = null
                    pendingRestoreUri = null
                },
                title = { Text("Восстановить резервную копию?") },
                text = {
                    Text(
                        "Все текущие локальные данные будут заменены копией от ${backup.createdAt}: дневник, вода, " +
                            "каталог продуктов, рецепты и их ингредиенты, настройки, вес и замеры. " +
                            "Если копия не содержит какой-либо раздел, его текущие данные будут удалены.",
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            coroutineScope.launch {
                                try {
                                    backupManager.restoreBackup(backup)
                                    pendingRestore = null
                                    pendingRestoreUri = null
                                    backupMessage = "Данные восстановлены."
                                } catch (error: BackupException) {
                                    backupMessage = "Восстановление отменено: ${error.message}"
                                } catch (error: SQLiteException) {
                                    backupMessage = "Не удалось восстановить данные: ${error.message ?: "ошибка базы данных"}"
                                }
                            }
                        },
                    ) { Text("Заменить данные", color = colors.primary) }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            pendingRestore = null
                            pendingRestoreUri = null
                        },
                    ) { Text("Отмена") }
                },
            )
        }
    }
}

@Composable
private fun HomeScreen(
    colors: DiaryColors,
    meals: List<FoodEntry>,
    goals: DailyGoals,
    water: Int,
    onWaterChange: (Int) -> Unit,
    onAddFood: () -> Unit,
    onDiary: () -> Unit,
    onEditFood: (FoodEntry) -> Unit,
    onDeleteFood: (FoodEntry) -> Unit,
) {
    val nutrition = NutritionCalculator.totals(meals)
    val today = LocalDate.now().format(
        DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale("ru")),
    ).replaceFirstChar { it.titlecase(Locale("ru")) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = 20.dp,
            top = 14.dp,
            end = 20.dp,
            bottom = 22.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text("Привет, прекрасный день", color = colors.muted, fontSize = 13.sp)
                    Text(
                        "Твой дневник",
                        color = colors.text,
                        fontSize = 25.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(today, color = colors.muted, fontSize = 13.sp)
                }
                Box(
                    Modifier
                        .size(50.dp)
                        .clip(CircleShape)
                        .background(colors.softPink),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Favorite,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
        item {
            CalorieCard(
                colors = colors,
                nutrition = nutrition,
                goals = goals,
            )
        }
        item {
            WaterCard(colors = colors, water = water, onWaterChange = onWaterChange)
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Приёмы пищи", color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                TextButton(onClick = onDiary) {
                    Text("Весь дневник", color = colors.primary, fontSize = 13.sp)
                }
            }
        }
        items(meals.takeLast(3), key = { it.id }) { food ->
            FoodCard(
                colors = colors,
                food = food,
                onEdit = { onEditFood(food) },
                onDelete = { onDeleteFood(food) },
            )
        }
        item {
            Button(
                onClick = onAddFood,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.softPink,
                    contentColor = colors.text,
                ),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(8.dp))
                Text("Добавить продукт", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun CalorieCard(
    colors: DiaryColors,
    nutrition: ru.diary.pitaniya.data.DailyNutrition,
    goals: DailyGoals,
) {
    val calorieProgress = NutritionCalculator.progress(nutrition.calories, goals.calories)
    val progress by animateFloatAsState(
        targetValue = calorieProgress?.fraction?.toFloat() ?: 0f,
        animationSpec = tween(700, easing = FastOutSlowInEasing),
        label = "calorie-progress",
    )
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Баланс калорий", color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("По записям дневника", color = colors.muted, fontSize = 13.sp)
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.LocalFireDepartment,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            nutrition.calories.label("ккал"),
                            color = colors.text,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        goals.calories?.let {
                            Text(" / ${it.nutritionText()} ккал", color = colors.muted, fontSize = 13.sp)
                        }
                    }
                    when {
                        goals.calories == null -> Text("Цель не задана", color = colors.muted, fontSize = 12.sp)
                        calorieProgress == null && !nutrition.calories.isComplete ->
                            Text("Расчёт неполный: у части записей неизвестны калории.", color = colors.muted, fontSize = 11.sp)
                        calorieProgress != null && calorieProgress.exceeded > 0 ->
                            Text("Превышение ${calorieProgress.exceeded.nutritionText()} ккал", color = colors.primary, fontSize = 12.sp)
                        calorieProgress != null ->
                            Text("Осталось ${calorieProgress.remaining.nutritionText()} ккал", color = colors.green, fontSize = 12.sp)
                    }
                }
                CalorieRing(
                    colors = colors,
                    progress = progress,
                    progressLabel = calorieProgress?.let { "${(it.fraction * 100).toInt()}%" } ?: "—",
                )
            }
            Spacer(Modifier.height(18.dp))
            HorizontalDivider(color = colors.line, thickness = 1.dp)
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MacroValue("Белки", nutrition.protein, goals.protein, "г", colors.primary, colors)
                MacroValue("Жиры", nutrition.fat, goals.fat, "г", Color(0xFFD7A56D), colors)
                MacroValue("Углеводы", nutrition.carbs, goals.carbs, "г", colors.green, colors)
            }
            val additional = listOf(
                "Клетчатка" to nutrition.fiber,
                "Сахар" to nutrition.sugar,
                "Соль" to nutrition.salt,
                "Насыщенные жиры" to nutrition.saturatedFat,
            ).filter { (_, total) -> total.knownAmount != null }
            if (additional.isNotEmpty()) {
                Text(
                    additional.joinToString(" · ") { (label, total) -> "$label ${total.label("г")}" },
                    color = colors.muted,
                    fontSize = 11.sp,
                )
            }
        }
    }
}

@Composable
private fun CalorieRing(colors: DiaryColors, progress: Float, progressLabel: String) {
    Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 9.dp.toPx()
            drawArc(
                color = colors.softPink,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
            drawArc(
                color = colors.primary,
                startAngle = -90f,
                sweepAngle = 360f * progress,
                useCenter = false,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(progressLabel, color = colors.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(if (progressLabel == "—") "неполно" else "цель", color = colors.muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun RowScope.MacroValue(
    label: String,
    total: NutrientTotal,
    goal: Double?,
    unit: String,
    accent: Color,
    colors: DiaryColors,
) {
    Column(Modifier.weight(1f)) {
        Text(label, color = colors.muted, fontSize = 11.sp)
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(accent))
            Spacer(Modifier.width(5.dp))
            Text(total.label(unit), color = colors.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        when {
            goal == null -> Text("Цель —", color = colors.muted, fontSize = 10.sp)
            !total.isComplete -> Text("Расчёт неполный", color = colors.muted, fontSize = 10.sp)
            else -> {
                val progress = NutritionCalculator.progress(total, goal)
                Text(
                    progress?.let {
                        if (it.exceeded > 0) "Выше цели на ${it.exceeded.nutritionText()} $unit"
                        else "Осталось ${it.remaining.nutritionText()} $unit"
                    } ?: "—",
                    color = colors.muted,
                    fontSize = 10.sp,
                    maxLines = 1,
                )
                Box(
                    Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(colors.softPink),
                ) {
                    Box(
                        Modifier.fillMaxWidth(progress?.fraction?.toFloat() ?: 0f)
                            .height(4.dp).clip(CircleShape).background(accent),
                    )
                }
            }
        }
    }
}

@Composable
private fun WaterCard(colors: DiaryColors, water: Int, onWaterChange: (Int) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(colors.lavender),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.WaterDrop, contentDescription = null, tint = Color(0xFF8293BD))
            }
            Spacer(Modifier.width(12.dp))
            val addMl = WaterTracker.nextAddition(water)
            val removeMl = WaterTracker.nextRemoval(water)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Вода", color = colors.text, fontWeight = FontWeight.SemiBold)
                Text(waterCaption(water), color = colors.muted, fontSize = 12.sp)
                Box(
                    Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(colors.softPink),
                ) {
                    Box(
                        Modifier.fillMaxWidth(WaterTracker.goalFraction(water))
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF8293BD)),
                    )
                }
            }
            IconButton(
                onClick = { onWaterChange(-removeMl) },
                enabled = removeMl > 0,
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    Icons.Filled.Remove,
                    contentDescription = if (removeMl > 0) "Уменьшить воду на $removeMl мл" else "Воды пока нет",
                    tint = colors.muted,
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(
                onClick = { onWaterChange(addMl) },
                enabled = addMl > 0,
                modifier = Modifier.size(36.dp).clip(CircleShape).background(
                    if (addMl > 0) colors.softPink else colors.softPink.copy(alpha = 0.45f),
                ),
            ) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = if (addMl > 0) "Добавить $addMl мл" else "Достигнут дневной предел воды",
                    tint = if (addMl > 0) colors.text else colors.muted,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
    }
}

@Composable
private fun FoodCard(
    colors: DiaryColors,
    food: FoodEntry,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(colors.peach),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Favorite, contentDescription = null, tint = colors.primary, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(food.name, color = colors.text, fontWeight = FontWeight.SemiBold)
                Text(
                    "${food.meal} · ${food.detail} · ${food.quantity} ${food.unit} · " +
                        Instant.ofEpochMilli(food.createdAtMillis)
                            .atZone(ZoneId.systemDefault())
                            .format(DateTimeFormatter.ofPattern("HH:mm")),
                    color = colors.muted,
                    fontSize = 11.sp,
                    maxLines = 2,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    if (food.nutritionUnit == null) "— ккал"
                    else food.calories?.let { "${it.nutritionText()} ккал" } ?: "— ккал",
                    color = colors.text,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    if (food.nutritionUnit == null) "КБЖУ неизвестно"
                    else "Б ${food.protein?.nutritionText() ?: "—"} · " +
                        "Ж ${food.fat?.nutritionText() ?: "—"} · У ${food.carbs?.nutritionText() ?: "—"}",
                    color = colors.muted,
                    fontSize = 10.sp,
                    maxLines = 1,
                )
                Row {
                    IconButton(onClick = onEdit, modifier = Modifier.size(30.dp)) {
                        Icon(
                            Icons.Filled.Edit,
                            contentDescription = "Изменить ${food.name}",
                            tint = colors.muted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = "Удалить ${food.name}",
                            tint = colors.muted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiaryScreen(
    colors: DiaryColors,
    meals: List<FoodEntry>,
    selectedDate: LocalDate,
    goals: DailyGoals,
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
    canMoveForward: Boolean,
    onAddFood: (String) -> Unit,
    onEditFood: (FoodEntry) -> Unit,
    onDeleteFood: (FoodEntry) -> Unit,
) {
    val groups = listOf("Завтрак", "Обед", "Ужин", "Перекус")
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = 20.dp,
            top = 20.dp,
            end = 20.dp,
            bottom = 22.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Дневник", color = colors.text, fontSize = 27.sp, fontWeight = FontWeight.Bold)
            Text("Понемногу — тоже прогресс", color = colors.muted, fontSize = 14.sp)
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = onPreviousDay) {
                    Icon(Icons.Filled.ChevronLeft, contentDescription = "Предыдущий день", tint = colors.primary)
                }
                Text(
                    selectedDate.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale("ru"))),
                    color = colors.text,
                    fontWeight = FontWeight.SemiBold,
                )
                IconButton(onClick = onNextDay, enabled = canMoveForward) {
                    Icon(
                        Icons.Filled.ChevronRight,
                        contentDescription = "Следующий день",
                        tint = if (canMoveForward) colors.primary else colors.muted,
                    )
                }
            }
        }
        item {
            CalorieCard(
                colors = colors,
                nutrition = NutritionCalculator.totals(meals),
                goals = goals,
            )
        }
        groups.forEach { group ->
            val groupMeals = meals.filter { it.meal == group }
            val mealNutrition = NutritionCalculator.totals(groupMeals)
            item(key = "meal-header-$group") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(group, color = colors.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "${mealNutrition.calories.label("ккал")} · " +
                            "Б ${mealNutrition.protein.label("г")} · " +
                            "Ж ${mealNutrition.fat.label("г")} · " +
                            "У ${mealNutrition.carbs.label("г")}",
                        color = colors.muted,
                        fontSize = 10.sp,
                    )
                }
            }
            if (groupMeals.isEmpty()) {
                item(key = "meal-empty-$group") {
                    Text("Записей пока нет.", color = colors.muted, fontSize = 13.sp)
                }
            } else {
                items(groupMeals, key = { it.id }) { food ->
                    FoodCard(
                        colors = colors,
                        food = food,
                        onEdit = { onEditFood(food) },
                        onDelete = { onDeleteFood(food) },
                    )
                }
            }
            item {
                Button(
                    onClick = { onAddFood(group) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.softPink,
                        contentColor = colors.text,
                    ),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(7.dp))
                    Text("Добавить в $group")
                }
            }
        }
    }
}

@Composable
private fun StatsScreen(
    colors: DiaryColors,
    meals: List<FoodEntry>,
    water: Int,
    weights: List<WeightEntry>,
    measurements: List<BodyMeasurement>,
    bodyMetricsRepository: BodyMetricsRepository,
) {
    var showBodyTracking by rememberSaveable { mutableStateOf(false) }
    if (showBodyTracking) {
        BodyTrackingScreen(
            colors = colors,
            weights = weights,
            measurements = measurements,
            repository = bodyMetricsRepository,
            onBack = { showBodyTracking = false },
        )
        return
    }
    val today = LocalDate.now()
    val days = (6 downTo 0).map { today.minusDays(it.toLong()) }
    val dayTotals = days.map { day ->
        NutritionCalculator.totals(meals.filter { it.createdAtMillis.toLocalDate() == day }).calories
    }
    val values = dayTotals.map { it.knownAmount?.toFloat() ?: 0f }
    val labels = days.map { it.format(DateTimeFormatter.ofPattern("EE", Locale("ru"))) }
    val todayMeals = meals.filter { it.createdAtMillis.toLocalDate() == today }
    val recordedTotals = dayTotals.filterIndexed { index, total ->
        meals.any { it.createdAtMillis.toLocalDate() == days[index] } && total.knownAmount != null
    }
    val average = recordedTotals.mapNotNull { it.knownAmount }.average().takeIf { it.isFinite() }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text("Твоя статистика", color = colors.text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text("Маленькие шаги складываются в привычки", color = colors.muted, fontSize = 13.sp)
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                elevation = CardDefaults.cardElevation(1.dp),
            ) {
                Column(Modifier.padding(18.dp)) {
                    Text("Калории за неделю", color = colors.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(
                        average?.let { "Среднее за дни с данными · ${it.nutritionText()} ккал" }
                            ?: "За эту неделю нет записей с данными о калориях.",
                        color = colors.muted,
                        fontSize = 13.sp,
                    )
                    if (dayTotals.any { !it.isComplete }) {
                        Text("Часть дневных итогов неполная из-за неизвестных нутриентов.", color = colors.muted, fontSize = 11.sp)
                    }
                    Spacer(Modifier.height(18.dp))
                    WeeklyChart(values = values, labels = labels, colors = colors)
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard("Продуктов сегодня", "${todayMeals.size}", colors.softPink, colors, Modifier.weight(1f))
                StatCard("Вода сегодня", "$water мл", colors.lavender, colors, Modifier.weight(1f))
            }
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surface),
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Favorite, contentDescription = null, tint = colors.primary)
                    Spacer(Modifier.width(10.dp))
                    Text("Забота о себе важнее идеальных цифр.", color = colors.text, fontSize = 14.sp)
                }
            }
        }
        item {
            Button(
                modifier = Modifier.fillMaxWidth(),
                onClick = { showBodyTracking = true },
            ) {
                Text("Вес и замеры тела")
            }
        }
    }
}

@Composable
private fun WeeklyChart(values: List<Float>, labels: List<String>, colors: DiaryColors) {
    val maximum = values.maxOrNull()?.takeIf { it > 0f } ?: 1f
    Row(
        Modifier.fillMaxWidth().height(150.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
    ) {
        values.forEachIndexed { index, value ->
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                val height = ((value / maximum).coerceIn(0f, 1f) * 112).dp
                Box(
                    Modifier.width(22.dp).height(height).clip(RoundedCornerShape(10.dp))
                        .background(if (index == values.lastIndex) colors.primary else colors.softPink),
                )
                Spacer(Modifier.height(8.dp))
                Text(labels[index], color = colors.muted, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun StatCard(
    title: String,
    value: String,
    tint: Color,
    colors: DiaryColors,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(21.dp),
        colors = CardDefaults.cardColors(containerColor = tint),
    ) {
        Column(Modifier.padding(15.dp)) {
            Text(title, color = colors.muted, fontSize = 12.sp)
            Spacer(Modifier.height(7.dp))
            Text(value, color = colors.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ProfileScreen(
    colors: DiaryColors,
    selectedTheme: String,
    onThemeChange: (String) -> Unit,
    backupMessage: String?,
    lastBackupAt: String?,
    goals: DailyGoals,
    onSaveGoals: (DailyGoals) -> Unit,
    goalsMessage: String?,
    onGoalsEdited: () -> Unit,
    onCreateBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text("Профиль", color = colors.text, fontSize = 27.sp, fontWeight = FontWeight.Bold)
            Text("Настрой дневник под себя", color = colors.muted, fontSize = 14.sp)
        }
        item {
            DailyGoalsCard(
                colors = colors,
                goals = goals,
                message = goalsMessage,
                onEdited = onGoalsEdited,
                onSave = onSaveGoals,
            )
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                elevation = CardDefaults.cardElevation(1.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(54.dp).clip(CircleShape).background(colors.softPink),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.Person, contentDescription = null, tint = colors.primary, modifier = Modifier.size(28.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text("Твой профиль", color = colors.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text("Здесь начинается забота о себе", color = colors.muted, fontSize = 12.sp)
                    }
                }
            }
        }
        item {
            Text("Оформление", color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        item {
            ThemeOption("Нежно-розовая", "pink", Color(0xFFF8DDE5), colors, selectedTheme, onThemeChange)
        }
        item {
            ThemeOption("Светлая", "light", Color(0xFFE9EDF7), colors, selectedTheme, onThemeChange)
        }
        item {
            ThemeOption("Тёмная", "dark", Color(0xFF503C47), colors, selectedTheme, onThemeChange)
        }
        item {
            C0rServerInfoCard(
                colors = colors,
                proxyConfigured = BuildConfig.C0R_PROXY_BASE_URL.isNotBlank(),
            )
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Резервное копирование", color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        lastBackupAt?.let(::formatBackupDate)
                            ?.let { "Последняя копия создана $it" }
                            ?: "Резервная копия на этом устройстве ещё не создавалась.",
                        color = colors.muted,
                        fontSize = 12.sp,
                    )
                    Button(
                        onClick = onCreateBackup,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                    ) {
                        Text("Создать резервную копию")
                    }
                    Button(
                        onClick = onRestoreBackup,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.softPink,
                            contentColor = colors.text,
                        ),
                    ) {
                        Text("Восстановить из копии")
                    }
                    backupMessage?.let {
                        Text(
                            text = it,
                            color = if (it.startsWith("Не удалось") || it.startsWith("Восстановление отменено")) {
                                Color(0xFFB34356)
                            } else {
                                colors.green
                            },
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun C0rServerInfoCard(colors: DiaryColors, proxyConfigured: Boolean) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Text("Дополнительный каталог C0R", color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(
                "Ключ API хранится на сервере и не требуется пользователям приложения.",
                color = colors.muted,
                fontSize = 12.sp,
            )
            Text(
                if (proxyConfigured) {
                    "Серверный источник настроен. Если он временно недоступен, поиск продолжится через Open Food Facts."
                } else {
                    "Серверный источник пока не настроен. Локальный каталог и Open Food Facts продолжают работать."
                },
                color = if (proxyConfigured) colors.green else colors.muted,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun DailyGoalsCard(
    colors: DiaryColors,
    goals: DailyGoals,
    message: String?,
    onEdited: () -> Unit,
    onSave: (DailyGoals) -> Unit,
) {
    var calories by rememberSaveable(goals.calories) { mutableStateOf(goals.calories?.toString().orEmpty()) }
    var protein by rememberSaveable(goals.protein) { mutableStateOf(goals.protein?.toString().orEmpty()) }
    var fat by rememberSaveable(goals.fat) { mutableStateOf(goals.fat?.toString().orEmpty()) }
    var carbs by rememberSaveable(goals.carbs) { mutableStateOf(goals.carbs?.toString().orEmpty()) }
    var validation by rememberSaveable { mutableStateOf<String?>(null) }

    fun parseGoal(value: String, label: String): Double? {
        if (value.isBlank()) return null
        val parsed = value.replace(',', '.').toDoubleOrNull()
        require(parsed != null && parsed.isFinite() && parsed > 0) {
            "Проверьте цель «$label»: укажите положительное число или оставьте поле пустым."
        }
        return parsed
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Text("Дневные цели", color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(
                "Оставьте поле пустым, чтобы отключить цель. Это ваши настройки, не медицинская рекомендация.",
                color = colors.muted,
                fontSize = 12.sp,
            )
            EditorGoalField(calories, { calories = it; validation = null; onEdited() }, "Калории, ккал")
            EditorGoalField(protein, { protein = it; validation = null; onEdited() }, "Белки, г")
            EditorGoalField(fat, { fat = it; validation = null; onEdited() }, "Жиры, г")
            EditorGoalField(carbs, { carbs = it; validation = null; onEdited() }, "Углеводы, г")
            validation?.let { Text(it, color = Color(0xFFB34356), fontSize = 12.sp) }
            message?.let {
                Text(
                    it,
                    color = if (it.startsWith("Не удалось")) Color(0xFFB34356) else colors.green,
                    fontSize = 12.sp,
                )
            }
            Button(
                onClick = {
                    try {
                        onSave(
                            DailyGoals(
                                calories = parseGoal(calories, "калории"),
                                protein = parseGoal(protein, "белки"),
                                fat = parseGoal(fat, "жиры"),
                                carbs = parseGoal(carbs, "углеводы"),
                            ),
                        )
                    } catch (error: IllegalArgumentException) {
                        validation = error.message
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
            ) {
                Text("Сохранить цели")
            }
        }
    }
}

@Composable
private fun EditorGoalField(value: String, onChange: (String) -> Unit, label: String) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
    )
}

@Composable
private fun ThemeOption(
    title: String,
    value: String,
    swatch: Color,
    colors: DiaryColors,
    selected: String,
    onSelect: (String) -> Unit,
) {
    val isSelected = selected == value
    Card(
        modifier = Modifier.fillMaxWidth().clickable { onSelect(value) },
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        elevation = CardDefaults.cardElevation(if (isSelected) 2.dp else 0.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(29.dp).clip(CircleShape).background(swatch))
            Spacer(Modifier.width(12.dp))
            Text(title, color = colors.text, modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
            if (isSelected) {
                Icon(Icons.Filled.Check, contentDescription = "Выбрано", tint = colors.primary)
            }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun AddFoodSheet(
    colors: DiaryColors,
    initialMeal: String,
    onDismiss: () -> Unit,
    onOpenCatalog: (String) -> Unit,
) {
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    var selectedMeal by rememberSaveable(initialMeal) { mutableStateOf(initialMeal) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.background,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = screenHeight * 0.78f)
                .verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            Text("Добавить продукт", color = colors.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("Приём пищи", color = colors.muted, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Завтрак", "Обед", "Ужин", "Перекус").forEach { meal ->
                    TextButton(
                        onClick = { selectedMeal = meal },
                        modifier = Modifier.weight(1f),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 2.dp),
                    ) {
                        Text(
                            meal,
                            color = if (selectedMeal == meal) colors.primary else colors.muted,
                            fontSize = 11.sp,
                            maxLines = 1,
                        )
                    }
                }
            }
            Text(
                "Выберите продукт из каталога, чтобы рассчитать КБЖУ по его данным и порции.",
                color = colors.muted,
                fontSize = 13.sp,
            )
            TextButton(
                onClick = { onOpenCatalog(selectedMeal) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Открыть каталог продуктов", color = colors.primary)
            }
        }
    }
}

@Composable
private fun EditFoodDialog(
    colors: DiaryColors,
    food: FoodEntry,
    onDismiss: () -> Unit,
    onSave: (FoodEntry) -> Unit,
) {
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    var quantityText by rememberSaveable(food.id) { mutableStateOf(food.quantity.toString()) }
    var selectedMeal by rememberSaveable(food.id) { mutableStateOf(food.meal) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var validationMessage by rememberSaveable { mutableStateOf<String?>(null) }
    val previewQuantity = quantityText.replace(',', '.').toDoubleOrNull()
        ?.takeIf { it.isFinite() && it > 0 }
    val preview = if (
        previewQuantity != null &&
        food.nutritionUnit != null &&
        food.unitEquivalent != null
    ) {
        NutritionCalculator.calculate(
            food.nutritionFactsPer100(),
            NutritionCalculator.baseQuantity(previewQuantity, food.unitEquivalent),
        )
    } else {
        null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Изменить запись") },
        text = {
            Column(
                Modifier.heightIn(max = screenHeight * 0.52f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(food.name, color = colors.muted)
                OutlinedTextField(
                    value = quantityText,
                    onValueChange = {
                        quantityText = it
                        validationMessage = null
                    },
                    label = { Text("Количество, ${food.unit}") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
                if (preview != null) {
                    Text(
                        "После изменения: ${preview.calories?.let { "${it.nutritionText()} ккал" } ?: "ккал —"} · " +
                            "Б ${preview.protein?.nutritionText() ?: "—"} · " +
                            "Ж ${preview.fat?.nutritionText() ?: "—"} · " +
                            "У ${preview.carbs?.nutritionText() ?: "—"}",
                        color = colors.muted,
                        fontSize = 12.sp,
                    )
                } else {
                    Text(
                        "У этой старой записи нет подтверждённого снимка пищевой ценности; точный пересчёт невозможен.",
                        color = colors.muted,
                        fontSize = 12.sp,
                    )
                }
                Box {
                    TextButton(onClick = { expanded = true }) {
                        Text("Приём пищи: $selectedMeal", color = colors.primary)
                    }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        listOf("Завтрак", "Обед", "Ужин", "Перекус").forEach { meal ->
                            DropdownMenuItem(
                                text = { Text(meal) },
                                onClick = {
                                    selectedMeal = meal
                                    expanded = false
                                },
                            )
                        }
                    }
                }
                validationMessage?.let { Text(it, color = Color(0xFFB34356), fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val quantity = quantityText.replace(',', '.').toDoubleOrNull()
                    if (quantity == null || !quantity.isFinite() || quantity <= 0) {
                        validationMessage = "Введите количество больше нуля."
                    } else {
                        onSave(food.copy(quantity = quantity, meal = selectedMeal))
                    }
                },
            ) { Text("Сохранить", color = colors.primary) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@Composable
private fun BottomNavigation(
    colors: DiaryColors,
    selectedTab: DiaryTab,
    onSelect: (DiaryTab) -> Unit,
    onAdd: () -> Unit,
) {
    Surface(
        color = colors.surface,
        shadowElevation = 8.dp,
    ) {
        Row(
            Modifier.fillMaxWidth().height(66.dp).padding(horizontal = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            NavigationItem(Icons.Filled.Home, "Главная", selectedTab == DiaryTab.Home, colors) {
                onSelect(DiaryTab.Home)
            }
            NavigationItem(Icons.AutoMirrored.Filled.MenuBook, "Дневник", selectedTab == DiaryTab.Diary, colors) {
                onSelect(DiaryTab.Diary)
            }
            NavigationItem(Icons.Filled.Search, "Каталог", selectedTab == DiaryTab.Catalog, colors) {
                onSelect(DiaryTab.Catalog)
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(colors.primary).clickable(onClick = onAdd),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Добавить", tint = Color.White, modifier = Modifier.size(25.dp))
                }
            }
            NavigationItem(Icons.Filled.Restaurant, "Рецепты", selectedTab == DiaryTab.Recipes, colors) {
                onSelect(DiaryTab.Recipes)
            }
            NavigationItem(Icons.Filled.BarChart, "Статистика", selectedTab == DiaryTab.Stats, colors) {
                onSelect(DiaryTab.Stats)
            }
            NavigationItem(Icons.Filled.Person, "Профиль", selectedTab == DiaryTab.Profile, colors) {
                onSelect(DiaryTab.Profile)
            }
        }
    }
}

@Composable
private fun RowScope.NavigationItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    colors: DiaryColors,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (selected) colors.primary else colors.muted,
            modifier = Modifier.size(21.dp),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            label,
            color = if (selected) colors.primary else colors.muted,
            fontSize = 9.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

@Composable
private fun SplashScreen(colors: DiaryColors) {
    Column(
        Modifier.fillMaxSize().background(colors.background),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(
            painter = painterResource(R.mipmap.ic_launcher_legacy),
            contentDescription = null,
            modifier = Modifier.size(100.dp).clip(RoundedCornerShape(32.dp)),
        )
        Spacer(Modifier.height(18.dp))
        Text("Дневник питания", color = colors.text, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(5.dp))
        Text("бережно к себе, каждый день", color = colors.muted, fontSize = 13.sp)
    }
}
