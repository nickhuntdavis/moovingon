package app.remindershome.family

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** One reminder as the family sees it, including done and removed ones. */
data class Item(
    val id: Int,
    val text: String,
    val detail: String,
    val image: String,
    val status: String,
    val position: Double,
    val addedBy: String,
    val createdAt: String,
    val completedAt: String,
    /** "daily", "daily 08:00", "mon,thu 15:00", or "" when it does not repeat. */
    val repeat: String = "",
    /** "critical" for mission critical; otherwise "normal" (order sets size). */
    val prominence: String = "normal",
    /** Whether it is on Dad's screen now (repeating ones only when they have come round and are not done). */
    val due: Boolean = true,
    /** For a repeating one that is not showing: when it comes back, as "YYYY-MM-DD HH:MM" UK time. */
    val nextDue: String = "",
) {
    val isCritical: Boolean get() = prominence == "critical"
}

/** The whole list, how many fit on Dad's screen, and today's date in the UK ("YYYY-MM-DD"). */
data class Listing(val items: List<Item>, val maxOnScreen: Int, val today: String)

/** Where the family page lives, who is using this phone, and the family password. Kept on this phone only. */
class Settings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("family", Context.MODE_PRIVATE)

    var site: String
        get() = prefs.getString("site", "") ?: ""
        set(value) = prefs.edit().putString("site", value).apply()

    var name: String
        get() = prefs.getString("name", "") ?: ""
        set(value) = prefs.edit().putString("name", value.trim()).apply()

    var password: String
        get() = prefs.getString("password", "") ?: ""
        set(value) = prefs.edit().putString("password", value).apply()

    val isConnected: Boolean get() = site.isNotEmpty() && password.isNotEmpty()

    companion object {
        /** "my-site.netlify.app" or "https://my-site.netlify.app/" become "https://my-site.netlify.app". */
        fun cleanSite(raw: String): String {
            var address = raw.trim().trimEnd('/')
            if (address.isNotEmpty() && !address.startsWith("http")) address = "https://$address"
            return address
        }
    }
}

/**
 * The family half of the Netlify API (the same calls the family web page makes). Every call blocks: run them off
 * the main thread. Failures throw an IOException whose message can be shown as it is.
 */
class Api(private val site: String, private val password: String) {

    private fun call(method: String, path: String, body: JSONObject? = null): JSONObject {
        val connection = try {
            URL("$site/api/family$path").openConnection() as HttpURLConnection
        } catch (e: Exception) {
            throw IOException("That website address does not look right")
        }
        try {
            // HttpURLConnection has no PATCH, so it goes as POST with an override the function understands.
            connection.requestMethod = if (method == "PATCH") "POST" else method
            if (method == "PATCH") connection.setRequestProperty("X-HTTP-Method-Override", "PATCH")
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            connection.setRequestProperty("X-Family-Password", password)
            connection.setRequestProperty("Content-Type", "application/json")
            if (body != null) {
                connection.doOutput = true
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = try {
                connection.responseCode
            } catch (e: IOException) {
                throw IOException("Could not reach the website. Check the address and the internet connection.")
            }
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            val json = try { JSONObject(text) } catch (e: Exception) { JSONObject() }
            if (code == 401) throw IOException("The family password is wrong")
            if (code == 404 && !json.has("error")) throw IOException("No reminders service at that website address")
            if (code !in 200..299) throw IOException(json.optString("error").ifEmpty { "The server answered $code" })
            return json
        } finally {
            connection.disconnect()
        }
    }

    /** Every reminder, in order, and how many fit on Dad's screen. */
    fun list(): Listing {
        val json = call("GET", "/reminders")
        val array: JSONArray = json.optJSONArray("reminders") ?: JSONArray()
        val items = (0 until array.length()).map {
            val o = array.getJSONObject(it)
            Item(
                o.getInt("id"), o.optString("text"), o.optString("detail"), o.optString("image"),
                o.optString("status", "active"), o.optDouble("position", 0.0), o.optString("addedBy"),
                o.optString("createdAt"), o.optString("completedAt"),
                o.optString("repeat"), o.optString("prominence", "normal"), o.optBoolean("due", true), o.optString("nextDue"),
            )
        }
        return Listing(items, json.optInt("maxOnScreen", 7), json.optString("today"))
    }

    /**
     * [place]: "top", "middle" or "bottom" of Dad's screen. [critical]: mission critical, which the server only
     * accepts with the [agreement] sentence.
     */
    fun add(
        text: String, detail: String, image: String, addedBy: String, repeat: String = "", place: String = "bottom",
        critical: Boolean = false, agreement: String = "",
    ) {
        call("POST", "/reminders", JSONObject().put("text", text).put("detail", detail)
            .put("image", image).put("addedBy", addedBy).put("repeat", repeat).put("place", place)
            .put("prominence", if (critical) "critical" else "normal").put("agreement", agreement))
    }

    fun change(id: Int, fields: JSONObject) {
        call("PATCH", "/reminders/$id", fields)
    }

    /** Stores a JPEG and returns its web address. */
    fun upload(jpegBase64: String): String =
        call("POST", "/upload", JSONObject().put("data", jpegBase64).put("type", "image/jpeg")).getString("url")
}
