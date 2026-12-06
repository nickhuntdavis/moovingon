package app.remindershome

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

/** How many reminders the home screen shows. The API sends the same number. */
const val MAX_ON_SCREEN = 7

data class Reminder(
    val id: Int,
    val text: String,
    val detail: String,
    val prominence: String,
    val addedBy: String = "",
    val createdAt: String = "",
    val image: String = "",
)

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
                        .put("image", it.image)
                )
            }
            prefs.edit().putString("cache", array.toString()).apply()
        }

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

    /** What he should see now: the last known list without anything he has already completed. */
    fun visible(): List<Reminder> {
        val done = pending.keys
        return cached.filter { it.id !in done }.take(MAX_ON_SCREEN)
    }
}

fun parseReminders(json: String): List<Reminder> {
    val array = JSONArray(json)
    return (0 until array.length()).map {
        val o = array.getJSONObject(it)
        Reminder(
            o.getInt("id"), o.optString("text"), o.optString("detail"), o.optString("prominence", "normal"),
            o.optString("addedBy"), o.optString("createdAt"), o.optString("image"),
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
