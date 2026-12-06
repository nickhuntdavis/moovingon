package app.remindershome

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors

/** One-off screen for the family: where the reminders come from, and making this the home app. */
class SetupActivity : Activity() {
    private val background = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = Store(this)
        val pad = (20 * resources.displayMetrics.density).toInt()

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            fitsSystemWindows = true
        }
        fun label(text: String, size: Float = 16f) = TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(0xFF1F2933.toInt())
            setPadding(0, pad / 2, 0, pad / 4)
        }

        column.addView(label("Connection setup", 26f))
        column.addView(label("Website address of the family page"))
        val url = EditText(this).apply {
            setText(store.apiUrl)
            hint = "https://your-site.netlify.app"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine()
        }
        column.addView(url)
        column.addView(label("Device key"))
        val key = EditText(this).apply {
            setText(store.deviceKey)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            setSingleLine()
        }
        column.addView(key)

        val result = label("")
        val save = Button(this).apply { text = "Save and test" }
        save.setOnClickListener {
            var address = url.text.toString().trim()
            if (address.isNotEmpty() && !address.startsWith("http")) address = "https://$address"
            store.apiUrl = address
            store.deviceKey = key.text.toString()
            result.text = "Testing…"
            background.execute {
                val message = try {
                    val reminders = Api.fetch(store)
                    store.cached = reminders
                    store.lastSync = System.currentTimeMillis()
                    "Connected. ${reminders.size} reminder(s) found."
                } catch (e: Exception) {
                    "Not connected: ${e.message ?: e.javaClass.simpleName}"
                }
                main.post { result.text = message }
            }
        }
        column.addView(save)
        column.addView(result)

        column.addView(Button(this).apply {
            text = "Choose home app"
            setOnClickListener { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
        })
        column.addView(Button(this).apply {
            text = "Finished"
            setOnClickListener { finish() }
        })
        column.addView(label("To come back here later: hold an empty part of the home screen and choose Reminders connection.", 14f))

        setContentView(
            ScrollView(this).apply { addView(column) },
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
    }

    override fun onDestroy() {
        background.shutdown()
        super.onDestroy()
    }
}
