package com.cronoplan.app.ui.components

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cronoplan.app.data.model.ActivityCategory
import com.cronoplan.app.data.model.ActivityEntity
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityEditorSheet(
    initialActivity: ActivityEntity?,
    defaultDate: LocalDate? = null,
    onDismiss: () -> Unit,
    onSave: (ActivityEntity) -> Unit,
    onDelete: ((ActivityEntity) -> Unit)? = null
) {
    val context = LocalContext.current
    val zone = remember { ZoneId.systemDefault() }
    val formatter = remember { DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm") }

    val defaultStart = remember(initialActivity, defaultDate) {
        when {
            initialActivity != null -> initialActivity.startTimeMillis
            defaultDate != null -> defaultDate.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
            else -> System.currentTimeMillis()
        }
    }
    val defaultEnd = remember(initialActivity, defaultDate) {
        when {
            initialActivity != null -> initialActivity.endTimeMillis
            defaultDate != null -> defaultDate.atTime(11, 0).atZone(zone).toInstant().toEpochMilli()
            else -> System.currentTimeMillis() + (2L * 60L * 60L * 1000L)
        }
    }

    var title by remember { mutableStateOf(initialActivity?.title.orEmpty()) }
    var description by remember { mutableStateOf(initialActivity?.description.orEmpty()) }
    var category by remember {
        mutableStateOf(initialActivity?.categoryEnum() ?: ActivityCategory.ENTREGA)
    }
    var startMillis by remember { mutableLongStateOf(defaultStart) }
    var endMillis by remember { mutableLongStateOf(defaultEnd) }
    var pinToWidget by remember { mutableStateOf(initialActivity?.isPinnedToWidget ?: false) }

    fun openDateTimePicker(currentMillis: Long, onPicked: (Long) -> Unit) {
        val dt = Instant.ofEpochMilli(currentMillis).atZone(zone).toLocalDateTime()
        DatePickerDialog(
            context,
            { _, year, month, day ->
                TimePickerDialog(
                    context,
                    { _, hour, minute ->
                        val picked = LocalDateTime.of(year, month + 1, day, hour, minute)
                            .atZone(zone).toInstant().toEpochMilli()
                        onPicked(picked)
                    },
                    dt.hour,
                    dt.minute,
                    true
                ).show()
            },
            dt.year,
            dt.monthValue - 1,
            dt.dayOfMonth
        ).show()
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (initialActivity == null) "Nueva Actividad" else "Editar Actividad",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Título de la actividad o entrega") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("Notas / detalles (opcional)") },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                text = "Categoría",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ActivityCategory.entries) { item ->
                    FilterChip(
                        selected = category == item,
                        onClick = { category = item },
                        label = { Text(item.label) }
                    )
                }
            }

            Text(
                text = "Atajos rápidos de tiempo límite",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "+25 min" to 25L * 60_000L,
                    "+1 h" to 60L * 60_000L,
                    "+3 h" to 3L * 60L * 60_000L,
                    "+1 día" to 24L * 60L * 60_000L
                ).forEach { (label, delta) ->
                    OutlinedButton(
                        onClick = {
                            val now = System.currentTimeMillis()
                            startMillis = now
                            endMillis = now + delta
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(label, maxLines = 1)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        openDateTimePicker(startMillis) { picked ->
                            startMillis = picked
                            if (endMillis <= picked) endMillis = picked + 3_600_000L
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Inicio", style = MaterialTheme.typography.labelSmall)
                        Text(
                            text = Instant.ofEpochMilli(startMillis).atZone(zone).format(formatter),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                OutlinedButton(
                    onClick = {
                        openDateTimePicker(endMillis) { picked ->
                            endMillis = picked.coerceAtLeast(startMillis + 60_000L)
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Fecha Límite", style = MaterialTheme.typography.labelSmall)
                        Text(
                            text = Instant.ofEpochMilli(endMillis).atZone(zone).format(formatter),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Fijar en el widget", fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "Priorizar esta cuenta regresiva en tu pantalla de inicio",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(checked = pinToWidget, onCheckedChange = { pinToWidget = it })
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (initialActivity != null && onDelete != null) {
                    TextButton(
                        onClick = {
                            onDelete(initialActivity)
                            onDismiss()
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("Eliminar")
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) {
                    Text("Cancelar")
                }
                Button(
                    onClick = {
                        val trimmed = title.trim()
                        if (trimmed.isNotEmpty()) {
                            val entity = (initialActivity ?: ActivityEntity(
                                title = trimmed,
                                startTimeMillis = startMillis,
                                endTimeMillis = endMillis
                            )).copy(
                                title = trimmed,
                                description = description.trim(),
                                category = category.name,
                                startTimeMillis = startMillis,
                                endTimeMillis = endMillis.coerceAtLeast(startMillis + 60_000L),
                                isPinnedToWidget = pinToWidget
                            )
                            onSave(entity)
                            onDismiss()
                        }
                    },
                    enabled = title.isNotBlank()
                ) {
                    Text("Guardar")
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}
