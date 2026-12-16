package ru.diary.pitaniya

import android.database.sqlite.SQLiteException
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ru.diary.pitaniya.data.BodyMeasurement
import ru.diary.pitaniya.data.BodyMetricsRepository
import ru.diary.pitaniya.data.BodyTrackingStatistics
import ru.diary.pitaniya.data.DuplicateTrackingEntryException
import ru.diary.pitaniya.data.TrackingPeriod
import ru.diary.pitaniya.data.TrackingSummary
import ru.diary.pitaniya.data.WeightEntry
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

@Composable
internal fun BodyTrackingScreen(
    colors: DiaryColors,
    weights: List<WeightEntry>,
    measurements: List<BodyMeasurement>,
    repository: BodyMetricsRepository,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val scope = rememberCoroutineScope()
    var section by rememberSaveable { mutableStateOf("weight") }
    var periodName by rememberSaveable { mutableStateOf(TrackingPeriod.DAYS_90.name) }
    val period = TrackingPeriod.values().firstOrNull { it.name == periodName }
        ?: TrackingPeriod.DAYS_90
    val today = LocalDate.now()
    val dateFormatter = remember { DateTimeFormatter.ofPattern("d MMM yyyy", Locale("ru")) }
    val visibleWeights = BodyTrackingStatistics.weightsInPeriod(weights, period, today)
    val visibleMeasurements = BodyTrackingStatistics.measurementsInPeriod(measurements, period, today)

    var showWeightEditor by rememberSaveable { mutableStateOf(false) }
    var editingWeightId by rememberSaveable { mutableStateOf<Long?>(null) }
    var weightDate by rememberSaveable { mutableStateOf(today.toString()) }
    var weightValue by rememberSaveable { mutableStateOf("") }
    var showMeasurementEditor by rememberSaveable { mutableStateOf(false) }
    var editingMeasurementId by rememberSaveable { mutableStateOf<Long?>(null) }
    var measurementDate by rememberSaveable { mutableStateOf(today.toString()) }
    var measurementName by rememberSaveable { mutableStateOf("Талия") }
    var measurementValue by rememberSaveable { mutableStateOf("") }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteWeightId by rememberSaveable { mutableStateOf<Long?>(null) }
    var deleteMeasurementId by rememberSaveable { mutableStateOf<Long?>(null) }

    fun openWeightEditor(entry: WeightEntry?) {
        editingWeightId = entry?.id
        weightDate = entry?.date ?: today.toString()
        weightValue = entry?.weightKg?.let(::trackingNumber) ?: ""
        message = null
        showWeightEditor = true
    }

    fun openMeasurementEditor(entry: BodyMeasurement?) {
        editingMeasurementId = entry?.id
        measurementDate = entry?.date ?: today.toString()
        measurementName = entry?.parameterName ?: "Талия"
        measurementValue = entry?.valueCm?.let(::trackingNumber) ?: ""
        message = null
        showMeasurementEditor = true
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад", tint = colors.text)
            }
            Column(Modifier.weight(1f)) {
                Text("Вес и замеры", color = colors.text, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text("История хранится на этом устройстве", color = colors.muted, fontSize = 12.sp)
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TrackingSectionButton("Вес", section == "weight", colors, Modifier.weight(1f)) {
                section = "weight"
                message = null
            }
            TrackingSectionButton("Замеры", section == "measurements", colors, Modifier.weight(1f)) {
                section = "measurements"
                message = null
            }
        }

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                var periodMenuOpen by remember { mutableStateOf(false) }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (section == "weight") "Динамика веса" else "Динамика замеров",
                        color = colors.text,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Box {
                        TextButton(onClick = { periodMenuOpen = true }) {
                            Text(period.label, color = colors.primary)
                        }
                        DropdownMenu(
                            expanded = periodMenuOpen,
                            onDismissRequest = { periodMenuOpen = false },
                        ) {
                            TrackingPeriod.values().forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option.label) },
                                    onClick = {
                                        periodName = option.name
                                        periodMenuOpen = false
                                    },
                                )
                            }
                        }
                    }
                }
            }

            if (section == "weight") {
                item {
                    TrackingChartCard(
                        title = "Вес",
                        unit = "кг",
                        dates = visibleWeights.map { LocalDate.parse(it.date) },
                        values = visibleWeights.map { it.weightKg },
                        summary = BodyTrackingStatistics.weightSummary(visibleWeights),
                        colors = colors,
                    )
                }
                item {
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { openWeightEditor(null) },
                    ) {
                        Text("Добавить вес")
                    }
                }
                if (visibleWeights.isEmpty()) {
                    item { EmptyTrackingState("За выбранный период записей веса нет.", colors) }
                } else {
                    items(visibleWeights.asReversed(), key = { "weight-${it.id}" }) { entry ->
                        TrackingEntryCard(
                            title = "${trackingNumber(entry.weightKg)} кг",
                            subtitle = LocalDate.parse(entry.date).format(dateFormatter),
                            colors = colors,
                            onEdit = { openWeightEditor(entry) },
                            onDelete = { deleteWeightId = entry.id },
                        )
                    }
                }
            } else {
                item {
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { openMeasurementEditor(null) },
                    ) {
                        Text("Добавить замер")
                    }
                }
                if (visibleMeasurements.isEmpty()) {
                    item { EmptyTrackingState("За выбранный период замеров нет.", colors) }
                } else {
                    val groups = visibleMeasurements.groupBy { it.parameterKey }
                    items(groups.entries.toList(), key = { it.key }) { (parameterKey, entries) ->
                        val sorted = entries.sortedBy { it.date }
                        val summary = BodyTrackingStatistics.measurementSummary(sorted, sorted.first().parameterName)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            TrackingChartCard(
                                title = sorted.first().parameterName,
                                unit = "см",
                                dates = sorted.map { LocalDate.parse(it.date) },
                                values = sorted.map { it.valueCm },
                                summary = summary,
                                colors = colors,
                            )
                            sorted.asReversed().forEach { entry ->
                                TrackingEntryCard(
                                    title = "${entry.parameterName} · ${trackingNumber(entry.valueCm)} см",
                                    subtitle = LocalDate.parse(entry.date).format(dateFormatter),
                                    colors = colors,
                                    onEdit = { openMeasurementEditor(entry) },
                                    onDelete = { deleteMeasurementId = entry.id },
                                )
                            }
                        }
                    }
                }
            }

            if (message != null) {
                item {
                    Text(
                        text = message.orEmpty(),
                        color = colors.primary,
                        fontSize = 13.sp,
                    )
                }
            }
        }
    }

    if (showWeightEditor) {
        AlertDialog(
            onDismissRequest = { showWeightEditor = false },
            title = {
                Text(if (editingWeightId == null) "Добавить вес" else "Изменить вес", color = colors.text)
            },
            text = {
                Column(
                    Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = weightDate,
                        onValueChange = { weightDate = it; message = null },
                        label = { Text("Дата (ГГГГ-ММ-ДД)") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = weightValue,
                        onValueChange = { weightValue = it; message = null },
                        label = { Text("Вес, кг") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                    )
                    message?.let { Text(it, color = colors.primary, fontSize = 12.sp) }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val parsedDate = parseTrackingDate(weightDate)
                        val value = parseTrackingValue(weightValue)
                        if (parsedDate == null) {
                            message = "Введите дату в формате ГГГГ-ММ-ДД."
                        } else if (value == null || value <= 0) {
                            message = "Введите вес больше нуля."
                        } else {
                            scope.launch {
                                try {
                                    val id = editingWeightId
                                    if (id == null) repository.addWeight(parsedDate, value)
                                    else repository.updateWeight(id, parsedDate, value)
                                    showWeightEditor = false
                                    message = null
                                } catch (error: DuplicateTrackingEntryException) {
                                    message = error.message
                                } catch (error: IllegalArgumentException) {
                                    message = error.message ?: "Проверьте введённые данные."
                                } catch (error: SQLiteException) {
                                    message = "Не удалось сохранить вес: ${error.message ?: "ошибка базы данных"}"
                                }
                            }
                        }
                    },
                ) { Text("Сохранить") }
            },
            dismissButton = {
                TextButton(onClick = { showWeightEditor = false }) { Text("Отмена") }
            },
            containerColor = colors.surface,
        )
    }

    if (showMeasurementEditor) {
        AlertDialog(
            onDismissRequest = { showMeasurementEditor = false },
            title = {
                Text(if (editingMeasurementId == null) "Добавить замер" else "Изменить замер", color = colors.text)
            },
            text = {
                Column(
                    Modifier.heightIn(max = 390.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = measurementDate,
                        onValueChange = { measurementDate = it; message = null },
                        label = { Text("Дата (ГГГГ-ММ-ДД)") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = measurementName,
                        onValueChange = { measurementName = it; message = null },
                        label = { Text("Параметр") },
                        singleLine = true,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("Талия", "Бёдра", "Грудь").forEach { name ->
                            TextButton(onClick = { measurementName = name }) {
                                Text(name, color = colors.primary, fontSize = 12.sp)
                            }
                        }
                    }
                    OutlinedTextField(
                        value = measurementValue,
                        onValueChange = { measurementValue = it; message = null },
                        label = { Text("Значение, см") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                    )
                    message?.let { Text(it, color = colors.primary, fontSize = 12.sp) }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val parsedDate = parseTrackingDate(measurementDate)
                        val value = parseTrackingValue(measurementValue)
                        if (parsedDate == null) {
                            message = "Введите дату в формате ГГГГ-ММ-ДД."
                        } else if (value == null || value <= 0) {
                            message = "Введите значение больше нуля."
                        } else {
                            scope.launch {
                                try {
                                    val id = editingMeasurementId
                                    if (id == null) {
                                        repository.addMeasurement(parsedDate, measurementName, value)
                                    } else {
                                        repository.updateMeasurement(id, parsedDate, measurementName, value)
                                    }
                                    showMeasurementEditor = false
                                    message = null
                                } catch (error: DuplicateTrackingEntryException) {
                                    message = error.message
                                } catch (error: IllegalArgumentException) {
                                    message = error.message ?: "Проверьте введённые данные."
                                } catch (error: SQLiteException) {
                                    message = "Не удалось сохранить замер: ${error.message ?: "ошибка базы данных"}"
                                }
                            }
                        }
                    },
                ) { Text("Сохранить") }
            },
            dismissButton = {
                TextButton(onClick = { showMeasurementEditor = false }) { Text("Отмена") }
            },
            containerColor = colors.surface,
        )
    }

    deleteWeightId?.let { id ->
        AlertDialog(
            onDismissRequest = { deleteWeightId = null },
            title = { Text("Удалить запись веса?") },
            text = { Text("Это действие нельзя отменить.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            try {
                                repository.deleteWeight(id)
                                deleteWeightId = null
                            } catch (error: IllegalArgumentException) {
                                message = error.message
                                deleteWeightId = null
                            } catch (error: SQLiteException) {
                                message = "Не удалось удалить запись веса: ${error.message ?: "ошибка базы данных"}"
                                deleteWeightId = null
                            }
                        }
                    },
                ) { Text("Удалить") }
            },
            dismissButton = {
                TextButton(onClick = { deleteWeightId = null }) { Text("Отмена") }
            },
            containerColor = colors.surface,
        )
    }

    deleteMeasurementId?.let { id ->
        AlertDialog(
            onDismissRequest = { deleteMeasurementId = null },
            title = { Text("Удалить замер?") },
            text = { Text("Это действие нельзя отменить.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            try {
                                repository.deleteMeasurement(id)
                                deleteMeasurementId = null
                            } catch (error: IllegalArgumentException) {
                                message = error.message
                                deleteMeasurementId = null
                            } catch (error: SQLiteException) {
                                message = "Не удалось удалить замер: ${error.message ?: "ошибка базы данных"}"
                                deleteMeasurementId = null
                            }
                        }
                    },
                ) { Text("Удалить") }
            },
            dismissButton = {
                TextButton(onClick = { deleteMeasurementId = null }) { Text("Отмена") }
            },
            containerColor = colors.surface,
        )
    }
}

@Composable
private fun TrackingSectionButton(
    title: String,
    selected: Boolean,
    colors: DiaryColors,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    TextButton(
        modifier = modifier.clip(RoundedCornerShape(18.dp))
            .background(if (selected) colors.softPink else colors.surface),
        onClick = onClick,
    ) {
        Text(title, color = if (selected) colors.text else colors.muted)
    }
}

@Composable
private fun TrackingChartCard(
    title: String,
    unit: String,
    dates: List<LocalDate>,
    values: List<Double>,
    summary: TrackingSummary?,
    colors: DiaryColors,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, color = colors.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            if (values.isEmpty()) {
                Text("Нет данных за выбранный период.", color = colors.muted, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
            } else {
                TrackingLineChart(dates, values, colors)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(dates.first().format(DateTimeFormatter.ofPattern("dd.MM.yy")), color = colors.muted, fontSize = 10.sp)
                    Text(dates.last().format(DateTimeFormatter.ofPattern("dd.MM.yy")), color = colors.muted, fontSize = 10.sp)
                }
                summary?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Изменение: ${signedTrackingNumber(it.changeFromFirst)} $unit от первой записи · " +
                            "${it.changeFromPrevious?.let(::signedTrackingNumber) ?: "—"} $unit от предыдущей",
                        color = colors.muted,
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun TrackingLineChart(dates: List<LocalDate>, values: List<Double>, colors: DiaryColors) {
    Canvas(Modifier.fillMaxWidth().height(150.dp).padding(vertical = 8.dp)) {
        val inset = 8.dp.toPx()
        val width = (size.width - inset * 2).coerceAtLeast(1f)
        val height = (size.height - inset * 2).coerceAtLeast(1f)
        for (index in 0..3) {
            val y = inset + height * index / 3f
            drawLine(
                color = colors.line,
                start = androidx.compose.ui.geometry.Offset(inset, y),
                end = androidx.compose.ui.geometry.Offset(inset + width, y),
                strokeWidth = 1.dp.toPx(),
            )
        }
        if (values.isEmpty()) return@Canvas
        val minValue = values.minOrNull() ?: return@Canvas
        val maxValue = values.maxOrNull() ?: return@Canvas
        val valueRange = maxValue - minValue
        val padding = (valueRange * 0.1).takeIf { it > 0.0 } ?: 0.5
        val chartMin = minValue - padding
        val chartRange = valueRange + padding * 2
        val firstDay = dates.firstOrNull()?.toEpochDay() ?: return@Canvas
        val dayRange = ((dates.lastOrNull()?.toEpochDay() ?: firstDay) - firstDay).coerceAtLeast(1)
        val points = values.mapIndexed { index, value ->
            val x = if (values.size == 1) inset + width / 2 else {
                inset + width * ((dates[index].toEpochDay() - firstDay).toFloat() / dayRange)
            }
            val y = inset + height - height * ((value - chartMin) / chartRange).toFloat()
            androidx.compose.ui.geometry.Offset(x, y)
        }
        if (points.size > 1) {
            val path = Path().apply {
                moveTo(points.first().x, points.first().y)
                points.drop(1).forEach { lineTo(it.x, it.y) }
            }
            drawPath(
                path = path,
                color = colors.primary,
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
            )
        }
        points.forEach { point -> drawCircle(colors.primary, radius = 4.dp.toPx(), center = point) }
    }
}

@Composable
private fun TrackingEntryCard(
    title: String,
    subtitle: String,
    colors: DiaryColors,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, top = 7.dp, bottom = 7.dp, end = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, color = colors.text, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = colors.muted, fontSize = 12.sp)
            }
            IconButton(onClick = onEdit) {
                Icon(Icons.Filled.Edit, contentDescription = "Изменить", tint = colors.primary)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "Удалить", tint = colors.muted)
            }
        }
    }
}

@Composable
private fun EmptyTrackingState(message: String, colors: DiaryColors) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
    ) {
        Text(message, Modifier.padding(16.dp), color = colors.muted, fontSize = 13.sp)
    }
}

private fun parseTrackingDate(value: String): LocalDate? = try {
    LocalDate.parse(value.trim())
} catch (_: DateTimeParseException) {
    null
}

private fun parseTrackingValue(value: String): Double? =
    value.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

private fun trackingNumber(value: Double): String =
    String.format(Locale("ru"), "%.2f", value).trimEnd('0').trimEnd(',')

private fun signedTrackingNumber(value: Double): String =
    (if (value > 0) "+" else "") + trackingNumber(value)
