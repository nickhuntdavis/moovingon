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
        private const val AMBER_SUB = 0xB30D0E11.toInt()   // soft dark text on reminder 1 (any day colour)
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
    private lateinit var doneToday: LinearLayout
    private lateinit var later: LinearLayout
    private lateinit var newRepeatButton: TextView
    private lateinit var summary: TextView

    private var items: List<Item> = emptyList()
    private var maxOnScreen = 7
    private var today = ""
    private var newRepeat = ""
    /** Where a new reminder goes on Dad's screen: "top", "middle" or "bottom". */
    private var newPlace = "bottom"
    private val placeButtons = mutableMapOf<String, TextView>()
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
        doneToday = vertical()
        listBox.addView(doneToday)
        listBox.addView(buildAddForm())
        listBox.addView(heading("On his screen now"))
        summary = text("", 14f, SOFT).apply { setPadding(0, 0, 0, dp(10)) }
        listBox.addView(summary)
        onScreen = vertical()
        listBox.addView(onScreen)
        waiting = vertical()
        listBox.addView(waiting)
        later = vertical()
        listBox.addView(later)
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
        newRepeatButton = button("Repeat: doesn't repeat", primary = false) {
            chooseRepeat(newRepeat) { newRepeat = it; newRepeatButton.text = "Repeat: " + repeatText(it).lowercase(Locale.UK) }
        }
        box.addView(newRepeatButton, gap(box, 10))

        // Top, middle or bottom of his screen: three buttons, the chosen one in amber.
        box.addView(TextView(this).apply {
            text = "Where on his screen"
            textSize = 13f
            setTextColor(SOFT)
        }, gap(box, 14))
        val places = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((place, label) in listOf("top" to "Top", "middle" to "Middle", "bottom" to "Bottom")) {
            val choice = button(label, primary = false) { setPlace(place) }
            placeButtons[place] = choice
            places.addView(choice, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also {
                if (place != "top") it.leftMargin = dp(8)
            })
        }
        box.addView(places, gap(box, 8))
        setPlace("bottom")
        box.addView(button("Add to his screen", primary = true) { addReminder() }, gap(box, 14))
        return box
    }

    private fun setPlace(place: String) {
        newPlace = place
        for ((key, view) in placeButtons) {
            val on = key == place
            view.setTextColor(if (on) AMBER_INK else INK)
            view.background = if (on) rounded(AMBER, null, 18) else rounded(TILE, null, 18)
        }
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
        val repeat = newRepeat
        val place = newPlace
        val where = when (place) { "top" -> "at the top"; "middle" -> "in the middle"; else -> "at the bottom" }
        act("Added $where.") { api ->
            val image = if (photo == null) "" else api.upload(Base64.encodeToString(photo, Base64.NO_WRAP))
            api.add(words, detail, image, settings.name, repeat, place)
            main.post {
                newText.setText(""); newDetail.setText(""); setNewPhoto(null)
                newRepeat = ""; newRepeatButton.text = "Repeat: doesn't repeat"
                setPlace("bottom")
            }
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
                result.onSuccess { listing ->
                    items = listing.items; maxOnScreen = listing.maxOnScreen; today = listing.today
                    render()
                    if (!quiet) say("")
                }.onFailure { say(it.message ?: "Could not update", true) }
            }
        }
    }

    private fun render() {
        // On his screen: active and due now. Repeating ones that have not come round yet (or are done) wait below.
        val active = items.filter { it.status == "active" && it.due }
        val notNow = items.filter { it.status == "active" && !it.due }
        val past = items.filter { it.status != "active" }.sortedByDescending { it.completedAt }

        doneToday.removeAllViews()
        doneToday.addView(heading("Done today").apply { setPadding(0, dp(20), 0, dp(6)) })
        val doneNow = past.filter { it.status == "done" && localDay(it.completedAt) == today }
        if (doneNow.isEmpty()) doneToday.addView(text("Nothing ticked off yet today.", 15f, SOFT).apply { setPadding(0, 0, 0, dp(14)) })
        doneNow.forEach { done ->
            val line = vertical().apply {
                background = rounded(CARD, LINE, 18)
                setPadding(dp(16), dp(12), dp(16), dp(12))
            }
            line.addView(text(done.text, 17f, INK, bold = true))
            line.addView(text("Dad did this at ${clock(done.completedAt)}" +
                (if (done.addedBy.isNotEmpty()) ". Added by ${done.addedBy}" else ""), 13f, GO).apply { setPadding(0, dp(4), 0, 0) })
            doneToday.addView(line, cardGap())
        }

        later.removeAllViews()
        if (notNow.isNotEmpty()) {
            later.addView(heading("Repeating, not showing now"))
            later.addView(text("These come back on his screen by themselves at the time set.", 14f, SOFT).apply { setPadding(0, 0, 0, dp(10)) })
            notNow.forEach { item -> later.addView(activeCard(item, -1, notNow), cardGap()) }
        }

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
                "big" -> rounded(dayColour(), null, 24)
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

    /** Reminder 1 takes today's colour, as on Dad's phone: Monday blue … Sunday violet. */
    private fun dayColour(): Int = when (java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK)) {
        java.util.Calendar.MONDAY -> 0xFF60A5FA
        java.util.Calendar.TUESDAY -> 0xFF4ADE80
        java.util.Calendar.WEDNESDAY -> 0xFFFACC15
        java.util.Calendar.THURSDAY -> 0xFFF472B6
        java.util.Calendar.FRIDAY -> 0xFFFB923C
        java.util.Calendar.SATURDAY -> 0xFFF87171
        else -> 0xFFA78BFA
    }.toInt()

    private fun sizeName(index: Int) = when (index) { 0 -> "large"; in 1..3 -> "medium"; else -> "small" }

    /** [index] -1: a repeating reminder that is not on his screen right now. */
    private fun activeCard(item: Item, index: Int, active: List<Item>): View {
        val onScreenNow = index in 0 until maxOnScreen
        val label = when {
            index < 0 -> "Not showing now"
            onScreenNow -> "${index + 1} · ${sizeName(index)}"
            else -> "Waiting"
        }
        val style = when {
            !onScreenNow -> "quiet"
            index == 0 -> "big"
            else -> "normal"
        }
        val meta = (if (item.repeat.isNotEmpty()) repeatStatus(item) + "\n" else "") +
            "Added" + (if (item.addedBy.isNotEmpty()) " by ${item.addedBy}" else "") +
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
                .setItems(arrayOf("Put back on the list")) { _, _ -> putBack(item) }
                .setNegativeButton("Close", null)
                .show()
        }
    }

    private fun actions(item: Item, index: Int, active: List<Item>) {
        val choices = mutableListOf<Pair<String, () -> Unit>>()
        if (index > 0) choices.add("Move up" to { swap(item, active[index - 1]) })
        if (index >= 0 && index < active.size - 1) choices.add("Move down" to { swap(item, active[index + 1]) })
        if (index > 0) choices.add("Move to the top (large)" to { toTop(item, active) })
        choices.add("Edit the words" to { edit(item) })
        choices.add((if (item.repeat.isEmpty()) "Make it repeat" else "Change the repeat") to {
            chooseRepeat(item.repeat) { rule ->
                act(if (rule.isEmpty()) "It no longer repeats." else "Repeat saved.") {
                    it.change(item.id, JSONObject().put("repeat", rule))
                }
            }
        })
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

    // ---------- Repeating reminders ----------

    private val dayKeys = listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun")
    private val dayNames = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

    /** "daily 08:00" -> "Every day from 08:00", "mon,thu" -> "Mondays and Thursdays". */
    private fun repeatText(rule: String): String {
        val parts = rule.trim().split(Regex("\\s+"))
        if (rule.isBlank()) return "Doesn't repeat"
        val days = if (parts[0] == "daily") "Every day" else {
            val names = parts[0].split(",").mapNotNull { k -> dayKeys.indexOf(k).takeIf { it >= 0 }?.let { dayNames[it] + "s" } }
            if (names.size == 1) names[0] else names.dropLast(1).joinToString(", ") + " and " + names.last()
        }
        return days + (if (parts.size > 1) " from ${parts[1]}" else "")
    }

    /** The rule and whether Dad has done it: "Every day from 08:00 · Done today at 08:14". */
    private fun repeatStatus(item: Item): String {
        val state = when {
            item.completedAt.isNotEmpty() && localDay(item.completedAt) == today -> "Done today at ${clock(item.completedAt)}"
            item.due -> "Not done yet"
            else -> "Back " + dueText(item.nextDue)
        }
        return "Repeats: ${repeatText(item.repeat)} · $state"
    }

    /** "2030-08-15 15:00" -> "today at 15:00", "tomorrow", "Thursday at 15:00". */
    private fun dueText(local: String): String = try {
        val (day, time) = local.split(" ")
        val date = java.time.LocalDate.parse(day)
        val days = java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.parse(today), date)
        val name = when (days) {
            0L -> "today"
            1L -> "tomorrow"
            else -> date.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, Locale.UK)
        }
        name + if (time != "00:00") " at $time" else ""
    } catch (e: Exception) {
        "later"
    }

    private fun localDay(iso: String): String = try {
        Instant.parse(iso).atZone(ZoneId.systemDefault()).toLocalDate().toString()
    } catch (e: Exception) {
        ""
    }

    private fun clock(iso: String): String = try {
        Instant.parse(iso).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm", Locale.UK))
    } catch (e: Exception) {
        ""
    }

    /** Doesn't repeat / every day / certain days, then an optional time to show it from. */
    private fun chooseRepeat(current: String, onChosen: (String) -> Unit) {
        val options = arrayOf("Doesn't repeat", "Every day", "Certain days…")
        AlertDialog.Builder(this)
            .setTitle("Repeat")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> onChosen("")
                    1 -> chooseTime("daily", current, onChosen)
                    2 -> {
                        val picked = BooleanArray(7) { i -> current.split(" ")[0].split(",").contains(dayKeys[i]) }
                        AlertDialog.Builder(this)
                            .setTitle("Which days?")
                            .setMultiChoiceItems(dayNames.toTypedArray(), picked) { _, i, on -> picked[i] = on }
                            .setPositiveButton("Next") { _, _ ->
                                val days = dayKeys.filterIndexed { i, _ -> picked[i] }
                                if (days.isEmpty()) say("Tick at least one day.", true)
                                else chooseTime(if (days.size == 7) "daily" else days.joinToString(","), current, onChosen)
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun chooseTime(days: String, current: String, onChosen: (String) -> Unit) {
        AlertDialog.Builder(this)
            .setTitle("Show it from a set time?")
            .setMessage("For example, tablets from 08:00. With any time, it shows from the start of the day.")
            .setPositiveButton("Choose a time") { _, _ ->
                val old = current.split(" ").getOrNull(1)?.split(":")
                android.app.TimePickerDialog(this, { _, hour, minute ->
                    onChosen(String.format(Locale.UK, "%s %02d:%02d", days, hour, minute))
                }, old?.getOrNull(0)?.toIntOrNull() ?: 8, old?.getOrNull(1)?.toIntOrNull() ?: 0, true).show()
            }
            .setNegativeButton("Any time") { _, _ -> onChosen(days) }
            .show()
    }

    /**
     * A ticked-off time round of a repeating reminder is logged as its own row. Putting that back undoes the tick
     * (the repeating one shows again, in its place) instead of making a second copy.
     */
    private fun putBack(item: Item) {
        val repeating = items.firstOrNull {
            it.status == "active" && it.repeat.isNotEmpty() && it.text == item.text && it.completedAt == item.completedAt
        }
        act("Back on the list.") { api ->
            if (repeating == null) {
                api.change(item.id, JSONObject().put("status", "active"))
            } else {
                api.change(repeating.id, JSONObject().put("status", "active").put("position", repeating.position))
                api.change(item.id, JSONObject().put("status", "removed"))
            }
        }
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
