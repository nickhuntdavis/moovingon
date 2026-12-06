package app.remindershome.family

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors

/**
 * The family's app: add reminders to Dad's home screen, change their order, edit them, add photos, take them
 * off, and see what he has done. It does the same as the family web page, through the same API.
 */
class MainActivity : Activity() {
    companion object {
        // The launcher's palette, so both apps look like one family.
        private const val BG = 0xFF0D0E11.toInt()
        private const val INK = 0xFFF3F4F6.toInt()        // main text
        private const val BODY = 0xFFC9CDD4.toInt()       // detail text
        private const val SOFT = 0xFF8C93A0.toInt()       // muted text
        private const val LINE = 0xFF262930.toInt()
        private const val CARD = 0xFF17191E.toInt()       // surface
        private const val TILE = 0xFF22252C.toInt()       // photo placeholder, fields
        private const val AMBER = 0xFFF6C445.toInt()      // reminder 1, main buttons
        private const val AMBER_INK = 0xFF1A1405.toInt()
        private const val AMBER_SUB = 0xFF4A3B08.toInt()
        private const val GO = 0xFF34D399.toInt()         // done, success
        private const val STOP = 0xFFF87171.toInt()
        private const val PICK_NEW_PHOTO = 1
        private const val PICK_PHOTO_FOR = 2
        private const val HISTORY_SHOWN = 30
    }

    private val work = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var settings: Settings

    private lateinit var message: TextView
    private lateinit var connectBox: LinearLayout
    private lateinit var listBox: LinearLayout
    private lateinit var newText: EditText
    private lateinit var newDetail: EditText
    private lateinit var newPreview: ImageView
    private lateinit var newPhotoButton: TextView
    private lateinit var onScreen: LinearLayout
    private lateinit var waiting: LinearLayout
    private lateinit var history: LinearLayout
    private lateinit var summary: TextView

    private var items: List<Item> = emptyList()
    private var maxOnScreen = 7
    private var newPhoto: ByteArray? = null
    private var photoFor: Item? = null
    private var busy = false

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(this)

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(40))
        }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val titles = vertical()
        titles.addView(eyebrow("Family"))
        titles.addView(text("Dad's reminders", 28f, INK, bold = true).apply { letterSpacing = -0.01f })
        top.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(link("Refresh") { load() })
        top.addView(link("Settings") { showConnect(!connectBox.isShown) })
        column.addView(top)

        message = text("", 15f, GO).apply { visibility = View.GONE; setPadding(0, dp(8), 0, 0) }
        column.addView(message)

        connectBox = buildConnect()
        column.addView(connectBox)

        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        listBox.addView(buildAddForm())
        listBox.addView(heading("On his screen now"))
        summary = text("", 14f, SOFT).apply { setPadding(0, 0, 0, dp(10)) }
        listBox.addView(summary)
        onScreen = vertical()
        listBox.addView(onScreen)
        waiting = vertical()
        listBox.addView(waiting)
        history = vertical()
        listBox.addView(history)
        column.addView(listBox)

        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            setBackgroundColor(BG)
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(column)
        })
        showConnect(!settings.isConnected)
        handleShare(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    override fun onResume() {
        super.onResume()
        if (settings.isConnected) load()
    }

    override fun onDestroy() {
        work.shutdown()
        super.onDestroy()
    }

    // ---------- Small building blocks ----------

    private fun vertical() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) typeface = medium
    }

    /** Small amber capitals above a section, as in the launcher's panels. */
    private fun eyebrow(value: String) = text(value.uppercase(Locale.UK), 12f, AMBER, bold = true).apply {
        letterSpacing = 0.12f
    }

    private fun heading(value: String) = text(value, 20f, INK, bold = true).apply { setPadding(0, dp(28), 0, dp(6)) }

    private fun rounded(fill: Int, stroke: Int? = null, radius: Int = 20) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }

    private fun link(label: String, action: () -> Unit) = text(label, 15f, AMBER, bold = true).apply {
        setPadding(dp(12), dp(10), dp(4), dp(10))
        setOnClickListener { action() }
    }

    private fun button(label: String, primary: Boolean, action: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 16f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setTextColor(if (primary) AMBER_INK else INK)
        background = if (primary) rounded(AMBER, null, 18) else rounded(TILE, null, 18)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        setOnClickListener { action() }
    }

    private fun field(hint: String, type: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) =
        EditText(this).apply {
            this.hint = hint
            inputType = type
            // Android switches password boxes to a typewriter font; keep the normal one.
            typeface = Typeface.DEFAULT
            textSize = 17f
            setTextColor(INK)
            setHintTextColor(SOFT)
            background = rounded(TILE, null, 14)
            setPadding(dp(14), dp(13), dp(14), dp(13))
        }

    private fun gap(view: View, top: Int) = LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(top) }

    private fun say(value: String, error: Boolean = false) {
        message.text = value
        message.setTextColor(if (error) STOP else GO)
        message.visibility = if (value.isEmpty()) View.GONE else View.VISIBLE
    }

    /** Runs [task] off the main thread, then reloads the list and shows [done] (or the error). */
    private fun act(done: String, task: (Api) -> Unit) {
        if (busy) return
        busy = true
        say("Saving…")
        val api = Api(settings.site, settings.password)
        work.execute {
            val error = try { task(api); null } catch (e: Exception) { e.message ?: "Something went wrong" }
            main.post {
                busy = false
                if (error != null) say(error, true) else { say(done); load(quiet = true) }
            }
        }
    }

    // ---------- Connecting ----------

    private fun buildConnect(): LinearLayout {
        val box = vertical().apply {
            background = rounded(CARD, LINE, 24)
            setPadding(dp(18), dp(16), dp(18), dp(18))
        }
        val lp = gap(box, 14)
        box.addView(eyebrow("Settings"))
        box.addView(text("Connect", 22f, INK, bold = true).apply { setPadding(0, dp(6), 0, 0) })
        box.addView(text("Use the same details as the family web page.", 14f, SOFT).apply { setPadding(0, dp(4), 0, 0) })
        val site = field("Website address, e.g. my-site.netlify.app", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        val name = field("Your name (shown to Dad as who added it)", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        val password = field("Family password", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        site.setText(settings.site); name.setText(settings.name); password.setText(settings.password)
        box.addView(site, gap(box, 12)); box.addView(name, gap(box, 10)); box.addView(password, gap(box, 10))
        box.addView(button("Connect", primary = true) {
            val address = Settings.cleanSite(site.text.toString())
            val who = name.text.toString().trim()
            val secret = password.text.toString()
            if (address.isEmpty() || who.isEmpty() || secret.isEmpty()) {
                say("Fill in all three boxes.", true); return@button
            }
            say("Connecting…")
            work.execute {
                val error = try { Api(address, secret).list(); null } catch (e: Exception) { e.message }
                main.post {
                    if (error != null) { say(error, true); return@post }
                    settings.site = address; settings.name = who; settings.password = secret
                    say("Connected.")
                    showConnect(false)
                    load(quiet = true)
                }
            }
        }, lp)
        return box
    }

    private fun showConnect(show: Boolean) {
        connectBox.visibility = if (show) View.VISIBLE else View.GONE
        listBox.visibility = if (settings.isConnected) View.VISIBLE else View.GONE
        (connectBox.layoutParams as? LinearLayout.LayoutParams)?.topMargin = dp(12)
    }

    // ---------- Adding a reminder ----------

    private fun buildAddForm(): LinearLayout {
        val box = vertical().apply {
            background = rounded(CARD, LINE, 24)
            setPadding(dp(18), dp(16), dp(18), dp(18))
        }
        box.addView(eyebrow("New reminder"))
        box.addView(text("What should Dad see?", 22f, INK, bold = true).apply { setPadding(0, dp(6), 0, 0) })
        newText = field("What should he see? e.g. Take your tablets")
        box.addView(newText, gap(box, 12))
        newDetail = field("More detail (optional). The first line shows on his card.",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE)
        newDetail.minLines = 2
        box.addView(newDetail, gap(box, 10))
        newPreview = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = rounded(TILE, null, 16)
            clipToOutline = true
            visibility = View.GONE
        }
        box.addView(newPreview, LinearLayout.LayoutParams(-1, dp(180)).also { it.topMargin = dp(10) })
        newPhotoButton = button("Add a photo", primary = false) {
            if (newPhoto != null) setNewPhoto(null) else pickPhoto(PICK_NEW_PHOTO)
        }
        box.addView(newPhotoButton, gap(box, 10))
        box.addView(button("Add to his screen", primary = true) { addReminder() }, gap(box, 10))
        return box
    }

    private fun setNewPhoto(bytes: ByteArray?) {
        newPhoto = bytes
        if (bytes == null) {
            newPreview.visibility = View.GONE
            newPreview.setImageDrawable(null)
            newPhotoButton.text = "Add a photo"
        } else {
            newPreview.setImageBitmap(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
            newPreview.visibility = View.VISIBLE
            newPhotoButton.text = "Remove the photo"
        }
    }

    private fun addReminder() {
        val words = newText.text.toString().trim()
        if (words.isEmpty()) { say("Write what he should see first.", true); return }
        val detail = newDetail.text.toString().trim()
        val photo = newPhoto
        act("Added. It is on the end of the list.") { api ->
            val image = if (photo == null) "" else api.upload(Base64.encodeToString(photo, Base64.NO_WRAP))
            api.add(words, detail, image, settings.name)
            main.post { newText.setText(""); newDetail.setText(""); setNewPhoto(null) }
        }
    }

    /** Another app shared a photo or some text: start a new reminder with it. */
    private fun handleShare(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        intent.getStringExtra(Intent.EXTRA_TEXT)?.let { shared ->
            val lines = shared.trim().lines()
            newText.setText(lines.first().take(120))
            if (lines.size > 1) newDetail.setText(lines.drop(1).joinToString("\n").trim())
        }
        @Suppress("DEPRECATION")
        (intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))?.let { readNewPhoto(it) }
        say(if (settings.isConnected) "Finish the reminder below, then tap Add to his screen." else "Connect first.")
    }

    // ---------- Photos ----------

    private fun pickPhoto(request: Int) {
        val pick = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        startActivityForResult(Intent.createChooser(pick, "Choose a photo"), request)
    }

    private fun readNewPhoto(uri: Uri) {
        say("Getting the photo ready…")
        work.execute {
            val bytes = try { Photos.shrink(this, uri) } catch (e: Exception) { null }
            main.post {
                if (bytes == null) say("That photo could not be used. Try a different one.", true)
                else { setNewPhoto(bytes); say("") }
            }
        }
    }

    @Deprecated("Activity result API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        when (requestCode) {
            PICK_NEW_PHOTO -> readNewPhoto(uri)
            PICK_PHOTO_FOR -> {
                val item = photoFor ?: return
                act("Photo saved.") { api ->
                    val bytes = Photos.shrink(this, uri) ?: throw java.io.IOException("That photo could not be used")
                    val url = api.upload(Base64.encodeToString(bytes, Base64.NO_WRAP))
                    api.change(item.id, JSONObject().put("image", url))
                }
            }
        }
    }

    // ---------- The list ----------

    private fun load(quiet: Boolean = false) {
        if (!settings.isConnected) return
        if (!quiet) say("Updating…")
        val api = Api(settings.site, settings.password)
        work.execute {
            val result = try { Result.success(api.list()) } catch (e: Exception) { Result.failure(e) }
            main.post {
                result.onSuccess { (list, max) ->
                    items = list; maxOnScreen = max
                    render()
                    if (!quiet) say("")
                }.onFailure { say(it.message ?: "Could not update", true) }
            }
        }
    }

    private fun render() {
        val active = items.filter { it.status == "active" }
        val past = items.filter { it.status != "active" }.sortedByDescending { it.completedAt }

        val shown = minOf(active.size, maxOnScreen)
        summary.text = "$shown of $maxOnScreen in use. Order sets size: 1 is large, 2 to 4 medium, 5 to 7 small. " +
            "Tap a reminder to move, edit or remove it."
        onScreen.removeAllViews()
        if (active.isEmpty()) onScreen.addView(text("Nothing on his screen.", 15f, SOFT))
        active.take(maxOnScreen).forEachIndexed { index, item -> onScreen.addView(activeCard(item, index, active), cardGap()) }

        waiting.removeAllViews()
        val queue = active.drop(maxOnScreen)
        if (queue.isNotEmpty()) {
            waiting.addView(heading("Waiting (shown when a space frees up)"))
            queue.forEachIndexed { i, item -> waiting.addView(activeCard(item, maxOnScreen + i, active), cardGap()) }
        }

        history.removeAllViews()
        history.addView(heading("History"))
        if (past.isEmpty()) history.addView(text("Nothing done yet.", 15f, SOFT))
        past.take(HISTORY_SHOWN).forEach { history.addView(historyCard(it), cardGap()) }
    }

    private fun cardGap() = LinearLayout.LayoutParams(-1, -2).also { it.bottomMargin = dp(10) }

    /** A reminder card styled like the launcher's: amber for reminder 1, dark for 2 to 7, outlined when not on screen. */
    private fun card(item: Item, label: String, style: String, meta: String, onTap: () -> Unit): View {
        val big = style == "big"
        val title = if (big) AMBER_INK else if (style == "quiet") BODY else INK
        val sub = if (big) AMBER_SUB else SOFT
        val box = vertical().apply {
            background = when (style) {
                "big" -> rounded(AMBER, null, 24)
                "quiet" -> rounded(Color.TRANSPARENT, LINE, 18)
                else -> rounded(CARD, LINE, 20)
            }
            setPadding(dp(16), dp(14), dp(16), dp(16))
            setOnClickListener { onTap() }
        }
        if (label.isNotEmpty()) box.addView(text(label.uppercase(Locale.UK), 11f, if (big) AMBER_SUB else AMBER, bold = true)
            .apply { letterSpacing = 0.12f })
        if (item.image.isNotEmpty()) {
            val photo = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = rounded(TILE, null, 16)
                clipToOutline = true
            }
            Photos.show(item.image, photo)
            box.addView(photo, LinearLayout.LayoutParams(-1, dp(150)).also { it.topMargin = dp(10) })
        }
        box.addView(text(item.text, if (big) 22f else 18f, title, bold = true).apply { setPadding(0, dp(8), 0, 0) })
        if (item.detail.isNotEmpty()) box.addView(text(item.detail, 15f, if (big) AMBER_SUB else BODY).apply {
            setPadding(0, dp(4), 0, 0); setLineSpacing(0f, 1.2f)
        })
        box.addView(text(meta, 13f, sub).apply { setPadding(0, dp(8), 0, 0) })
        return box
    }

    private fun sizeName(index: Int) = when (index) { 0 -> "large"; in 1..3 -> "medium"; else -> "small" }

    private fun activeCard(item: Item, index: Int, active: List<Item>): View {
        val onScreenNow = index < maxOnScreen
        val label = if (onScreenNow) "${index + 1} · ${sizeName(index)}" else "Waiting"
        val style = when {
            !onScreenNow -> "quiet"
            index == 0 -> "big"
            else -> "normal"
        }
        val meta = "Added" + (if (item.addedBy.isNotEmpty()) " by ${item.addedBy}" else "") +
            (if (item.createdAt.isNotEmpty()) " on ${whenText(item.createdAt)}" else "")
        return card(item, label, style, meta) { actions(item, index, active) }
    }

    private fun historyCard(item: Item): View {
        val what = if (item.status == "done") "Dad marked this done" else "Taken off by the family"
        val meta = what + (if (item.completedAt.isNotEmpty()) " on ${whenText(item.completedAt)}" else "") +
            (if (item.addedBy.isNotEmpty()) ". Added by ${item.addedBy}" else "")
        return card(item, if (item.status == "done") "Done" else "Taken off", "quiet", meta) {
            AlertDialog.Builder(this)
                .setTitle(item.text)
                .setItems(arrayOf("Put back on the list")) { _, _ ->
                    act("Back on the list, at the end.") { it.change(item.id, JSONObject().put("status", "active")) }
                }
                .setNegativeButton("Close", null)
                .show()
        }
    }

    private fun actions(item: Item, index: Int, active: List<Item>) {
        val choices = mutableListOf<Pair<String, () -> Unit>>()
        if (index > 0) choices.add("Move up" to { swap(item, active[index - 1]) })
        if (index < active.size - 1) choices.add("Move down" to { swap(item, active[index + 1]) })
        if (index > 0) choices.add("Move to the top (large)" to { toTop(item, active) })
        choices.add("Edit the words" to { edit(item) })
        choices.add((if (item.image.isEmpty()) "Add a photo" else "Change the photo") to {
            photoFor = item; pickPhoto(PICK_PHOTO_FOR)
        })
        if (item.image.isNotEmpty()) choices.add("Remove the photo" to {
            confirm("Remove the photo from \"${item.text}\"?", "Remove") {
                act("Photo removed.") { it.change(item.id, JSONObject().put("image", "")) }
            }
        })
        choices.add("Take off his screen" to {
            confirm("Take \"${item.text}\" off his screen? It moves to History, where you can put it back.", "Take off") {
                act("Taken off his screen.") { it.change(item.id, JSONObject().put("status", "removed")) }
            }
        })
        AlertDialog.Builder(this)
            .setTitle(item.text)
            .setItems(choices.map { it.first }.toTypedArray()) { _, which -> choices[which].second() }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun swap(a: Item, b: Item) = act("Moved.") { api ->
        api.change(a.id, JSONObject().put("position", b.position))
        api.change(b.id, JSONObject().put("position", a.position))
    }

    private fun toTop(item: Item, active: List<Item>) = act("Moved to the top.") { api ->
        api.change(item.id, JSONObject().put("position", active.first().position - 1))
    }

    private fun edit(item: Item) {
        val box = vertical().apply { setPadding(dp(20), dp(8), dp(20), 0) }
        val words = field("What should he see?").apply { setText(item.text) }
        val detail = field("More detail (optional)",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE)
            .apply { setText(item.detail); minLines = 2 }
        box.addView(words, gap(box, 0)); box.addView(detail, gap(box, 10))
        AlertDialog.Builder(this)
            .setTitle("Edit reminder")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val newWords = words.text.toString().trim()
                if (newWords.isEmpty()) { say("A reminder needs some words.", true); return@setPositiveButton }
                act("Saved.") {
                    it.change(item.id, JSONObject().put("text", newWords).put("detail", detail.text.toString().trim()))
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirm(question: String, yes: String, action: () -> Unit) {
        AlertDialog.Builder(this)
            .setMessage(question)
            .setPositiveButton(yes) { _, _ -> action() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun whenText(iso: String): String = try {
        Instant.parse(iso).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("EEE d MMM 'at' HH:mm", Locale.UK))
    } catch (e: Exception) {
        iso
    }
}
