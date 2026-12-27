package com.cronoplan.app.domain

import com.cronoplan.app.data.model.ActivityEntity
import kotlin.math.abs

enum class UrgencyLevel(val badgeLabel: String) {
    GREEN("EN TIEMPO"),
    YELLOW("ATENCIÓN"),
    RED("¡URGENTE!"),
    OVERDUE("VENCIDA"),
    COMPLETED("COMPLETADA")
}

data class CountdownSnapshot(
    val remainingMillis: Long,
    /** 1.0f = tiempo completo disponible, 0.0f = tiempo agotado */
    val remainingFraction: Float,
    val urgency: UrgencyLevel,
    val formattedCountdown: String,
    val subtitle: String
)

object UrgencyCalculator {
    private const val THIRTY_MINUTES_MS = 30L * 60L * 1000L
    private const val TWO_HOURS_MS = 2L * 60L * 60L * 1000L
    private const val ONE_DAY_MS = 24L * 60L * 60L * 1000L

    fun calculate(
        activity: ActivityEntity,
        nowMillis: Long = System.currentTimeMillis()
    ): CountdownSnapshot {
        if (activity.isCompleted) {
            return CountdownSnapshot(
                remainingMillis = 0L,
                remainingFraction = 0f,
                urgency = UrgencyLevel.COMPLETED,
                formattedCountdown = "00:00:00",
                subtitle = "Actividad concluida"
            )
        }

        val totalDuration = (activity.endTimeMillis - activity.startTimeMillis).coerceAtLeast(60_000L)
        val remaining = activity.endTimeMillis - nowMillis

        if (remaining <= 0L) {
            val overdue = abs(remaining)
            return CountdownSnapshot(
                remainingMillis = remaining,
                remainingFraction = 0f,
                urgency = UrgencyLevel.OVERDUE,
                formattedCountdown = "-${formatDuration(overdue)}",
                subtitle = "Tiempo límite superado"
            )
        }

        val fraction = (remaining.toFloat() / totalDuration.toFloat()).coerceIn(0f, 1f)

        val urgency = when {
            remaining <= THIRTY_MINUTES_MS || fraction <= 0.20f -> UrgencyLevel.RED
            remaining <= TWO_HOURS_MS || fraction <= 0.50f -> UrgencyLevel.YELLOW
            else -> UrgencyLevel.GREEN
        }

        val subtitle = when {
            nowMillis < activity.startTimeMillis -> {
                val untilStart = activity.startTimeMillis - nowMillis
                "Inicia en ${formatCompact(untilStart)} · límite en ${formatCompact(remaining)}"
            }
            urgency == UrgencyLevel.RED -> "Recta final — enfócate para concluir"
            urgency == UrgencyLevel.YELLOW -> "Avanza ahora antes de la zona roja"
            else -> "Buen margen disponible"
        }

        return CountdownSnapshot(
            remainingMillis = remaining,
            remainingFraction = fraction,
            urgency = urgency,
            formattedCountdown = formatDuration(remaining),
            subtitle = subtitle
        )
    }

    /**
     * Calcula el próximo instante en que esta actividad cambiará de color
     * (Verde -> Amarillo, Amarillo -> Rojo, o Rojo -> Vencida) para actualizar el widget.
     */
    fun nextUrgencyTransitionMillis(
        activity: ActivityEntity,
        nowMillis: Long = System.currentTimeMillis()
    ): Long? {
        if (activity.isCompleted) return null
        val totalDuration = (activity.endTimeMillis - activity.startTimeMillis).coerceAtLeast(60_000L)

        val yellowByRatio = activity.endTimeMillis - (totalDuration * 0.50).toLong()
        val yellowByTime = activity.endTimeMillis - TWO_HOURS_MS
        val yellowAt = minOf(yellowByRatio, yellowByTime)

        val redByRatio = activity.endTimeMillis - (totalDuration * 0.20).toLong()
        val redByTime = activity.endTimeMillis - THIRTY_MINUTES_MS
        val redAt = minOf(redByRatio, redByTime)

        val candidates = listOf(yellowAt, redAt, activity.endTimeMillis)
            .filter { it > nowMillis + 2_000L }
            .sorted()

        return candidates.firstOrNull()
    }

    fun formatDuration(millis: Long): String {
        val totalSeconds = (millis / 1000L).coerceAtLeast(0L)
        val days = totalSeconds / 86_400L
        val hours = (totalSeconds % 86_400L) / 3_600L
        val minutes = (totalSeconds % 3_600L) / 60L
        val seconds = totalSeconds % 60L

        return when {
            days > 0L -> String.format("%dd %02dh %02dm", days, hours, minutes)
            hours > 0L -> String.format("%02d:%02d:%02d", hours, minutes, seconds)
            else -> String.format("%02d:%02d", minutes, seconds)
        }
    }

    fun formatCompact(millis: Long): String {
        val totalMinutes = (millis / 60_000L).coerceAtLeast(1L)
        val days = totalMinutes / 1_440L
        val hours = (totalMinutes % 1_440L) / 60L
        val minutes = totalMinutes % 60L
        return when {
            days > 0L -> "${days}d ${hours}h"
            hours > 0L -> "${hours}h ${minutes}m"
            else -> "${minutes}m"
        }
    }

    fun isUnder24Hours(remainingMillis: Long): Boolean {
        return remainingMillis in 1L until ONE_DAY_MS
    }
}
