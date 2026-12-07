package app.remindershome

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

/** How many reminders the home screen shows. The API sends the same number. */
const val MAX_ON_SCREEN = 7

/** The Favourites page holds 6 rows of 6. */
const val PAGE_COLUMNS = 6
const val PAGE_SIZE = 36

data class Reminder(
    val id: Int,
    val text: String,
    val detail: String,
    val prominence: String,
    val addedBy: String = "",
    val createdAt: String = "",
    val image: String = "",
    /** WhatsApp number (digits only) of whoever added it, or "" if the family has not given one. */
    val phone: String = "",
    /** One of Dad's private reminders: kept on this phone only, never sent, so the family never sees it. */
    val onlyMe: Boolean = false,
    /** The day the family chose for it to first show ("YYYY-MM-DD"), or "" if it showed straight away. */
    val showFrom: String = "",
)

/**
 * A reminder Dad typed himself, waiting to be sent. [place]: where it goes, from his answer to "How important is
 * this?": "top" (More than anything), "middle" (Moderately) or "bottom" (Not critical today). [showFrom]: the day he
 * wants to see it from ("YYYY-MM-DD"), or "" for now.
 */
data class NewReminder(val text: String, val place: String, val createdAt: String, val showFrom: String = "") {
    val top: Boolean get() = place == "top"

    companion object {
        /** Read back from the phone's storage. Older ones only said whether it went at the top. */
        fun from(o: JSONObject) = NewReminder(o.getString("text"),
            o.optString("place").ifEmpty { if (o.optBoolean("top")) "top" else "bottom" },
            o.getString("createdAt"), o.optString("showFrom"))
    }

    fun toJson(): JSONObject = JSONObject().put("text", text).put("place", place).put("top", top)
        .put("createdAt", createdAt).put("showFrom", showFrom)

    /** Whether its day has come (always, if he did not choose one). */
    val isDue: Boolean get() = showFrom.isEmpty() || showFrom <= java.time.LocalDate.now().toString()
}

/** Everything kept on the phone: connection settings, the last list, and unsent completions. */
class Store(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("store", Context.MODE_PRIVATE)

    var apiUrl: String
        get() = prefs.getString("apiUrl", "") ?: ""
        set(value) = prefs.edit().putString("apiUrl", value.trim().trimEnd('/')).apply()

    var deviceKey: String
        get() = prefs.getString("deviceKey", "") ?: ""
        set(value) = prefs.edit().putString("deviceKey", value.trim()).apply()

    val isConfigured: Boolean get() = apiUrl.isNotEmpty() && deviceKey.isNotEmpty()

    /** Mum's app only: "dark", "light" or "system" (the same as the phone). See [Palette]. */
    var theme: String
        get() = prefs.getString("theme", Palette.SYSTEM) ?: Palette.SYSTEM
        set(value) = prefs.edit().putString("theme", value).apply()

    var lastSync: Long
        get() = prefs.getLong("lastSync", 0L)
        set(value) = prefs.edit().putLong("lastSync", value).apply()

    var cached: List<Reminder>
        get() = parseReminders(prefs.getString("cache", "[]") ?: "[]")
        set(value) {
            val array = JSONArray()
            value.forEach {
                array.put(
                    JSONObject().put("id", it.id).put("text", it.text)
                        .put("detail", it.detail).put("prominence", it.prominence)
                        .put("addedBy", it.addedBy).put("createdAt", it.createdAt)
                        .put("image", it.image).put("phone", it.phone).put("showFrom", it.showFrom)
                )
            }
            prefs.edit().putString("cache", array.toString()).apply()
        }

    /**
     * Ids of the reminders on his screen the last time he looked, so new ones can be shown off once.
     * Null until the first list has been shown (nothing counts as new then).
     */
    var seenIds: Set<Int>?
        get() = prefs.getString("seenIds", null)?.split(",")?.filter { it.isNotBlank() }?.map { it.toInt() }?.toSet()
        set(value) = prefs.edit().putString("seenIds", value?.joinToString(",")).apply()

    /** Apps on the Favourites page (swipe right), in order, as "package/activity". Up to [PAGE_SIZE]. */
    var pageApps: List<String>
        get() = (prefs.getString("pageApps", "") ?: "").split("\n").filter { it.isNotBlank() }
        set(value) = prefs.edit().putString("pageApps", value.distinct().take(PAGE_SIZE).joinToString("\n")).apply()

    /** Apps ("package/activity") the family hid from All apps. They are listed under "Hidden apps" instead. */
    var hiddenApps: Set<String>
        get() = (prefs.getString("hiddenApps", "") ?: "").split("\n").filter { it.isNotBlank() }.toSet()
        set(value) = prefs.edit().putString("hiddenApps", value.joinToString("\n")).apply()

    /**
     * The reminder 1 Dad has already opened. A different reminder 1 from the family shows as "new" (white, with a
     * NEW badge) until he opens it. Null until the first list is shown.
     */
    var seenTopId: Int?
        get() = if (prefs.contains("seenTopId")) prefs.getInt("seenTopId", 0) else null
        set(value) = prefs.edit().apply { if (value == null) remove("seenTopId") else putInt("seenTopId", value) }.apply()

    /** Dock apps chosen by the family, as "package/activity". Empty means the default set. */
    var dockApps: List<String>
        get() = (prefs.getString("dockApps", "") ?: "").split("\n").filter { it.isNotBlank() }
        set(value) = prefs.edit().putString("dockApps", value.joinToString("\n")).apply()

    /**
     * How much each app ("package/activity") has been used lately. Each launch adds 1, and older launches
     * count for less: a launch 3 days ago is worth half. Kept on the phone only.
     */
    @Synchronized
    fun recordLaunch(key: String) {
        val now = System.currentTimeMillis()
        val all = JSONObject(prefs.getString("usage", "{}") ?: "{}")
        val old = all.optJSONObject(key)
        val score = if (old == null) 0.0 else decay(old.optDouble("score", 0.0), old.optLong("at", now), now)
        all.put(key, JSONObject().put("score", score + 1).put("at", now))
        // Keep the list small: drop the 60 least used.
        if (all.length() > 120) {
            val keys = all.keys().asSequence().toList()
            keys.sortedBy { decay(all.getJSONObject(it).optDouble("score"), all.getJSONObject(it).optLong("at"), now) }
                .take(60).forEach { all.remove(it) }
        }
        prefs.edit().putString("usage", all.toString()).apply()
    }

    /** Apps by recent use, most used first. */
    fun usage(): Map<String, Double> {
        val now = System.currentTimeMillis()
        val all = JSONObject(prefs.getString("usage", "{}") ?: "{}")
        return all.keys().asSequence().associateWith {
            val o = all.getJSONObject(it)
            decay(o.optDouble("score", 0.0), o.optLong("at", now), now)
        }
    }

    private fun decay(score: Double, at: Long, now: Long): Double {
        val days = (now - at).coerceAtLeast(0L) / 86_400_000.0
        return score * Math.pow(0.5, days / 3.0)
    }

    /** Completions not yet confirmed by the server: reminder id -> time he completed it. */
    var pending: Map<Int, String>
        get() {
            val json = JSONObject(prefs.getString("pending", "{}") ?: "{}")
            return json.keys().asSequence().associate { it.toInt() to json.getString(it) }
        }
        set(value) {
            val json = JSONObject()
            value.forEach { (id, time) -> json.put(id.toString(), time) }
            prefs.edit().putString("pending", json.toString()).apply()
        }

    @Synchronized
    fun addPending(id: Int) {
        pending = pending + (id to Instant.now().toString())
    }

    @Synchronized
    fun removePending(id: Int) {
        pending = pending - id
    }

    /**
     * Reminders Dad added himself that have not reached the server yet, oldest first. Each is shown on his
     * screen straight away (with a made-up negative id) and sent on the next sync.
     */
    var pendingAdds: List<NewReminder>
        get() {
            val array = JSONArray(prefs.getString("pendingAdds", "[]") ?: "[]")
            return (0 until array.length()).map {
                val o = array.getJSONObject(it)
                NewReminder.from(o)
            }
        }
        set(value) {
            val array = JSONArray()
            value.forEach {
                array.put(it.toJson())
            }
            prefs.edit().putString("pendingAdds", array.toString()).apply()
        }

    /**
     * Dad's private reminders ("Only for me"). They live on this phone only and are never sent to the server,
     * so nobody else can see them, not even in Baserow. They are lost if the app is uninstalled.
     */
    var privateReminders: List<NewReminder>
        get() {
            val array = JSONArray(prefs.getString("private", "[]") ?: "[]")
            return (0 until array.length()).map {
                val o = array.getJSONObject(it)
                NewReminder.from(o)
            }
        }
        set(value) {
            val array = JSONArray()
            value.forEach {
                array.put(it.toJson())
            }
            prefs.edit().putString("private", array.toString()).apply()
        }

    @Synchronized
    fun addPrivate(text: String, place: String, showFrom: String = "") {
        privateReminders = privateReminders + NewReminder(text, place, Instant.now().toString(), showFrom)
    }

    @Synchronized
    fun removePrivate(createdAt: String) {
        privateReminders = privateReminders.filter { it.createdAt != createdAt }
    }

    @Synchronized
    fun addPendingAdd(text: String, place: String, showFrom: String = "") {
        pendingAdds = pendingAdds + NewReminder(text, place, Instant.now().toString(), showFrom)
    }

    @Synchronized
    fun removePendingAdd(createdAt: String) {
        pendingAdds = pendingAdds.filter { it.createdAt != createdAt }
    }

    /**
     * What he should see now: the last known list without anything he has already completed, plus his own
     * new reminders that are still on their way to the server.
     */
    fun visible(): List<Reminder> {
        val done = pending.keys
        // His own: ones on their way to the server, and private ones that never leave the phone. Ones for a later
        // day wait off the screen until that day.
        val mine = (pendingAdds.mapIndexed { i, n -> n to Reminder(-(i + 1), n.text, "", "normal", "Dad", n.createdAt, showFrom = n.showFrom) } +
            privateReminders.mapIndexed { i, n ->
                n to Reminder(-(1000 + i), n.text, "", "normal", "Dad", n.createdAt, onlyMe = true, showFrom = n.showFrom)
            }).filter { it.first.isDue }.sortedBy { it.first.createdAt }
        val top = mine.filter { it.first.top }.map { it.second }.reversed()
        val middle = mine.filter { it.first.place == "middle" }.map { it.second }
        val bottom = mine.filter { it.first.place != "top" && it.first.place != "middle" }.map { it.second }
        // The family's choice of top always wins: if their reminder is first, his "top" ones go just under it.
        val theirs = cached.filter { it.id !in done }
        val familyFirst = theirs.firstOrNull { it.prominence != "critical" }?.takeIf { !it.addedBy.equals("Dad", ignoreCase = true) }
        val list = if (familyFirst == null) top + theirs + bottom else {
            val at = theirs.indexOf(familyFirst) + 1
            theirs.take(at) + top + theirs.drop(at) + bottom
        }
        // "Moderately" ones go in the middle of what is on his screen.
        val shown = list.take(MAX_ON_SCREEN)
        val at = maxOf(1, shown.size / 2).coerceAtMost(list.size)
        val placed = if (middle.isEmpty()) list else list.take(at) + middle + list.drop(at)
        // Mission critical ones always come first.
        return (placed.filter { it.prominence == "critical" } + placed.filter { it.prominence != "critical" }).take(MAX_ON_SCREEN)
    }
}

fun parseReminders(json: String): List<Reminder> {
    val array = JSONArray(json)
    return (0 until array.length()).map {
        val o = array.getJSONObject(it)
        Reminder(
            o.getInt("id"), o.optString("text"), o.optString("detail"), o.optString("prominence", "normal"),
            o.optString("addedBy"), o.optString("createdAt"), o.optString("image"), o.optString("phone"),
            showFrom = o.optString("showFrom"),
        )
    }
}

/** Calls to the Netlify API. Run these off the main thread. */
object Api {
    private fun open(store: Store, path: String, method: String): HttpURLConnection {
        val connection = URL(store.apiUrl + "/api/device" + path).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = 10_000
        connection.readTimeout = 15_000
        connection.setRequestProperty("X-Device-Key", store.deviceKey)
        connection.setRequestProperty("Content-Type", "application/json")
        return connection
    }

    /** Returns the reminders, or throws with a message that explains the failure. */
    fun fetch(store: Store): List<Reminder> {
        val connection = open(store, "/reminders", "GET")
        try {
            val code = connection.responseCode
            if (code == 401) throw IllegalStateException("The device key is wrong")
            if (code != 200) throw IllegalStateException("The server answered $code")
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            return parseReminders(JSONObject(body).getJSONArray("reminders").toString())
        } finally {
            connection.disconnect()
        }
    }

    /** Sends one of Dad's own reminders. True once the server has it. */
    fun add(store: Store, reminder: NewReminder): Boolean {
        val connection = open(store, "/reminders", "POST")
        try {
            connection.doOutput = true
            val body = JSONObject().put("text", reminder.text).put("top", reminder.top).put("place", reminder.place)
                .put("createdAt", reminder.createdAt).put("showFrom", reminder.showFrom).toString()
            connection.outputStream.use { it.write(body.toByteArray()) }
            return connection.responseCode == 200
        } finally {
            connection.disconnect()
        }
    }

    fun complete(store: Store, id: Int, completedAt: String): Boolean {
        val connection = open(store, "/complete", "POST")
        try {
            connection.doOutput = true
            val body = JSONObject().put("id", id).put("completedAt", completedAt).toString()
            connection.outputStream.use { it.write(body.toByteArray()) }
            return connection.responseCode == 200
        } finally {
            connection.disconnect()
        }
    }
}
