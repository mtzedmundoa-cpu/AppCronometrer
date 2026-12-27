package com.cronoplan.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cronoplan.app.data.model.ActivityEntity
import com.cronoplan.app.data.model.SyncStatus
import com.cronoplan.app.domain.UrgencyCalculator
import com.cronoplan.app.domain.UrgencyLevel
import com.cronoplan.app.ui.theme.urgencyPalette
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private enum class ActivityFilter(val label: String) {
    ALL("Todas"),
    URGENT("Urgentes"),
    TODAY("Hoy"),
    COMPLETED("Completadas")
}

@Composable
fun CountdownDashboardScreen(
    activities: List<ActivityEntity>,
    onEditActivity: (ActivityEntity) -> Unit,
    onToggleCompleted: (ActivityEntity) -> Unit,
    onPinToWidget: (ActivityEntity) -> Unit
) {
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var selectedFilter by remember { mutableStateOf(ActivityFilter.ALL) }

    // Reloj en vivo cada segundo para impacto psicológico inmediato
    LaunchedEffect(Unit) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    val activeActivities = remember(activities) {
        activities.filter { !it.isCompleted }.sortedWith(
            compareByDescending<ActivityEntity> { it.isPinnedToWidget }.thenBy { it.endTimeMillis }
        )
    }
    val heroActivity = activeActivities.firstOrNull()

    val today = remember { LocalDate.now() }
    val filteredActivities = remember(activities, selectedFilter, nowMillis) {
        when (selectedFilter) {
            ActivityFilter.ALL -> activities.filter { !it.isCompleted }
            ActivityFilter.URGENT -> activities.filter {
                !it.isCompleted && UrgencyCalculator.calculate(it, nowMillis).urgency in listOf(
                    UrgencyLevel.RED, UrgencyLevel.YELLOW, UrgencyLevel.OVERDUE
                )
            }
            ActivityFilter.TODAY -> activities.filter {
                val endDate = Instant.ofEpochMilli(it.endTimeMillis)
                    .atZone(ZoneId.systemDefault()).toLocalDate()
                !it.isCompleted && endDate == today
            }
            ActivityFilter.COMPLETED -> activities.filter { it.isCompleted }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "Cuenta Regresiva",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Visualiza tu tiempo restante y mantén el enfoque",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (heroActivity != null) {
            item(key = "hero_${heroActivity.id}") {
                HeroCountdownCard(
                    activity = heroActivity,
                    nowMillis = nowMillis,
                    onClick = { onEditActivity(heroActivity) },
                    onComplete = { onToggleCompleted(heroActivity) },
                    onTogglePin = { onPinToWidget(heroActivity) }
                )
            }
        } else {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Timer,
                            contentDescription = null,
                            modifier = Modifier.size(40.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "¡Todo al día!",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Pulsa el botón + para programar tu próxima actividad.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ActivityFilter.entries) { filter ->
                    FilterChip(
                        selected = selectedFilter == filter,
                        onClick = { selectedFilter = filter },
                        label = { Text(filter.label) }
                    )
                }
            }
        }

        if (filteredActivities.isEmpty()) {
            item {
                Text(
                    text = "No hay actividades en esta vista.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            }
        } else {
            items(filteredActivities, key = { it.id }) { activity ->
                ActivityCountdownRow(
                    activity = activity,
                    nowMillis = nowMillis,
                    onClick = { onEditActivity(activity) },
                    onToggleCompleted = { onToggleCompleted(activity) },
                    onPinToWidget = { onPinToWidget(activity) }
                )
            }
        }

        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
private fun HeroCountdownCard(
    activity: ActivityEntity,
    nowMillis: Long,
    onClick: () -> Unit,
    onComplete: () -> Unit,
    onTogglePin: () -> Unit
) {
    val snapshot = UrgencyCalculator.calculate(activity, nowMillis)
    val palette = urgencyPalette(snapshot.urgency)
    val animatedAccent by animateColorAsState(targetValue = palette.accent, label = "heroAccent")
    val animatedContainer by animateColorAsState(targetValue = palette.container, label = "heroContainer")
    val animatedProgress by animateFloatAsState(targetValue = snapshot.remainingFraction, label = "heroProgress")

    val deadlineFormatted = remember(activity.endTimeMillis) {
        Instant.ofEpochMilli(activity.endTimeMillis)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("EEE d MMM · HH:mm"))
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = animatedContainer)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = animatedAccent
                ) {
                    Text(
                        text = snapshot.urgency.badgeLabel,
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (activity.isPinnedToWidget) {
                        Icon(
                            imageVector = Icons.Filled.PushPin,
                            contentDescription = "Fijado en widget",
                            tint = palette.onContainer,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "En Widget",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.onContainer,
                            fontWeight = FontWeight.SemiBold
                        )
                    } else {
                        Text(
                            text = activity.categoryEnum().label,
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.onContainer
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Text(
                text = activity.title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = palette.onContainer,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(6.dp))

            Text(
                text = snapshot.formattedCountdown,
                fontSize = 44.sp,
                fontWeight = FontWeight.Black,
                fontFamily = FontFamily.Monospace,
                color = animatedAccent,
                letterSpacing = 1.sp
            )

            Spacer(Modifier.height(6.dp))

            LinearProgressIndicator(
                progress = { animatedProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(50)),
                color = animatedAccent,
                trackColor = animatedAccent.copy(alpha = 0.22f)
            )

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = snapshot.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.onContainer.copy(alpha = 0.85f)
                )
                Text(
                    text = deadlineFormatted,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.onContainer
                )
            }

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onComplete,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = animatedAccent)
                ) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Concluir", color = Color.White, fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = onTogglePin,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (activity.isPinnedToWidget) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = palette.onContainer
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (activity.isPinnedToWidget) "Fijada" else "Fijar Widget",
                        color = palette.onContainer
                    )
                }
            }
        }
    }
}

@Composable
private fun ActivityCountdownRow(
    activity: ActivityEntity,
    nowMillis: Long,
    onClick: () -> Unit,
    onToggleCompleted: () -> Unit,
    onPinToWidget: () -> Unit
) {
    val snapshot = UrgencyCalculator.calculate(activity, nowMillis)
    val palette = urgencyPalette(snapshot.urgency)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(palette.accent)
                )
                Spacer(Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = activity.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            textDecoration = if (activity.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (activity.syncStatusEnum() == SyncStatus.SYNCED) {
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Filled.CloudDone,
                                contentDescription = "Sincronizado con Google Calendar",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Text(
                        text = "${activity.categoryEnum().label} · ${snapshot.urgency.badgeLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent,
                        fontWeight = FontWeight.Bold
                    )
                }

                Text(
                    text = snapshot.formattedCountdown,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = palette.accent
                )

                IconButton(onClick = onPinToWidget) {
                    Icon(
                        imageVector = if (activity.isPinnedToWidget) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                        contentDescription = "Fijar en widget",
                        tint = if (activity.isPinnedToWidget) palette.accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }

                IconButton(onClick = onToggleCompleted) {
                    Icon(
                        imageVector = if (activity.isCompleted) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                        contentDescription = "Completar",
                        tint = if (activity.isCompleted) palette.accent else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (!activity.isCompleted) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { snapshot.remainingFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(50)),
                    color = palette.accent,
                    trackColor = palette.accent.copy(alpha = 0.16f)
                )
            }
        }
    }
}
