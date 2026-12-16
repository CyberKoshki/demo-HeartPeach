package ru.diary.pitaniya

import android.database.sqlite.SQLiteException
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import ru.diary.pitaniya.data.DailyNutrition
import ru.diary.pitaniya.data.NutritionCalculator
import ru.diary.pitaniya.data.ProductCatalogRepository
import ru.diary.pitaniya.data.ProductEntity
import ru.diary.pitaniya.data.RecipeCalculator
import ru.diary.pitaniya.data.RecipeEntity
import ru.diary.pitaniya.data.RecipeIngredientEntity
import ru.diary.pitaniya.data.RecipeNutrition
import ru.diary.pitaniya.data.RecipeRepository
import ru.diary.pitaniya.data.nutritionFactsPer100
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.Locale

@Composable
internal fun RecipeScreen(
    colors: DiaryColors,
    repository: RecipeRepository,
    productRepository: ProductCatalogRepository,
    targetDate: LocalDate,
    defaultMeal: String,
    createRequest: Int,
    onCreateRequestHandled: (Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val recipes by repository.observeRecipes().collectAsState(initial = emptyList())
    var selectedRecipeId by rememberSaveable { mutableStateOf<Long?>(null) }
    var createMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var searchText by rememberSaveable { mutableStateOf("") }
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    val ingredientsFlow = remember(repository, selectedRecipeId) {
        selectedRecipeId?.let(repository::observeIngredients) ?: flowOf(emptyList())
    }
    val ingredients by ingredientsFlow.collectAsState(initial = emptyList())

    fun createRecipe() {
        scope.launch {
            try {
                selectedRecipeId = repository.createRecipe()
                createMessage = null
            } catch (error: SQLiteException) {
                createMessage = "Не удалось создать рецепт: ${error.message ?: "ошибка базы данных"}"
            }
        }
    }

    LaunchedEffect(createRequest) {
        if (createRequest != 0) {
            onCreateRequestHandled(createRequest)
            createRecipe()
        }
    }

    val recipe = selectedRecipeId?.let { id -> recipes.firstOrNull { it.id == id } }
    if (selectedRecipeId != null && recipe == null) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("Загружаем рецепт…", color = colors.muted)
        }
        return
    }

    if (recipe != null) {
        RecipeEditor(
            colors = colors,
            recipe = recipe,
            ingredients = ingredients,
            repository = repository,
            productRepository = productRepository,
            targetDate = targetDate,
            defaultMeal = defaultMeal,
            onBack = { selectedRecipeId = null },
        )
    } else {
        val visibleRecipes = recipes.filter { recipe ->
            (!favoritesOnly || recipe.isFavorite) &&
                (searchText.isBlank() || recipe.name.contains(searchText.trim(), ignoreCase = true))
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Column {
                    Spacer(Modifier.height(16.dp))
                    Text("Мои рецепты", color = colors.text, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    Text("Состав, порции и пищевая ценность", color = colors.muted, fontSize = 13.sp)
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = searchText,
                        onValueChange = { searchText = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Поиск по названию") },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { favoritesOnly = !favoritesOnly }) {
                            Icon(
                                if (favoritesOnly) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                contentDescription = null,
                                tint = colors.primary,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (favoritesOnly) "Все рецепты" else "Избранные")
                        }
                        Spacer(Modifier.weight(1f))
                        Button(onClick = ::createRecipe) {
                            Icon(Icons.Filled.Add, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Создать")
                        }
                    }
                    createMessage?.let { Text(it, color = colors.primary, fontSize = 13.sp) }
                }
            }
            if (visibleRecipes.isEmpty()) {
                item {
                    Text(
                        if (favoritesOnly) "В избранном пока нет рецептов." else "Рецептов пока нет. Создайте первый.",
                        color = colors.muted,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                items(visibleRecipes, key = { it.id }) { item ->
                    RecipeListCard(
                        colors = colors,
                        recipe = item,
                        repository = repository,
                        onOpen = { selectedRecipeId = item.id },
                        onError = { createMessage = it },
                    )
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun RecipeListCard(
    colors: DiaryColors,
    recipe: RecipeEntity,
    repository: RecipeRepository,
    onOpen: () -> Unit,
    onError: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, top = 14.dp, end = 8.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Restaurant, contentDescription = null, tint = colors.primary, modifier = Modifier.size(25.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(recipe.name, color = colors.text, fontWeight = FontWeight.SemiBold)
                Text(
                    "${recipe.servings.recipeNumber()} порц." +
                        (recipe.cookedWeightGrams?.let { " · ${it.recipeNumber()} г готового блюда" } ?: ""),
                    color = colors.muted,
                    fontSize = 12.sp,
                )
                recipe.description.takeIf(String::isNotBlank)?.let {
                    Text(it, color = colors.muted, fontSize = 12.sp, maxLines = 2)
                }
            }
            IconButton(onClick = {
                scope.launch {
                    try {
                        repository.setFavorite(recipe.id, !recipe.isFavorite)
                    } catch (error: SQLiteException) {
                        onError("Не удалось изменить избранное: ${error.message ?: "ошибка базы данных"}")
                    } catch (_: IllegalStateException) {
                        onError("Рецепт больше не найден.")
                    }
                }
            }) {
                Icon(
                    if (recipe.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = if (recipe.isFavorite) "Убрать из избранного" else "В избранное",
                    tint = colors.primary,
                )
            }
        }
    }
}

@Composable
private fun RecipeEditor(
    colors: DiaryColors,
    recipe: RecipeEntity,
    ingredients: List<RecipeIngredientEntity>,
    repository: RecipeRepository,
    productRepository: ProductCatalogRepository,
    targetDate: LocalDate,
    defaultMeal: String,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by rememberSaveable(recipe.id) { mutableStateOf(recipe.name) }
    var description by rememberSaveable(recipe.id) { mutableStateOf(recipe.description) }
    var servingsText by rememberSaveable(recipe.id) { mutableStateOf(recipe.servings.recipeNumber()) }
    var cookedWeightText by rememberSaveable(recipe.id) {
        mutableStateOf(recipe.cookedWeightGrams?.recipeNumber().orEmpty())
    }
    var message by rememberSaveable(recipe.id) { mutableStateOf<String?>(null) }
    var showIngredientDialog by rememberSaveable(recipe.id) { mutableStateOf(false) }
    var editingIngredientId by rememberSaveable(recipe.id) { mutableStateOf<Long?>(null) }
    var showAddDiary by rememberSaveable(recipe.id) { mutableStateOf(false) }
    var showDeleteConfirmation by rememberSaveable(recipe.id) { mutableStateOf(false) }
    val draftServings = servingsText.recipePositiveNumber()
    val draftCookedWeight = if (cookedWeightText.isBlank()) null else cookedWeightText.recipePositiveNumber()
    val draftIsValid = name.isNotBlank() && draftServings != null &&
        (cookedWeightText.isBlank() || draftCookedWeight != null)
    val draftRecipe = recipe.copy(
        name = name.trim().ifBlank { recipe.name },
        description = description,
        servings = draftServings ?: recipe.servings,
        cookedWeightGrams = draftCookedWeight,
    )
    val nutrition = remember(draftRecipe, ingredients) { RecipeCalculator.calculate(draftRecipe, ingredients) }
    val editingIngredient = ingredients.firstOrNull { it.id == editingIngredientId }

    fun saveAndClose() {
        scope.launch {
            try {
                val servings = servingsText.recipePositiveNumber()
                    ?: throw IllegalArgumentException("Введите корректное количество порций.")
                val cookedWeight = if (cookedWeightText.isBlank()) null else {
                    cookedWeightText.recipePositiveNumber()
                        ?: throw IllegalArgumentException("Введите корректную массу готового блюда.")
                }
                repository.updateRecipe(
                    recipe.copy(
                        name = name.trim(),
                        description = description,
                        servings = servings,
                        cookedWeightGrams = cookedWeight,
                    ),
                )
                onBack()
            } catch (error: SQLiteException) {
                message = "Не удалось сохранить рецепт: ${error.message ?: "ошибка базы данных"}"
            } catch (error: IllegalArgumentException) {
                message = error.message
            } catch (_: IllegalStateException) {
                message = "Рецепт больше не найден."
            }
        }
    }
    BackHandler(onBack = ::saveAndClose)

    LaunchedEffect(recipe.id, name, description, servingsText, cookedWeightText) {
        val servings = servingsText.recipePositiveNumber() ?: return@LaunchedEffect
        val cookedWeight = if (cookedWeightText.isBlank()) {
            null
        } else {
            cookedWeightText.recipePositiveNumber() ?: return@LaunchedEffect
        }
        if (name.isBlank()) return@LaunchedEffect
        delay(300)
        try {
            repository.updateRecipe(
                recipe.copy(
                    name = name.trim(),
                    description = description,
                    servings = servings,
                    cookedWeightGrams = cookedWeight,
                ),
            )
        } catch (error: SQLiteException) {
            message = "Не удалось сохранить рецепт: ${error.message ?: "ошибка базы данных"}"
        } catch (error: IllegalArgumentException) {
            message = error.message
        } catch (_: IllegalStateException) {
            message = "Рецепт больше не найден."
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Column {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = ::saveAndClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "К списку рецептов", tint = colors.primary)
                    }
                    Text("Рецепт", color = colors.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { showDeleteConfirmation = true }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Удалить рецепт", tint = colors.muted)
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; message = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Название") },
                    singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it; message = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Описание") },
                    minLines = 2,
                    maxLines = 4,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = servingsText,
                    onValueChange = { servingsText = it; message = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Порций в рецепте") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = cookedWeightText,
                    onValueChange = { cookedWeightText = it; message = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Масса готового блюда, г (необязательно)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                if (name.isBlank()) Text("Укажите название рецепта.", color = colors.primary, fontSize = 12.sp)
                if (draftServings == null) {
                    Text("Количество порций должно быть больше нуля.", color = colors.primary, fontSize = 12.sp)
                }
                if (cookedWeightText.isNotBlank() && draftCookedWeight == null) {
                    Text("Масса готового блюда должна быть больше нуля.", color = colors.primary, fontSize = 12.sp)
                }
                message?.let {
                    Text(it, color = colors.primary, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
        item {
            RecipeNutritionCard(colors, nutrition)
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Ингредиенты", color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { editingIngredientId = null; showIngredientDialog = true }) {
                    Icon(Icons.Filled.Add, contentDescription = null, tint = colors.primary)
                    Text("Добавить продукт")
                }
            }
        }
        if (ingredients.isEmpty()) {
            item {
                Text("Выберите продукты из локального каталога.", color = colors.muted, fontSize = 13.sp)
            }
        } else {
            items(ingredients, key = { it.id }) { ingredient ->
                IngredientCard(
                    colors = colors,
                    ingredient = ingredient,
                    onEdit = { editingIngredientId = ingredient.id; showIngredientDialog = true },
                    onDelete = {
                        scope.launch {
                            try {
                                repository.deleteIngredient(ingredient.id)
                            } catch (error: SQLiteException) {
                                message = "Не удалось удалить ингредиент: ${error.message ?: "ошибка базы данных"}"
                            }
                        }
                    },
                )
            }
        }
        item {
            Button(
                onClick = { showAddDiary = true },
                modifier = Modifier.fillMaxWidth(),
                enabled = ingredients.isNotEmpty() && draftIsValid,
            ) {
                Text("Добавить в дневник")
            }
            TextButton(
                onClick = ::saveAndClose,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.Edit, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Сохранить и закрыть")
            }
            Spacer(Modifier.height(12.dp))
        }
    }

    if (showIngredientDialog) {
        IngredientPickerDialog(
            colors = colors,
            productRepository = productRepository,
            ingredient = editingIngredient,
            externalMessage = message,
            onDismiss = { showIngredientDialog = false; editingIngredientId = null },
            onSave = { productId, quantity, unit, equivalent, density ->
                scope.launch {
                    message = null
                    try {
                        if (editingIngredient != null) {
                            repository.updateIngredient(
                                editingIngredient.id,
                                quantity,
                                unit,
                                equivalent,
                                density,
                            )
                        } else {
                            repository.addIngredient(
                                recipeId = recipe.id,
                                productId = productId,
                                quantity = quantity,
                                unit = unit,
                                explicitEquivalent = equivalent,
                                densityGramsPerMl = density,
                            )
                        }
                        showIngredientDialog = false
                        editingIngredientId = null
                        message = null
                    } catch (error: SQLiteException) {
                        message = "Не удалось сохранить ингредиент: ${error.message ?: "ошибка базы данных"}"
                    } catch (error: IllegalArgumentException) {
                        message = error.message
                    } catch (_: IllegalStateException) {
                        message = "Рецепт или продукт больше не найден."
                    }
                }
            },
        )
    }

    if (showAddDiary) {
        AddRecipeToDiaryDialog(
            colors = colors,
            recipe = draftRecipe,
            nutrition = nutrition,
            ingredientsEmpty = ingredients.isEmpty(),
            targetDate = targetDate,
            defaultMeal = defaultMeal,
            errorMessage = message,
            onDismiss = { showAddDiary = false },
            onAdd = { date, meal, portions, eatenWeight ->
                scope.launch {
                    message = null
                    try {
                        repository.updateRecipe(draftRecipe)
                        repository.addToDiary(
                            recipeId = recipe.id,
                            date = date,
                            meal = meal,
                            portions = portions,
                            eatenWeightGrams = eatenWeight,
                        )
                        showAddDiary = false
                        message = "Рецепт добавлен в дневник."
                    } catch (error: SQLiteException) {
                        message = "Не удалось добавить рецепт: ${error.message ?: "ошибка базы данных"}"
                    } catch (error: IllegalArgumentException) {
                        message = error.message
                    } catch (_: IllegalStateException) {
                        message = "Рецепт больше не найден."
                    }
                }
            },
        )
    }

    if (showDeleteConfirmation) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmation = false },
            title = { Text("Удалить рецепт?") },
            text = { Text("«${recipe.name}» и его ингредиенты будут удалены. Записи в дневнике останутся без изменений.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            try {
                                repository.deleteRecipe(recipe.id)
                                showDeleteConfirmation = false
                                onBack()
                            } catch (error: SQLiteException) {
                                message = "Не удалось удалить рецепт: ${error.message ?: "ошибка базы данных"}"
                            }
                        }
                    },
                ) { Text("Удалить", color = colors.primary) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmation = false }) { Text("Отмена") }
            },
        )
    }
}

@Composable
private fun RecipeNutritionCard(colors: DiaryColors, nutrition: RecipeNutrition) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = colors.softPink),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Весь рецепт", color = colors.text, fontWeight = FontWeight.SemiBold)
            NutritionRow(colors, nutrition.total, compact = false)
            HorizontalDivider(color = colors.line)
            Text("На 1 порцию", color = colors.text, fontWeight = FontWeight.SemiBold)
            NutritionRow(colors, nutrition.perServing, compact = false)
            if (nutrition.cookedWeightGrams == null) {
                Text(
                    "Для расчёта по съеденному весу укажите массу готового блюда.",
                    color = colors.muted,
                    fontSize = 12.sp,
                )
            } else {
                Text(
                    "Готовый вес: ${nutrition.cookedWeightGrams.recipeNumber()} г",
                    color = colors.muted,
                    fontSize = 12.sp,
                )
            }
        }
    }
}

@Composable
private fun NutritionRow(colors: DiaryColors, nutrition: DailyNutrition, compact: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "Ккал ${nutrition.calories.recipeLabel("ккал")} · Б ${nutrition.protein.recipeLabel("г")} · " +
                "Ж ${nutrition.fat.recipeLabel("г")} · У ${nutrition.carbs.recipeLabel("г")}",
            color = colors.text,
            fontSize = if (compact) 12.sp else 13.sp,
        )
        val extras = listOf(
            "клетчатка" to nutrition.fiber,
            "сахар" to nutrition.sugar,
            "соль" to nutrition.salt,
            "насыщенные жиры" to nutrition.saturatedFat,
        ).filter { it.second.knownAmount != null || !it.second.isComplete }
        if (extras.isNotEmpty()) {
            Text(
                extras.joinToString(" · ") { (name, value) -> "$name ${value.recipeLabel("г")}" },
                color = colors.muted,
                fontSize = 11.sp,
            )
        }
        if (listOf(nutrition.calories, nutrition.protein, nutrition.fat, nutrition.carbs).any { !it.isComplete }) {
            Text("Пищевая ценность неполная: часть данных о продуктах неизвестна.", color = colors.muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun IngredientCard(
    colors: DiaryColors,
    ingredient: RecipeIngredientEntity,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val facts = NutritionCalculator.calculate(
        ingredient.nutritionFactsPer100(),
        NutritionCalculator.baseQuantity(ingredient.quantity, ingredient.unitEquivalent),
    )
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, top = 10.dp, end = 4.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(ingredient.productName, color = colors.text, fontWeight = FontWeight.Medium)
                ingredient.productBrand?.let { Text(it, color = colors.muted, fontSize = 11.sp) }
                Text(
                    "${ingredient.quantity.recipeNumber()} ${ingredient.unit} · " +
                        "${facts.calories?.recipeNumber() ?: "—"} ккал · " +
                        "Б ${facts.protein?.recipeNumber() ?: "—"} г · " +
                        "Ж ${facts.fat?.recipeNumber() ?: "—"} г · " +
                        "У ${facts.carbs?.recipeNumber() ?: "—"} г",
                    color = colors.muted,
                    fontSize = 11.sp,
                )
            }
            IconButton(onClick = onEdit) {
                Icon(Icons.Filled.Edit, contentDescription = "Изменить количество", tint = colors.primary)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "Удалить ингредиент", tint = colors.muted)
            }
        }
    }
}

@Composable
private fun IngredientPickerDialog(
    colors: DiaryColors,
    productRepository: ProductCatalogRepository,
    ingredient: RecipeIngredientEntity?,
    externalMessage: String?,
    onDismiss: () -> Unit,
    onSave: (Long, Double, String, Double?, Double?) -> Unit,
) {
    var searchText by rememberSaveable(ingredient?.id) { mutableStateOf("") }
    var selectedProduct by remember(ingredient?.id) { mutableStateOf<ProductEntity?>(null) }
    var selectedProductId by rememberSaveable(ingredient?.id) { mutableStateOf(ingredient?.productId) }
    var loadingProduct by remember { mutableStateOf(false) }
    var error by rememberSaveable(ingredient?.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(selectedProductId) {
        if (selectedProduct == null && selectedProductId != null) {
            loadingProduct = true
            try {
                selectedProduct = productRepository.getProduct(selectedProductId!!)
                if (selectedProduct == null) error = "Продукт больше не найден в каталоге."
            } catch (failure: SQLiteException) {
                error = "Не удалось загрузить продукт: ${failure.message ?: "ошибка базы данных"}"
            }
            loadingProduct = false
        }
    }
    val productFlow = remember(productRepository, searchText) { productRepository.observeProducts(searchText) }
    val products by productFlow.collectAsState(initial = emptyList())
    val currentProduct = selectedProduct ?: products.firstOrNull { it.id == selectedProductId }

    var quantityText by rememberSaveable(ingredient?.id, currentProduct?.id) {
        mutableStateOf(ingredient?.quantity?.recipeNumber() ?: "100")
    }
    val standardUnits = setOf("г", "кг", "мл", "л", NutritionCalculator.PORTION_UNIT, NutritionCalculator.PIECE_UNIT)
    val originalUnit = ingredient?.unit ?: currentProduct?.unit ?: "г"
    var unitType by rememberSaveable(ingredient?.id, currentProduct?.id) {
        mutableStateOf(if (originalUnit in standardUnits) originalUnit else NutritionCalculator.CUSTOM_UNIT)
    }
    var customUnitName by rememberSaveable(ingredient?.id, currentProduct?.id) {
        mutableStateOf(if (originalUnit in standardUnits) "мера" else originalUnit)
    }
    var equivalentText by rememberSaveable(ingredient?.id, currentProduct?.id) {
        mutableStateOf(
            ingredient?.takeIf { it.unit !in setOf("г", "кг", "мл", "л") }
                ?.unitEquivalent?.recipeNumber().orEmpty(),
        )
    }
    var densityText by rememberSaveable(ingredient?.id, currentProduct?.id) {
        mutableStateOf(ingredient?.densityGramsPerMl?.recipeNumber().orEmpty())
    }
    var unitMenuOpen by remember { mutableStateOf(false) }
    val unitOptions = listOf("г", "кг", "мл", "л", NutritionCalculator.PORTION_UNIT, NutritionCalculator.PIECE_UNIT, NutritionCalculator.CUSTOM_UNIT)

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text(if (ingredient == null) "Добавить продукт" else "Количество ингредиента") },
        text = {
            Column(
                Modifier.fillMaxWidth(0.94f).heightIn(max = 570.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (ingredient == null && currentProduct == null) {
                    OutlinedTextField(
                        value = searchText,
                        onValueChange = { searchText = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Поиск в каталоге") },
                        singleLine = true,
                    )
                    if (products.isEmpty()) {
                        Text("В каталоге нет совпадений. Сначала добавьте продукт в каталог.", color = colors.muted, fontSize = 12.sp)
                    }
                    products.take(12).forEach { product ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                selectedProduct = product
                                selectedProductId = product.id
                            }.padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(product.name, color = colors.text, fontSize = 13.sp)
                                Text(product.brand ?: "Пищевая ценность на 100 ${product.unit}", color = colors.muted, fontSize = 11.sp)
                            }
                            if (product.id == selectedProductId) {
                                Text("Выбрано", color = colors.primary, fontSize = 11.sp)
                            }
                        }
                        HorizontalDivider(color = colors.line)
                    }
                } else if (currentProduct != null) {
                    Text(
                        "${currentProduct.name}${currentProduct.brand?.let { " · $it" } ?: ""}",
                        color = colors.text,
                        fontWeight = FontWeight.SemiBold,
                    )
                    OutlinedTextField(
                        value = quantityText,
                        onValueChange = { quantityText = it; error = null },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Количество") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Единица", color = colors.muted, fontSize = 12.sp)
                        Spacer(Modifier.width(12.dp))
                        TextButton(onClick = { unitMenuOpen = true }) {
                            Text(if (unitType == NutritionCalculator.CUSTOM_UNIT) customUnitName else unitType, color = colors.primary)
                        }
                        DropdownMenu(expanded = unitMenuOpen, onDismissRequest = { unitMenuOpen = false }) {
                            unitOptions.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option) },
                                    onClick = {
                                        unitType = option
                                        if (option in setOf("г", "кг", "мл", "л")) equivalentText = ""
                                        unitMenuOpen = false
                                    },
                                )
                            }
                        }
                    }
                    if (unitType == NutritionCalculator.CUSTOM_UNIT) {
                        OutlinedTextField(
                            value = customUnitName,
                            onValueChange = { customUnitName = it; error = null },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Название своей единицы") },
                            singleLine = true,
                        )
                    }
                    if (unitType !in setOf("г", "кг", "мл", "л")) {
                        OutlinedTextField(
                            value = equivalentText,
                            onValueChange = { equivalentText = it; error = null },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Эквивалент одной единицы, ${currentProduct.unit}") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        )
                    }
                    OutlinedTextField(
                        value = densityText,
                        onValueChange = { densityText = it; error = null },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Плотность, г/мл (необязательно)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    Text(
                        "Нутриенты берутся из снимка продукта. Для порций и штук задайте их вес; перевод мл↔г требует плотности.",
                        color = colors.muted,
                        fontSize = 11.sp,
                    )
                } else if (loadingProduct) {
                    Text("Загружаем продукт…", color = colors.muted)
                } else {
                    Text("Продукт больше не найден в каталоге.", color = colors.muted)
                }
                (error ?: externalMessage)?.let { Text(it, color = colors.primary, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = currentProduct != null,
                onClick = {
                    val product = currentProduct ?: return@TextButton
                    val quantity = quantityText.recipePositiveNumber()
                    val equivalent = equivalentText.takeIf { unitType !in setOf("г", "кг", "мл", "л") }
                        ?.recipePositiveNumber()
                    val density = densityText.takeIf(String::isNotBlank)?.recipePositiveNumber()
                    if (quantity == null) {
                        error = "Введите количество больше нуля."
                    } else if (unitType !in setOf("г", "кг", "мл", "л") && equivalent == null) {
                        error = "Укажите эквивалент этой единицы."
                    } else if (densityText.isNotBlank() && density == null) {
                        error = "Введите корректную плотность."
                    } else if (unitType == NutritionCalculator.CUSTOM_UNIT && customUnitName.isBlank()) {
                        error = "Укажите название пользовательской единицы."
                    } else {
                        val unit = if (unitType == NutritionCalculator.CUSTOM_UNIT) customUnitName.trim() else unitType
                        onSave(product.id, quantity, unit, equivalent, density)
                    }
                },
            ) { Text(if (ingredient == null) "Добавить" else "Сохранить", color = colors.primary) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@Composable
private fun AddRecipeToDiaryDialog(
    colors: DiaryColors,
    recipe: RecipeEntity,
    nutrition: RecipeNutrition,
    ingredientsEmpty: Boolean,
    targetDate: LocalDate,
    defaultMeal: String,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onAdd: (LocalDate, String, Double?, Double?) -> Unit,
) {
    var dateText by rememberSaveable(recipe.id) { mutableStateOf(targetDate.toString()) }
    var meal by rememberSaveable(recipe.id) { mutableStateOf(defaultMeal) }
    var quantityText by rememberSaveable(recipe.id) { mutableStateOf("1") }
    var mode by rememberSaveable(recipe.id) {
        mutableStateOf(if (nutrition.cookedWeightGrams == null) "порции" else "порции")
    }
    var mealMenuOpen by remember { mutableStateOf(false) }
    var modeMenuOpen by remember { mutableStateOf(false) }
    val amount = quantityText.recipePositiveNumber()
    val date = try {
        LocalDate.parse(dateText)
    } catch (_: DateTimeParseException) {
        null
    }
    val preview = amount?.let {
        if (mode == "по весу" && nutrition.cookedWeightGrams != null) {
            RecipeCalculator.forCookedWeight(nutrition, it)
        } else if (mode == "порции") {
            RecipeCalculator.forPortions(nutrition, it)
        } else {
            null
        }
    }
    val mealOptions = listOf("Завтрак", "Обед", "Ужин", "Перекус")
    val modeOptions = if (nutrition.cookedWeightGrams == null) listOf("порции") else listOf("порции", "по весу")

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text("Добавить рецепт в дневник") },
        text = {
            Column(
                Modifier.fillMaxWidth(0.94f).heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(recipe.name, color = colors.text, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = dateText,
                    onValueChange = { dateText = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Дата (ГГГГ-ММ-ДД)") },
                    singleLine = true,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Приём пищи", color = colors.muted, fontSize = 12.sp)
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { mealMenuOpen = true }) { Text(meal, color = colors.primary) }
                    DropdownMenu(expanded = mealMenuOpen, onDismissRequest = { mealMenuOpen = false }) {
                        mealOptions.forEach { option ->
                            DropdownMenuItem(text = { Text(option) }, onClick = { meal = option; mealMenuOpen = false })
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Количество", color = colors.muted, fontSize = 12.sp)
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { modeMenuOpen = true }) { Text(mode, color = colors.primary) }
                    DropdownMenu(expanded = modeMenuOpen, onDismissRequest = { modeMenuOpen = false }) {
                        modeOptions.forEach { option ->
                            DropdownMenuItem(text = { Text(option) }, onClick = { mode = option; modeMenuOpen = false })
                        }
                    }
                }
                OutlinedTextField(
                    value = quantityText,
                    onValueChange = { quantityText = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (mode == "по весу") "Съеденный вес, г" else "Количество порций") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                if (mode == "по весу") {
                    Text(
                        "Вес приготовленного блюда: ${nutrition.cookedWeightGrams?.recipeNumber()} г",
                        color = colors.muted,
                        fontSize = 12.sp,
                    )
                }
                preview?.let { NutritionRow(colors, it, compact = false) }
                if (ingredientsEmpty) {
                    Text("Сначала добавьте ингредиенты в рецепт.", color = colors.muted, fontSize = 12.sp)
                }
                if (date == null) {
                    Text("Введите дату в формате ГГГГ-ММ-ДД.", color = colors.primary, fontSize = 12.sp)
                }
                if (quantityText.isNotBlank() && amount == null) {
                    Text("Введите количество больше нуля.", color = colors.primary, fontSize = 12.sp)
                }
                errorMessage?.let { Text(it, color = colors.primary, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !ingredientsEmpty && amount != null && date != null && preview != null,
                onClick = {
                    val validDate = date ?: return@TextButton
                    val validAmount = amount ?: return@TextButton
                    if (mode == "по весу") onAdd(validDate, meal, null, validAmount)
                    else onAdd(validDate, meal, validAmount, null)
                },
            ) { Text("Добавить", color = colors.primary) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

private fun ru.diary.pitaniya.data.NutrientTotal.recipeLabel(unit: String): String {
    val amount = knownAmount ?: return "—"
    val prefix = if (isComplete) "" else "≥ "
    return "$prefix${amount.recipeNumber()} $unit"
}

private fun Double.recipeNumber(): String =
    String.format(Locale("ru"), "%.2f", this).trimEnd('0').trimEnd(',', '.')

private fun String.recipePositiveNumber(): Double? =
    trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
