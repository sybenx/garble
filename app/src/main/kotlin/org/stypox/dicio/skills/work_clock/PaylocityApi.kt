package org.stypox.dicio.skills.work_clock

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

/**
 * Paylocity's time clock API, the same requests its home page sends (worked out in ~/punch).
 * [token] is the bearer token the site's own page used.
 */
class PaylocityApi(
    private val http: OkHttpClient,
    private val token: String,
    private val companyId: String,
    private val employeeId: String,
    /** The browser's cookies for go.paylocity.com: the API wants them along with the token. */
    private val cookies: () -> String? = { null },
) {
    class Unauthorized(message: String) : Exception(message)
    class ApiError(message: String) : Exception(message)

    data class Punch(val id: String?, val type: String, val time: ZonedDateTime?) {
        val onClock get() = type in ON_CLOCK
    }

    data class Action(val type: String, val costCenters: JsonArray, val blocked: Boolean)

    /** One choice on the clock-in form: [level] is its dropdown (e.g. flex code, role). */
    data class CostCenter(val id: String, val name: String, val code: String, val level: Int, val isDefault: Boolean)

    private fun get(path: String, query: Map<String, String> = emptyMap()): String {
        val url = (BASE + path).toHttpUrl().newBuilder().apply {
            query.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        return send(Request.Builder().url(url).get(), expect = 200)
    }

    private fun send(builder: Request.Builder, expect: Int): String {
        val req = builder.header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            // what the site's own page sends
            .header("Origin", "https://go.paylocity.com")
            .header("Referer", "https://go.paylocity.com/home")
            .header("User-Agent", USER_AGENT)
            .apply { cookies()?.let { header("Cookie", it) } }
            .build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 401 || resp.code == 403)
                throw Unauthorized("${resp.code} for ${req.url.encodedPath}: ${body.take(300)}")
            if (resp.code != expect) throw ApiError("Paylocity answered ${resp.code}: ${body.take(300)}")
            return body
        }
    }

    private val employee get() = "/companies/$companyId/employees/$employeeId"

    fun lastPunch(now: Instant = Instant.now()): Punch? {
        val since = now.minus(21, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS)
            .toString().removeSuffix("Z") + ".000Z"
        val body = get(
            "/time/v3$employee/punches",
            mapOf("sort" to "punchTime:desc", "limit" to "1", "filter" to "punchtime ge '$since'"),
        )
        return parsePunches(body).firstOrNull()
    }

    fun actions(): List<Action> = parseActions(get("/time/v2$employee/punchActions"))

    /** The choices on this employee's clock-in form (what Paylocity's own time page asks for). */
    fun costCenters(): List<CostCenter> = parseCostCenters(costCentersJson())

    fun costCentersJson(): String =
        get("/time/v2$employee/costCenterAssignments", mapOf("fields" to "id,isDefault,name,code,level"))

    fun punch(type: String, costCenters: JsonArray) {
        val body = buildJsonObject {
            put("type", type)
            put("source", "Portal")
            put("isManual", false)
            put("note", "")
            put("costCenters", costCenters)
        }.toString()
        send(
            Request.Builder().url(BASE + "/time/v3$employee/punches")
                .post(body.toRequestBody("application/json".toMediaType())),
            expect = 201,
        )
    }

    companion object {
        const val BASE = "https://go.paylocity.com/api-gw"
        private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 15; Pixel 9a) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        /** Punch types after which you are on the clock. */
        val ON_CLOCK = setOf("clockIn", "clockInTransfer", "endLunch", "endLunchTransfer", "transfer")

        /** Clock-in types to use, best first (the company's set up for the transfer one). */
        val CLOCK_IN = listOf("clockInTransfer", "clockIn")

        fun parsePunches(body: String, zone: ZoneId = ZoneId.systemDefault()): List<Punch> =
            Json.parseToJsonElement(body).jsonArray.map { e ->
                val o = e.jsonObject
                Punch(
                    id = o["id"]?.jsonPrimitive?.contentOrNull,
                    type = o["type"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    time = o["punchTime"]?.jsonPrimitive?.contentOrNull?.let { parseTime(it, zone) },
                )
            }

        fun parseActions(body: String): List<Action> =
            Json.parseToJsonElement(body).jsonArray.map { e ->
                val o = e.jsonObject
                Action(
                    type = o["punchType"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    costCenters = o["costCenters"] as? JsonArray ?: JsonArray(emptyList()),
                    blocked = (o["restrictions"] as? JsonArray)?.isNotEmpty() == true,
                )
            }

        /** A plain list, or {"Items": [...]} (both seen in Paylocity's own page code). */
        fun parseCostCenters(body: String): List<CostCenter> {
            val root = Json.parseToJsonElement(body)
            val items = root as? JsonArray
                ?: (root.jsonObject["Items"] ?: root.jsonObject["items"]) as? JsonArray
                ?: JsonArray(emptyList())
            return items.mapNotNull { e ->
                val o = e as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
                fun str(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
                val level = o["level"].let { l ->
                    (l as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.toIntOrNull()
                        ?: (l as? kotlinx.serialization.json.JsonObject)?.let { lo ->
                            (lo["level"] ?: lo["number"] ?: lo["id"])?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                        }
                        ?: 0
                }
                CostCenter(
                    id = str("id") ?: return@mapNotNull null,
                    name = str("name").orEmpty().trim(),
                    code = str("code").orEmpty().trim(),
                    level = level,
                    isDefault = str("isDefault") == "true",
                )
            }
        }

        /** Times come with an offset, as UTC, or as local wall time. */
        fun parseTime(s: String, zone: ZoneId): ZonedDateTime? = try {
            OffsetDateTime.parse(s).atZoneSameInstant(zone)
        } catch (e: DateTimeParseException) {
            try {
                LocalDateTime.parse(s).atZone(zone)
            } catch (e: DateTimeParseException) {
                null
            }
        }

    }
}
