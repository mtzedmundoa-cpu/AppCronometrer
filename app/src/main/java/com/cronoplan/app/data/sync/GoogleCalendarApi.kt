package com.cronoplan.app.data.sync

import com.cronoplan.app.data.model.ActivityCategory
import com.cronoplan.app.data.model.ActivityEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

data class RemoteCalendarEvent(
    val googleEventId: String,
    val title: String,
    val description: String,
    val startTimeMillis: Long,
    val endTimeMillis: Long,
    val updatedAtMillis: Long,
    val isCancelled: Boolean
)

class GoogleCalendarApi {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val baseUrl = "https://www.googleapis.com/calendar/v3/calendars/primary/events"

    suspend fun fetchEvents(
        accessToken: String,
        timeMinMillis: Long,
        timeMaxMillis: Long
    ): List<RemoteCalendarEvent> = withContext(Dispatchers.IO) {
        val timeMin = URLEncoder.encode(Instant.ofEpochMilli(timeMinMillis).toString(), "UTF-8")
        val timeMax = URLEncoder.encode(Instant.ofEpochMilli(timeMaxMillis).toString(), "UTF-8")
        val url = "$baseUrl?singleEvents=true&orderBy=startTime&timeMin=$timeMin&timeMax=$timeMax&maxResults=100"

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $accessToken")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Error Google Calendar (${response.code}): ${response.message}")
            }
            val body = response.body?.string().orEmpty()
            val root = JSONObject(body)
            val items = root.optJSONArray("items") ?: return@withContext emptyList()
            val results = mutableListOf<RemoteCalendarEvent>()

            for (i in 0 until items.length()) {
                val item = items.getJSONObject(i)
                val id = item.optString("id")
                if (id.isBlank()) continue

                val status = item.optString("status")
                if (status == "cancelled") {
                    results.add(
                        RemoteCalendarEvent(
                            googleEventId = id,
                            title = "",
                            description = "",
                            startTimeMillis = 0L,
                            endTimeMillis = 0L,
                            updatedAtMillis = System.currentTimeMillis(),
                            isCancelled = true
                        )
                    )
                    continue
                }

                val startObj = item.optJSONObject("start") ?: continue
                val endObj = item.optJSONObject("end") ?: continue
                val startMillis = parseGoogleDateTime(startObj) ?: continue
                val endMillis = parseGoogleDateTime(endObj) ?: (startMillis + 3_600_000L)
                val updatedMillis = runCatching {
                    Instant.parse(item.optString("updated")).toEpochMilli()
                }.getOrDefault(System.currentTimeMillis())

                results.add(
                    RemoteCalendarEvent(
                        googleEventId = id,
                        title = item.optString("summary").ifBlank { "Evento sin título" },
                        description = item.optString("description", ""),
                        startTimeMillis = startMillis,
                        endTimeMillis = endMillis.coerceAtLeast(startMillis + 60_000L),
                        updatedAtMillis = updatedMillis,
                        isCancelled = false
                    )
                )
            }
            results
        }
    }

    suspend fun createEvent(accessToken: String, activity: ActivityEntity): String =
        withContext(Dispatchers.IO) {
            val payload = buildEventJson(activity).toString()
            val request = Request.Builder()
                .url(baseUrl)
                .addHeader("Authorization", "Bearer $accessToken")
                .post(payload.toRequestBody(jsonMediaType))
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("No se pudo crear evento (${response.code})")
                }
                val json = JSONObject(response.body?.string().orEmpty())
                json.getString("id")
            }
        }

    suspend fun updateEvent(accessToken: String, activity: ActivityEntity) =
        withContext(Dispatchers.IO) {
            val eventId = activity.googleEventId ?: return@withContext
            val payload = buildEventJson(activity).toString()
            val request = Request.Builder()
                .url("$baseUrl/$eventId")
                .addHeader("Authorization", "Bearer $accessToken")
                .patch(payload.toRequestBody(jsonMediaType))
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful && response.code != 404) {
                    throw IllegalStateException("No se pudo actualizar evento (${response.code})")
                }
            }
        }

    suspend fun deleteEvent(accessToken: String, googleEventId: String) =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url("$baseUrl/$googleEventId")
                .addHeader("Authorization", "Bearer $accessToken")
                .delete()
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful && response.code != 404 && response.code != 410) {
                    throw IllegalStateException("No se pudo eliminar evento (${response.code})")
                }
            }
        }

    private fun buildEventJson(activity: ActivityEntity): JSONObject {
        val zone = ZoneId.systemDefault()
        val startIso = Instant.ofEpochMilli(activity.startTimeMillis)
            .atZone(zone)
            .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        val endIso = Instant.ofEpochMilli(activity.endTimeMillis)
            .atZone(zone)
            .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)

        val categoryTag = "[${ActivityCategory.fromNameOrDefault(activity.category).label}]"
        val fullDescription = buildString {
            if (activity.description.isNotBlank()) {
                append(activity.description.trim())
                append("\n\n")
            }
            append("CronoPlan $categoryTag")
        }

        return JSONObject().apply {
            put("summary", activity.title)
            put("description", fullDescription)
            put("start", JSONObject().apply {
                put("dateTime", startIso)
                put("timeZone", zone.id)
            })
            put("end", JSONObject().apply {
                put("dateTime", endIso)
                put("timeZone", zone.id)
            })
        }
    }

    private fun parseGoogleDateTime(obj: JSONObject): Long? {
        val dateTime = obj.optString("dateTime")
        if (dateTime.isNotBlank()) {
            return runCatching { OffsetDateTime.parse(dateTime).toInstant().toEpochMilli() }.getOrNull()
        }
        val dateOnly = obj.optString("date")
        if (dateOnly.isNotBlank()) {
            return runCatching {
                LocalDate.parse(dateOnly).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }.getOrNull()
        }
        return null
    }
}
