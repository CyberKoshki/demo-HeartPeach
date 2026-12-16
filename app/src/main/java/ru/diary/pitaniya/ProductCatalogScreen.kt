package ru.diary.pitaniya

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import ru.diary.pitaniya.data.DuplicateProductException
import ru.diary.pitaniya.data.BarcodeAttemptResult
import ru.diary.pitaniya.data.BarcodeScanGuard
import ru.diary.pitaniya.data.InvalidBarcodeException
import ru.diary.pitaniya.data.ProductCatalogImportManager
import ru.diary.pitaniya.data.ProductCatalogRepository
import ru.diary.pitaniya.data.ProductEntity
import ru.diary.pitaniya.data.ProductImportProgress
import ru.diary.pitaniya.data.ProductLookup
import ru.diary.pitaniya.data.ProductSources
import ru.diary.pitaniya.data.NutritionCalculator
import ru.diary.pitaniya.data.nutritionFactsPer100
import java.io.IOException
import android.provider.Settings
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@Composable
internal fun ProductCatalogScreen(
    colors: DiaryColors,
    repository: ProductCatalogRepository,
    defaultMeal: String,
    targetDate: LocalDate,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val importer = remember(repository) { ProductCatalogImportManager(repository) }
    val preferences = remember(context) {
        context.getSharedPreferences("diary_settings", Context.MODE_PRIVATE)
    }
    val scanGuard = remember { BarcodeScanGuard() }
    var searchText by rememberSaveable { mutableStateOf("") }
    var barcodeText by rememberSaveable { mutableStateOf("") }
    var scannerOpen by rememberSaveable { mutableStateOf(false) }
    var resumeScannerAfterProduct by rememberSaveable { mutableStateOf(false) }
    var showCameraRationale by rememberSaveable { mutableStateOf(false) }
    var showCameraSettings by rememberSaveable { mutableStateOf(false) }
    var cameraPermissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var selectedProduct by remember { mutableStateOf<ProductEntity?>(null) }
    var selectedProductId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editingProduct by remember { mutableStateOf<ProductEntity?>(null) }
    var editingProductId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showEditor by rememberSaveable { mutableStateOf(false) }
    var pendingRefresh by remember { mutableStateOf<Pair<ProductEntity, ProductEntity>?>(null) }
    var pendingRefreshState by rememberSaveable { mutableStateOf<String?>(null) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var messageIsError by rememberSaveable { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var importProgress by remember { mutableStateOf<ProductImportProgress?>(null) }
    var importJob by remember { mutableStateOf<Job?>(null) }
    val productFlow = remember(repository, searchText) { repository.observeProducts(searchText) }
    val products by productFlow.collectAsState(initial = emptyList())
    LaunchedEffect(repository, selectedProductId) {
        val productId = selectedProductId
        selectedProduct = if (productId == null) null else repository.getProduct(productId)
    }
    LaunchedEffect(repository, editingProductId) {
        val productId = editingProductId
        editingProduct = if (productId == null) null else repository.getProduct(productId)
    }
    LaunchedEffect(pendingRefreshState) {
        val saved = pendingRefreshState ?: return@LaunchedEffect
        if (pendingRefresh == null) {
            try {
                val products = Json.decodeFromString<List<ProductEntity>>(saved)
                if (products.size == 2) pendingRefresh = products[0] to products[1]
            } catch (error: SerializationException) {
                pendingRefreshState = null
                message = "Не удалось восстановить подтверждение обновления после поворота."
                messageIsError = true
            }
        }
    }

    fun selectProduct(product: ProductEntity?) {
        selectedProduct = product
        selectedProductId = product?.id
    }

    fun closeProductDetails() {
        selectProduct(null)
        if (resumeScannerAfterProduct) {
            resumeScannerAfterProduct = false
            scanGuard.reset()
            scannerOpen = true
        }
    }

    fun searchBarcode(rawBarcode: String, fromScanner: Boolean = false) {
        if (searching) return
        searching = true
        scannerOpen = false
        barcodeText = rawBarcode
        message = null
        scope.launch {
            try {
                when (val result = repository.searchByBarcode(rawBarcode)) {
                    is ProductLookup.Found -> {
                        selectProduct(result.product)
                        resumeScannerAfterProduct = fromScanner
                        val successMessage = if (result.fromLocalDatabase) {
                            "Найдено в локальном каталоге."
                        } else if (result.product.source == ProductSources.C0R) {
                            "Найдено в C0R и сохранено на устройстве."
                        } else {
                            "Найдено в Open Food Facts и сохранено на устройстве."
                        }
                        message = result.warning?.let { "$successMessage $it" } ?: successMessage
                        messageIsError = false
                    }
                    ProductLookup.NotFound -> {
                        selectProduct(null)
                        resumeScannerAfterProduct = false
                        message = if (ProductCatalogRepository.normalizeGtin(rawBarcode) == null) {
                            "В локальном каталоге нет продукта с таким кодом."
                        } else {
                            "Продукт не найден. Проверьте код или добавьте его вручную."
                        }
                        messageIsError = false
                    }
                }
            } catch (error: Exception) {
                resumeScannerAfterProduct = false
                message = when (error) {
                    is InvalidBarcodeException -> error.message
                    is IOException -> error.message
                    else -> "Не удалось найти продукт: ${error.message ?: "ошибка каталога"}"
                }
                messageIsError = true
            } finally {
                searching = false
            }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        cameraPermissionGranted = granted
        if (granted) {
            scanGuard.reset()
            scannerOpen = true
        } else {
            scannerOpen = false
            message = "Доступ к камере не предоставлен. Введите штрихкод вручную."
            messageIsError = true
        }
    }

    fun requestScanner() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            cameraPermissionGranted = true
            scanGuard.reset()
            scannerOpen = true
            return
        }
        cameraPermissionGranted = false
        val activity = context as? Activity
        val showRationale = activity?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == true
        val wasRequested = preferences.getBoolean("camera_permission_requested", false)
        if (wasRequested && !showRationale) {
            showCameraSettings = true
        } else if (showRationale) {
            showCameraRationale = true
        } else {
            preferences.edit().putBoolean("camera_permission_requested", true).apply()
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importJob = scope.launch {
                try {
                    val displayName = displayName(context, uri)
                    val input = context.contentResolver.openInputStream(uri)
                        ?: throw IOException("Не удалось открыть выбранный файл.")
                    importer.import(input, displayName).collect { progress ->
                        importProgress = progress
                        if (progress.isComplete) {
                            messageIsError = progress.report.errors > 0
                            message = "Импорт завершён: добавлено ${progress.report.added}, " +
                                "обновлено ${progress.report.updated}, пропущено ${progress.report.skipped}, " +
                                "ошибок ${progress.report.errors}."
                        }
                    }
                } catch (error: CancellationException) {
                    message = "Импорт отменён. Уже сохранённые пакеты оставлены в каталоге."
                    messageIsError = false
                } catch (error: Exception) {
                    message = "Не удалось импортировать файл: ${error.message ?: "ошибка чтения"}"
                    messageIsError = true
                } finally {
                    importJob = null
                }
            }
        }
    }

    if (scannerOpen) {
        BarcodeScannerScreen(
            colors = colors,
            hasCameraPermission = cameraPermissionGranted,
            onBarcodeDetected = { rawBarcode ->
                when (val result = scanGuard.accept(rawBarcode)) {
                    is BarcodeAttemptResult.Accepted -> searchBarcode(result.barcode, fromScanner = true)
                    is BarcodeAttemptResult.Invalid -> {
                        scannerOpen = false
                        resumeScannerAfterProduct = false
                        message = "Код не распознан как поддерживаемый штрихкод."
                        messageIsError = true
                    }
                    BarcodeAttemptResult.Duplicate -> Unit
                }
            },
            onClose = {
                scannerOpen = false
                resumeScannerAfterProduct = false
                scanGuard.reset()
            },
            onManualEntry = {
                scannerOpen = false
                resumeScannerAfterProduct = false
                scanGuard.reset()
            },
        )
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 18.dp,
                top = 18.dp,
                end = 18.dp,
                bottom = 22.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
        item {
            Text("Каталог продуктов", color = colors.text, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            Text("Локальная база работает и без интернета", color = colors.muted, fontSize = 13.sp)
        }
        item {
            Button(
                onClick = ::requestScanner,
                enabled = !searching,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
            ) {
                Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(7.dp))
                Text("Сканировать штрихкод")
            }
        }
        item {
            OutlinedTextField(
                value = searchText,
                onValueChange = { searchText = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Название или бренд") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
            )
        }
        item {
            OutlinedTextField(
                value = barcodeText,
                onValueChange = {
                    barcodeText = it.filter { char ->
                        char.isLetterOrDigit() || char.isWhitespace() || char in "-.$/+%()"
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Штрихкод") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                singleLine = true,
            )
            Button(
                onClick = { searchBarcode(barcodeText) },
                enabled = !searching,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(7.dp))
                Text(if (searching) "Ищем…" else "Найти по штрихкоду")
            }
        }
        item {
            Button(
                onClick = {
                    editingProduct = null
                    editingProductId = null
                    showEditor = true
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.softPink,
                    contentColor = colors.text,
                ),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(7.dp))
                Text("Создать продукт вручную")
            }
        }
        item {
            Text(
                if (searchText.isBlank()) "Сохранённые продукты" else "Результаты локального поиска",
                color = colors.text,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        if (products.isEmpty()) {
            item {
                Text(
                    if (searchText.isBlank()) "Каталог пока пуст. Найдите продукт по штрихкоду или добавьте его вручную."
                    else "В локальном каталоге совпадений нет.",
                    color = colors.muted,
                    fontSize = 13.sp,
                )
            }
        } else {
            items(products, key = { it.id }) { product ->
                ProductRow(
                    colors = colors,
                    product = product,
                    onClick = { selectProduct(product) },
                    onFavorite = {
                        scope.launch {
                            try {
                                repository.setFavorite(product.id, !product.isFavorite)
                            } catch (error: Exception) {
                                message = "Не удалось обновить избранное: ${error.message}"
                                messageIsError = true
                            }
                        }
                    },
                )
            }
        }
        item {
            ImportCard(
                colors = colors,
                progress = importProgress,
                importRunning = importJob?.isActive == true,
                onImport = {
                    importLauncher.launch(
                        arrayOf(
                            "text/*",
                            "application/json",
                            "application/x-ndjson",
                            "application/gzip",
                            "application/octet-stream",
                        ),
                    )
                },
                onCancel = { importJob?.cancel() },
            )
        }
        if (message != null) {
            item {
                Text(
                    text = message.orEmpty(),
                    color = if (messageIsError) Color(0xFFB34356) else colors.green,
                    fontSize = 12.sp,
                )
            }
        }
    }
    }

    selectedProduct?.let { product ->
        ProductDetailDialog(
            colors = colors,
            product = product,
            defaultMeal = defaultMeal,
            onDismiss = ::closeProductDetails,
            onFavorite = {
                scope.launch {
                    try {
                        repository.setFavorite(product.id, !product.isFavorite)
                        selectProduct(product.copy(isFavorite = !product.isFavorite))
                    } catch (error: Exception) {
                        message = "Не удалось обновить избранное: ${error.message}"
                        messageIsError = true
                    }
                }
            },
            onEdit = {
                editingProduct = product
                editingProductId = product.id
                showEditor = true
                selectProduct(null)
            },
            onRefresh = {
                scope.launch {
                    try {
                        val candidate = repository.fetchRefreshCandidate(product.id)
                        if (product.isManuallyEdited) {
                            pendingRefresh = product to candidate
                            pendingRefreshState = Json.encodeToString(listOf(product, candidate))
                            selectProduct(null)
                        } else {
                            selectProduct(repository.applyRefresh(product.id, candidate, confirmManualChanges = false))
                            message = "Информация обновлена из Open Food Facts."
                            messageIsError = false
                        }
                    } catch (error: Exception) {
                        message = "Не удалось обновить продукт: ${error.message ?: "ошибка источника"}"
                        messageIsError = true
                    }
                }
            },
            onAdd = { quantity, unit, meal, equivalent, density ->
                scope.launch {
                    try {
                        val createdAtMillis = targetDate.atTime(LocalTime.now())
                            .atZone(ZoneId.systemDefault())
                            .toInstant()
                            .toEpochMilli()
                        repository.addProductToDiary(
                            productId = product.id,
                            quantity = quantity,
                            unit = unit,
                            meal = meal,
                            explicitEquivalent = equivalent,
                            densityGramsPerMl = density,
                            createdAtMillis = createdAtMillis,
                        )
                        closeProductDetails()
                        message = "Продукт добавлен в дневник."
                        messageIsError = false
                    } catch (error: Exception) {
                        message = "Не удалось добавить продукт: ${error.message ?: "ошибка дневника"}"
                        messageIsError = true
                    }
                }
            },
        )
    }

    if (showEditor) {
        ProductEditorDialog(
            colors = colors,
            product = editingProduct,
            onDismiss = {
                showEditor = false
                editingProduct = null
                editingProductId = null
            },
            onSave = { draft ->
                scope.launch {
                    try {
                        val existing = editingProduct
                        val saved = if (existing == null) {
                            repository.createManualProduct(draft)
                        } else {
                            repository.updateManualProduct(draft.copy(id = existing.id))
                        }
                        showEditor = false
                        editingProduct = null
                        editingProductId = null
                        selectProduct(saved)
                        message = if (existing == null) "Продукт сохранён локально." else "Изменения сохранены."
                        messageIsError = false
                    } catch (error: Exception) {
                        message = when (error) {
                            is DuplicateProductException -> error.message
                            else -> "Не удалось сохранить продукт: ${error.message ?: "ошибка каталога"}"
                        }
                        messageIsError = true
                    }
                }
            },
        )
    }

    pendingRefresh?.let { (current, candidate) ->
        val changedFields = repository.changedFields(current, candidate)
        AlertDialog(
            onDismissRequest = {
                pendingRefresh = null
                pendingRefreshState = null
            },
            title = { Text("Обновить ручные данные?") },
            text = {
                Text(
                    if (changedFields.isEmpty()) {
                        "Источник не содержит новых значений. Ваши ручные данные останутся без изменений."
                    } else {
                        "Open Food Facts заменит изменённые вами поля: ${changedFields.joinToString()}. " +
                            "Изменение не затронет уже добавленные записи дневника."
                    },
                )
            },
            confirmButton = {
                TextButton(
                    enabled = changedFields.isNotEmpty(),
                    onClick = {
                        scope.launch {
                            try {
                                selectProduct(repository.applyRefresh(
                                    current.id,
                                    candidate,
                                    confirmManualChanges = true,
                                ))
                                message = "Данные Open Food Facts применены по вашему подтверждению."
                                messageIsError = false
                                pendingRefresh = null
                                pendingRefreshState = null
                            } catch (error: Exception) {
                                message = "Не удалось применить обновление: ${error.message}"
                                messageIsError = true
                            }
                        }
                    },
                ) { Text("Заменить поля", color = colors.primary) }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingRefresh = null
                        pendingRefreshState = null
                    },
                ) { Text("Оставить мои данные") }
            },
        )
    }

    if (showCameraRationale) {
        AlertDialog(
            onDismissRequest = { showCameraRationale = false },
            title = { Text("Доступ к камере") },
            text = { Text("Камера нужна только для сканирования штрихкода. Можно продолжить ручным вводом.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showCameraRationale = false
                        preferences.edit().putBoolean("camera_permission_requested", true).apply()
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    },
                ) { Text("Разрешить", color = colors.primary) }
            },
            dismissButton = {
                TextButton(onClick = { showCameraRationale = false }) { Text("Ввести вручную") }
            },
        )
    }

    if (showCameraSettings) {
        AlertDialog(
            onDismissRequest = { showCameraSettings = false },
            title = { Text("Разрешение камеры отключено") },
            text = { Text("Разрешите доступ к камере в настройках Android или продолжите ручным вводом.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showCameraSettings = false
                        context.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null),
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    },
                ) { Text("Открыть настройки", color = colors.primary) }
            },
            dismissButton = {
                TextButton(onClick = { showCameraSettings = false }) { Text("Ввести вручную") }
            },
        )
    }
}

@Composable
private fun ProductRow(
    colors: DiaryColors,
    product: ProductEntity,
    onClick: () -> Unit,
    onFavorite: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 7.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(product.name, color = colors.text, fontWeight = FontWeight.SemiBold)
                val info = listOfNotNull(product.brand, product.barcode).joinToString(" · ")
                if (info.isNotBlank()) Text(info, color = colors.muted, fontSize = 11.sp)
                Text(
                    "На 100 ${product.unit}: ${product.caloriesPer100?.let { "${it.pretty()} ккал" } ?: "ккал —"} · " +
                        "Б ${product.proteinPer100?.pretty() ?: "—"} · " +
                        "Ж ${product.fatPer100?.pretty() ?: "—"} · " +
                        "У ${product.carbsPer100?.pretty() ?: "—"} · " +
                        "клетчатка ${product.fiberPer100?.pretty() ?: "—"}",
                    color = colors.muted,
                    fontSize = 11.sp,
                    maxLines = 2,
                )
            }
            IconButton(onClick = onFavorite) {
                Icon(
                    if (product.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = if (product.isFavorite) "Убрать из избранного" else "В избранное",
                    tint = if (product.isFavorite) colors.primary else colors.muted,
                )
            }
        }
    }
}

@Composable
private fun ProductDetailDialog(
    colors: DiaryColors,
    product: ProductEntity,
    onDismiss: () -> Unit,
    onFavorite: () -> Unit,
    onEdit: () -> Unit,
    onRefresh: () -> Unit,
    defaultMeal: String,
    onAdd: (Double, String, String, Double?, Double?) -> Unit,
) {
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    var quantityText by rememberSaveable(product.id) { mutableStateOf("100") }
    var selectedUnit by rememberSaveable(product.id) { mutableStateOf(product.unit) }
    var customUnit by rememberSaveable(product.id) { mutableStateOf("мера") }
    var equivalentText by rememberSaveable(product.id) { mutableStateOf("") }
    var densityText by rememberSaveable(product.id) { mutableStateOf("") }
    var meal by rememberSaveable(product.id, defaultMeal) { mutableStateOf(defaultMeal) }
    var unitExpanded by rememberSaveable(product.id) { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var validation by rememberSaveable { mutableStateOf<String?>(null) }
    fun parsePositive(value: String): Double? =
        value.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }

    val quantity = parsePositive(quantityText)
    val equivalentInput = parsePositive(equivalentText)
    val density = parsePositive(densityText)
    val quantityUnit = if (selectedUnit == NutritionCalculator.CUSTOM_UNIT) customUnit.trim() else selectedUnit
    val factor = if (quantityUnit.isNotBlank()) {
        NutritionCalculator.equivalentInNutritionUnits(
            quantityUnit = quantityUnit,
            nutritionUnit = product.unit,
            explicitEquivalent = equivalentInput,
            densityGramsPerMl = density,
        )
    } else {
        null
    }
    val preview = if (quantity != null && factor != null) {
        NutritionCalculator.calculate(
            product.nutritionFactsPer100(),
            NutritionCalculator.baseQuantity(quantity, factor),
        )
    } else {
        null
    }
    val unitIsMass = quantityUnit == "г" || quantityUnit == "кг"
    val unitIsVolume = quantityUnit == "мл" || quantityUnit == "л"
    val needsDensity = (unitIsMass && product.unit == "мл") || (unitIsVolume && product.unit == "г")
    val needsEquivalent = selectedUnit == NutritionCalculator.PORTION_UNIT ||
        selectedUnit == NutritionCalculator.PIECE_UNIT ||
        selectedUnit == NutritionCalculator.CUSTOM_UNIT
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(product.name, color = colors.text) },
        text = {
            Column(
                Modifier.heightIn(max = minOf(470.dp, screenHeight * 0.48f))
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Text("Бренд: ${product.brand ?: "не указан"}", color = colors.muted)
                Text("Категория: ${product.category ?: "не указана"}", color = colors.muted)
                Text("Штрихкод: ${product.barcode ?: "не указан"}", color = colors.muted)
                Text("Источник: ${product.sourceLabel()}", color = colors.muted)
                Text("Пищевая ценность на 100 ${product.unit}", color = colors.text, fontWeight = FontWeight.SemiBold)
                Text(
                    "Калории ${product.caloriesPer100?.let { "${it.pretty()} ккал" } ?: "—"} · " +
                        "Белки ${product.proteinPer100?.let { "${it.pretty()} г" } ?: "—"}",
                    color = colors.muted,
                )
                Text(
                    "Жиры ${product.fatPer100?.let { "${it.pretty()} г" } ?: "—"} · " +
                        "Углеводы ${product.carbsPer100?.let { "${it.pretty()} г" } ?: "—"}",
                    color = colors.muted,
                )
                Text(
                    "Клетчатка ${product.fiberPer100?.let { "${it.pretty()} г" } ?: "—"} · " +
                        "Сахар ${product.sugarPer100?.let { "${it.pretty()} г" } ?: "—"} · " +
                        "Соль ${product.saltPer100?.let { "${it.pretty()} г" } ?: "—"} · " +
                        "Насыщенные жиры ${product.saturatedFatPer100?.let { "${it.pretty()} г" } ?: "—"}",
                    color = colors.muted,
                )
                Text("Упаковка: ${product.packageQuantity?.pretty() ?: "—"} ${product.packageUnit.orEmpty()}", color = colors.muted)
                OutlinedTextField(
                    value = quantityText,
                    onValueChange = { quantityText = it; validation = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Количество, $quantityUnit") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
                Box {
                    TextButton(onClick = { unitExpanded = true }) {
                        Text("Единица: $quantityUnit", color = colors.primary)
                    }
                    DropdownMenu(expanded = unitExpanded, onDismissRequest = { unitExpanded = false }) {
                        listOf(
                            product.unit,
                            if (product.unit == "г") "кг" else "л",
                            if (product.unit == "г") "мл" else "г",
                            if (product.unit == "г") "л" else "кг",
                            NutritionCalculator.PORTION_UNIT,
                            NutritionCalculator.PIECE_UNIT,
                            NutritionCalculator.CUSTOM_UNIT,
                        ).distinct().forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option) },
                                onClick = {
                                    selectedUnit = option
                                    validation = null
                                    unitExpanded = false
                                },
                            )
                        }
                    }
                }
                if (selectedUnit == NutritionCalculator.CUSTOM_UNIT) {
                    OutlinedTextField(
                        value = customUnit,
                        onValueChange = { customUnit = it; validation = null },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Название своей единицы") },
                        singleLine = true,
                    )
                }
                if (needsEquivalent) {
                    OutlinedTextField(
                        value = equivalentText,
                        onValueChange = { equivalentText = it; validation = null },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Размер одной единицы, ${product.unit}") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                    )
                }
                if (needsDensity) {
                    OutlinedTextField(
                        value = densityText,
                        onValueChange = { densityText = it; validation = null },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Плотность, г/мл") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { expanded = true }) { Text("Приём пищи: $meal", color = colors.primary) }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        ProductCatalogRepository.MEAL_TYPES.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option) },
                                onClick = { meal = option; expanded = false },
                            )
                        }
                    }
                }
                Text("Расчёт на выбранное количество", color = colors.text, fontWeight = FontWeight.SemiBold)
                if (preview == null) {
                    Text(
                        when {
                            needsEquivalent && equivalentInput == null ->
                                "Укажите массу или объём одной порции/штуки."
                            needsDensity && density == null ->
                                "Для перевода массы и объёма нужна плотность; без неё расчёт недоступен."
                            else -> "Введите корректное количество для предварительного расчёта."
                        },
                        color = colors.muted,
                        fontSize = 12.sp,
                    )
                } else {
                    Text(
                        "Калории ${preview.calories?.let { "${it.pretty()} ккал" } ?: "—"} · " +
                            "Б ${preview.protein?.let { "${it.pretty()} г" } ?: "—"} · " +
                            "Ж ${preview.fat?.let { "${it.pretty()} г" } ?: "—"} · " +
                            "У ${preview.carbs?.let { "${it.pretty()} г" } ?: "—"}",
                        color = colors.text,
                    )
                    Text(
                        "Клетчатка ${preview.fiber?.pretty() ?: "—"} · " +
                            "сахар ${preview.sugar?.pretty() ?: "—"} · соль ${preview.salt?.pretty() ?: "—"} · " +
                            "насыщенные жиры ${preview.saturatedFat?.pretty() ?: "—"}",
                        color = colors.muted,
                        fontSize = 12.sp,
                    )
                    if (
                        preview.calories == null || preview.protein == null || preview.fat == null ||
                        preview.carbs == null || preview.fiber == null || preview.sugar == null ||
                        preview.salt == null || preview.saturatedFat == null
                    ) {
                        Text("Часть нутриентов неизвестна; итог будет неполным.", color = colors.muted, fontSize = 12.sp)
                    }
                }
                validation?.let { Text(it, color = Color(0xFFB34356), fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (quantity == null) {
                        validation = "Введите количество больше нуля."
                    } else if (quantityUnit.isBlank()) {
                        validation = "Введите название своей единицы измерения."
                    } else if (factor == null) {
                        validation = when {
                            needsEquivalent -> "Укажите массу или объём одной выбранной единицы."
                            needsDensity -> "Укажите плотность для перевода между массой и объёмом."
                            else -> "Не удалось преобразовать выбранную единицу."
                        }
                    } else {
                        onAdd(quantity, quantityUnit, meal, equivalentInput, density)
                    }
                },
            ) { Text("В дневник", color = colors.primary) }
        },
        dismissButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = onEdit) { Text("Изменить") }
                Row {
                    TextButton(onClick = onFavorite) {
                        Text(if (product.isFavorite) "Убрать из избранного" else "В избранное")
                    }
                    if (ProductCatalogRepository.normalizeGtin(product.barcode.orEmpty()) != null) {
                        TextButton(onClick = onRefresh) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text("Обновить")
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun ProductEditorDialog(
    colors: DiaryColors,
    product: ProductEntity?,
    onDismiss: () -> Unit,
    onSave: (ProductEntity) -> Unit,
) {
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    var name by rememberSaveable(product?.id) { mutableStateOf(product?.name.orEmpty()) }
    var brand by rememberSaveable(product?.id) { mutableStateOf(product?.brand.orEmpty()) }
    var category by rememberSaveable(product?.id) { mutableStateOf(product?.category.orEmpty()) }
    var barcode by rememberSaveable(product?.id) { mutableStateOf(product?.barcode.orEmpty()) }
    var unit by rememberSaveable(product?.id) { mutableStateOf(product?.unit ?: "г") }
    var calories by rememberSaveable(product?.id) { mutableStateOf(product?.caloriesPer100?.toString().orEmpty()) }
    var protein by rememberSaveable(product?.id) { mutableStateOf(product?.proteinPer100?.toString().orEmpty()) }
    var fat by rememberSaveable(product?.id) { mutableStateOf(product?.fatPer100?.toString().orEmpty()) }
    var carbs by rememberSaveable(product?.id) { mutableStateOf(product?.carbsPer100?.toString().orEmpty()) }
    var fiber by rememberSaveable(product?.id) { mutableStateOf(product?.fiberPer100?.toString().orEmpty()) }
    var sugar by rememberSaveable(product?.id) { mutableStateOf(product?.sugarPer100?.toString().orEmpty()) }
    var salt by rememberSaveable(product?.id) { mutableStateOf(product?.saltPer100?.toString().orEmpty()) }
    var saturatedFat by rememberSaveable(product?.id) { mutableStateOf(product?.saturatedFatPer100?.toString().orEmpty()) }
    var packageQuantity by rememberSaveable(product?.id) { mutableStateOf(product?.packageQuantity?.toString().orEmpty()) }
    var packageUnit by rememberSaveable(product?.id) { mutableStateOf(product?.packageUnit.orEmpty()) }
    var validation by rememberSaveable(product?.id) { mutableStateOf<String?>(null) }

    fun parseNumber(value: String, label: String): Double? {
        if (value.isBlank()) return null
        val parsed = value.replace(',', '.').toDoubleOrNull()
        if (parsed == null || !parsed.isFinite() || parsed < 0) {
            throw IllegalArgumentException("Проверьте поле «$label»: требуется неотрицательное число.")
        }
        return parsed
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text(if (product == null) "Новый продукт" else "Изменить продукт") },
        text = {
            Column(
                Modifier.fillMaxWidth(0.94f).heightIn(max = minOf(560.dp, screenHeight * 0.55f))
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                EditorField(name, { name = it }, "Название *")
                EditorField(brand, { brand = it }, "Бренд")
                EditorField(category, { category = it }, "Категория")
                EditorField(barcode, { barcode = it }, "Штрихкод")
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    listOf("г", "мл").forEach { option ->
                        TextButton(onClick = { unit = option }) {
                            Text(option, color = if (unit == option) colors.primary else colors.muted)
                        }
                    }
                }
                Text("Пищевая ценность на 100 $unit; неизвестные поля оставьте пустыми.", color = colors.muted, fontSize = 12.sp)
                EditorField(calories, { calories = it }, "Калории, ккал", numeric = true)
                EditorField(protein, { protein = it }, "Белки, г", numeric = true)
                EditorField(fat, { fat = it }, "Жиры, г", numeric = true)
                EditorField(carbs, { carbs = it }, "Углеводы, г", numeric = true)
                EditorField(fiber, { fiber = it }, "Клетчатка, г", numeric = true)
                EditorField(sugar, { sugar = it }, "Сахар, г", numeric = true)
                EditorField(salt, { salt = it }, "Соль, г", numeric = true)
                EditorField(saturatedFat, { saturatedFat = it }, "Насыщенные жиры, г", numeric = true)
                EditorField(packageQuantity, { packageQuantity = it }, "Масса или объём упаковки", numeric = true)
                EditorField(packageUnit, { packageUnit = it }, "Единица упаковки (г, кг, мл, л)")
                validation?.let { Text(it, color = Color(0xFFB34356), fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    try {
                        if (name.isBlank()) throw IllegalArgumentException("Введите название продукта.")
                        val draft = ProductEntity(
                            barcode = barcode.ifBlank { null },
                            name = name,
                            nameKey = ProductCatalogRepository.normalizeSearchText(name),
                            brand = brand.ifBlank { null },
                            brandKey = brand.ifBlank { null }?.let(ProductCatalogRepository::normalizeSearchText),
                            category = category.ifBlank { null },
                            caloriesPer100 = parseNumber(calories, "калории"),
                            proteinPer100 = parseNumber(protein, "белки"),
                            fatPer100 = parseNumber(fat, "жиры"),
                            carbsPer100 = parseNumber(carbs, "углеводы"),
                            fiberPer100 = parseNumber(fiber, "клетчатка"),
                            sugarPer100 = parseNumber(sugar, "сахар"),
                            saltPer100 = parseNumber(salt, "соль"),
                            saturatedFatPer100 = parseNumber(saturatedFat, "насыщенные жиры"),
                            packageQuantity = parseNumber(packageQuantity, "упаковка"),
                            packageUnit = packageUnit.ifBlank { null },
                            unit = unit,
                            source = ProductSources.MANUAL,
                            sourceId = product?.sourceId,
                            isFavorite = product?.isFavorite ?: false,
                            id = product?.id ?: 0,
                        )
                        onSave(draft)
                    } catch (error: IllegalArgumentException) {
                        validation = error.message
                    }
                },
            ) { Text("Сохранить", color = colors.primary) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

@Composable
private fun EditorField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    numeric: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
        singleLine = true,
    )
}

@Composable
private fun ImportCard(
    colors: DiaryColors,
    progress: ProductImportProgress?,
    importRunning: Boolean,
    onImport: () -> Unit,
    onCancel: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Импорт каталога", color = colors.text, fontWeight = FontWeight.Bold)
            Text(
                "Файлы обрабатываются потоком. Для USDA выбирайте food.csv, затем branded_food.csv и food_nutrient.csv.",
                color = colors.muted,
                fontSize = 11.sp,
            )
            Button(
                onClick = onImport,
                enabled = !importRunning,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(15.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.softPink, contentColor = colors.text),
            ) {
                Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(7.dp))
                Text("Выбрать файл каталога")
            }
            if (importRunning) {
                TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Отменить импорт") }
            }
            progress?.let { current ->
                Text(
                    "${if (current.isComplete) "Завершено" else "Обработано"}: ${current.report.scanned}; " +
                        "добавлено ${current.report.added}, обновлено ${current.report.updated}, " +
                        "пропущено ${current.report.skipped}, ошибок ${current.report.errors}",
                    color = colors.muted,
                    fontSize = 11.sp,
                )
                current.report.errorSamples.forEach { sample ->
                    Text(sample, color = Color(0xFFB34356), fontSize = 10.sp, maxLines = 2)
                }
            }
        }
    }
}

private fun ProductEntity.sourceLabel(): String = when (source) {
    ProductSources.OPEN_FOOD_FACTS -> "Open Food Facts" + if (isManuallyEdited) " · изменён вручную" else ""
    ProductSources.C0R -> "C0R Food API" + if (isManuallyEdited) " · изменён вручную" else ""
    ProductSources.USDA -> "USDA FoodData Central" + if (isManuallyEdited) " · изменён вручную" else ""
    ProductSources.MANUAL -> if (isManuallyEdited) "Вручную" else "Локальный каталог"
    else -> source
}

private fun Double.pretty(): String = if (this % 1.0 == 0.0) toLong().toString() else "%.1f".format(this)

private fun displayName(context: Context, uri: Uri): String {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0) return cursor.getString(index)
        }
    }
    return uri.lastPathSegment?.substringAfterLast('/') ?: "catalog.csv"
}
