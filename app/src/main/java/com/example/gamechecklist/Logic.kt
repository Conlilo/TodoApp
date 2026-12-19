package com.example.gamechecklist

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID

/* ============================== Model ============================== */
enum class Reset(val label: String) {
    DAILY("Ngày"), WEEKLY("Tuần"), MONTHLY("Tháng"), EVERY("Mỗi N ngày"), NONE("Một lần")
}

data class Game(val id: String, val name: String, val color: Long)

data class Task(
    val id: String,
    val gameId: String,
    val title: String,
    val reset: Reset,
    val weekday: Int = 0,      // 0 = Thứ 2 ... 6 = Chủ nhật (weekly)
    val monthDay: Int = 1,     // 1-28 (monthly)
    val every: Int = 14,       // mỗi N ngày (every)
    val anchor: String,        // yyyy-MM-dd, mốc bắt đầu của "every"
    val lastDone: String? = null // key của kỳ đã hoàn thành
)

data class Settings(val resetHour: Int = 0, val remindBefore: Int = 3, val notify: Boolean = true)

data class AppData(val games: List<Game>, val tasks: List<Task>, val settings: Settings)

val WEEKDAYS = listOf("T2", "T3", "T4", "T5", "T6", "T7", "CN")
const val DAY_MS = 86_400_000L

fun newId(): String = UUID.randomUUID().toString().take(8)

/* ============================== Thời gian & reset ============================== */
private val zone: ZoneId get() = ZoneId.systemDefault()

/** Ngày hiện tại tính theo mốc reset (đã dời lùi h giờ). */
fun todayKey(h: Int): String =
    Instant.now().atZone(zone).minusHours(h.toLong()).toLocalDate().toString()

/** Key của "kỳ" mà thời điểm atMs thuộc về. Dời lùi h giờ để mốc reset trở thành 0:00. */
fun keyFor(t: Task, atMs: Long, h: Int): String {
    val s: LocalDate = Instant.ofEpochMilli(atMs).atZone(zone).minusHours(h.toLong()).toLocalDate()
    return when (t.reset) {
        Reset.DAILY -> s.toString()
        Reset.WEEKLY -> {
            val wd = s.dayOfWeek.value - 1
            val diff = (wd - t.weekday + 7) % 7
            s.minusDays(diff.toLong()).toString()
        }
        Reset.MONTHLY -> {
            val first = s.withDayOfMonth(1)
            val k = if (s.dayOfMonth >= t.monthDay) first else first.minusMonths(1)
            "${k.year}-${k.monthValue}"
        }
        Reset.EVERY -> {
            val anchor = LocalDate.parse(t.anchor)
            val days = ChronoUnit.DAYS.between(anchor, s)
            Math.floorDiv(days, maxOf(1, t.every).toLong()).toString()
        }
        Reset.NONE -> "once"
    }
}

fun isDone(t: Task, nowMs: Long, h: Int): Boolean = t.lastDone == keyFor(t, nowMs, h)

/** Thời điểm reset kế tiếp (h giờ sáng, giờ máy). */
fun nextBoundaryMs(nowMs: Long, h: Int): Long {
    val nowZ = Instant.ofEpochMilli(nowMs).atZone(zone)
    var b = nowZ.toLocalDate().atTime(h, 0).atZone(zone)
    if (!b.isAfter(nowZ)) b = b.plusDays(1)
    return b.toInstant().toEpochMilli()
}

/** Thời điểm nhắc kế tiếp = trước mốc reset `remindBefore` giờ (luôn ở tương lai). */
fun nextReminderMs(nowMs: Long, st: Settings): Long {
    val offset = st.remindBefore * 3_600_000L
    var at = nextBoundaryMs(nowMs, st.resetHour) - offset
    if (at <= nowMs) at += DAY_MS
    return at
}

/** Số việc của game sẽ "mất" ở lần reset kế tiếp mà vẫn chưa làm. */
fun expiringCount(data: AppData, gameId: String, nowMs: Long): Int {
    val h = data.settings.resetHour
    val boundary = nextBoundaryMs(nowMs, h)
    return data.tasks.count {
        it.gameId == gameId &&
            it.reset != Reset.NONE &&
            !isDone(it, nowMs, h) &&
            keyFor(it, boundary - 1, h) != keyFor(it, boundary, h)
    }
}

fun scheduleLabel(t: Task): String = when (t.reset) {
    Reset.WEEKLY -> "Tuần · ${WEEKDAYS[t.weekday.coerceIn(0, 6)]}"
    Reset.MONTHLY -> "Tháng · ngày ${t.monthDay}"
    Reset.EVERY -> "Mỗi ${t.every} ngày"
    else -> t.reset.label
}

fun formatLeft(ms: Long): String {
    val mins = (ms / 60_000L).coerceAtLeast(0)
    return "${mins / 60}h ${"%02d".format(mins % 60)}p"
}

/* ============================== Dữ liệu mẫu ============================== */
private fun seedTask(gameId: String, title: String, reset: Reset) =
    Task(newId(), gameId, title, reset, anchor = todayKey(0))

fun seedData(): AppData {
    val games = listOf(
        Game("genshin", "Genshin Impact", 0xFF4AA3DF),
        Game("hsr", "Honkai: Star Rail", 0xFF9B7BFF),
        Game("zzz", "Zenless Zone Zero", 0xFFF5B400),
        Game("wuwa", "Wuthering Waves", 0xFF2EC4B6),
        Game("nte", "Neverness to Everness", 0xFFFF6B9D),
        Game("ark", "Arknights", 0xFF8A94A6),
        Game("endfield", "Arknights: Endfield", 0xFFE8C547),
        Game("silver", "Silver Palace", 0xFFB0B7C3),
        Game("fgo", "Fate/Grand Order", 0xFFE5484D),
    )
    // Việc mẫu chung, sửa/xoá/thêm lại trong app cho đúng từng game.
    val tasks = games.flatMap { g ->
        listOf(
            seedTask(g.id, "Nhiệm vụ ngày", Reset.DAILY),
            seedTask(g.id, "Tiêu thể lực", Reset.DAILY),
            seedTask(g.id, "Việc tuần / boss", Reset.WEEKLY),
            seedTask(g.id, "Cốt truyện chính", Reset.NONE),
        )
    }
    return AppData(games, tasks, Settings())
}

/* ============================== Lưu trữ (SharedPreferences + JSON) ============================== */
object Repo {
    private const val PREFS = "gamechecklist"
    private const val KEY = "data_v1"

    fun load(ctx: Context): AppData {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        if (raw == null) return seedData().also { save(ctx, it) }
        return try {
            parse(raw)
        } catch (e: Exception) {
            seedData()
        }
    }

    fun save(ctx: Context, data: AppData) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, toJson(data)).apply()
    }

    private fun toJson(d: AppData): String {
        val games = JSONArray()
        d.games.forEach {
            games.put(JSONObject().put("id", it.id).put("name", it.name).put("color", it.color))
        }
        val tasks = JSONArray()
        d.tasks.forEach {
            val o = JSONObject()
                .put("id", it.id).put("gameId", it.gameId).put("title", it.title)
                .put("reset", it.reset.name).put("weekday", it.weekday)
                .put("monthDay", it.monthDay).put("every", it.every).put("anchor", it.anchor)
            if (it.lastDone != null) o.put("lastDone", it.lastDone)
            tasks.put(o)
        }
        val s = JSONObject()
            .put("resetHour", d.settings.resetHour)
            .put("remindBefore", d.settings.remindBefore)
            .put("notify", d.settings.notify)
        return JSONObject().put("games", games).put("tasks", tasks).put("settings", s).toString()
    }

    private fun parse(raw: String): AppData {
        val root = JSONObject(raw)
        val games = root.getJSONArray("games").let { a ->
            (0 until a.length()).map {
                val o = a.getJSONObject(it)
                Game(o.getString("id"), o.getString("name"), o.getLong("color"))
            }
        }
        val tasks = root.getJSONArray("tasks").let { a ->
            (0 until a.length()).map {
                val o = a.getJSONObject(it)
                Task(
                    id = o.getString("id"),
                    gameId = o.getString("gameId"),
                    title = o.getString("title"),
                    reset = Reset.valueOf(o.getString("reset")),
                    weekday = o.getInt("weekday"),
                    monthDay = o.getInt("monthDay"),
                    every = o.getInt("every"),
                    anchor = o.getString("anchor"),
                    lastDone = if (o.has("lastDone")) o.getString("lastDone") else null,
                )
            }
        }
        val so = root.getJSONObject("settings")
        val settings = Settings(so.getInt("resetHour"), so.getInt("remindBefore"), so.getBoolean("notify"))
        return AppData(games, tasks, settings)
    }
}
