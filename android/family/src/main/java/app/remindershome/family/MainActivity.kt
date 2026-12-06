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
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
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
        private const val CRITICAL = 0xFFDC2626.toInt()     // mission critical
        private const val CRITICAL_SUB = 0xFFFFE4E6.toInt()
        private const val AGREEMENT = "this is mission critical and more important than anything else by far"
        private const val REFRESH_MILLIS = 60_000L
        private const val PICK_NEW_PHOTO = 1
        private const val PICK_PHOTO_FOR = 2
        private const val HISTORY_SHOWN = 30
    }

    private val work = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var settings: Settings

    private lateinit var message: TextView
    private lateinit var whoLine: TextView
    private lateinit var newButton: TextView
    private lateinit var addForm: LinearLayout
    private lateinit var criticalButton: TextView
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
    private lateinit var newDayButton: TextView
    private lateinit var summary: TextView

    private var items: List<Item> = emptyList()
    private var maxOnScreen = 7
    private var today = ""
    private var newShowFrom = ""
    /** Where a new reminder goes on Dad's screen: "top", "middle" or "bottom". */
    private var newPlace = "bottom"
    private val placeButtons = mutableMapOf<String, TextView>()
    private var newPhoto: ByteArray? = null
    private var photoFor: Item? = null
    private var busy = false
    private var newCritical = false
    private var historyOpen = false
    private val hideMessage = Runnable { message.visibility = View.GONE }
    private val refresh = object : Runnable {
        override fun run() {
            if (!busy) load(quiet = true)
            main.postDelayed(this, REFRESH_MILLIS)
        }
    }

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
        whoLine = text("", 13f, SOFT).apply { setPadding(0, dp(4), 0, 0) }
        titles.addView(whoLine)
        top.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(link("Refresh") { load() })
        top.addView(link("Settings") { showConnect(!connectBox.isShown) })
        column.addView(top)

        connectBox = buildConnect()
        column.addView(connectBox)

        // Most used first: add a reminder, see his screen, see what he has done. The rest below.
        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        newButton = button("+  New reminder", primary = true) { openAddForm(true) }
        listBox.addView(newButton, gap(listBox, 18))
        addForm = buildAddForm()
        listBox.addView(addForm, gap(listBox, 18))
        listBox.addView(heading("On his screen now"))
        summary = text("", 14f, SOFT).apply { setPadding(0, 0, 0, dp(10)) }
        listBox.addView(summary)
        onScreen = vertical()
        listBox.addView(onScreen)
        doneToday = vertical()
        listBox.addView(doneToday)
        waiting = vertical()
        listBox.addView(waiting)
        later = vertical()
        listBox.addView(later)
        history = vertical()
        listBox.addView(history)
        column.addView(listBox)

        // Messages float at the bottom of the screen, so they are seen wherever you have scrolled to.
        val root = FrameLayout(this).apply {
            fitsSystemWindows = true
            setBackgroundColor(BG)
        }
        root.addView(ScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(column)
        })
        message = text("", 15f, INK, bold = true).apply {
            visibility = View.GONE
            setPadding(dp(18), dp(14), dp(18), dp(14))
            elevation = dp(8).toFloat()
            setOnClickListener { visibility = View.GONE }
        }
        root.addView(message, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            setMargins(dp(16), 0, dp(16), dp(20))
        })
        setContentView(root)
        openAddForm(false)
        updateWho()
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
        // Keeps "Done today" and his screen up to date while the app is open.
        main.removeCallbacks(refresh)
        main.postDelayed(refresh, REFRESH_MILLIS)
    }

    override fun onPause() {
        main.removeCallbacks(refresh)
        super.onPause()
    }

    private fun updateWho() {
        whoLine.text = if (settings.isConnected)
            "Connected as ${settings.name.ifEmpty { "family" }} · ${settings.site.removePrefix("https://")}"
        else "Not connected yet"
    }

    /** The add form is folded away behind "New reminder" until it is needed. */
    private fun openAddForm(open: Boolean) {
        addForm.visibility = if (open) View.VISIBLE else View.GONE
        newButton.visibility = if (open) View.GONE else View.VISIBLE
        if (open) newText.requestFocus()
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

    /** Shows a message in the bar at the bottom. Finished messages fade after a few seconds; errors stay. */
    private fun say(value: String, error: Boolean = false) {
        main.removeCallbacks(hideMessage)
        message.text = value
        message.setTextColor(if (error) STOP else INK)
        message.background = rounded(if (error) 0xFF3A1D20.toInt() else 0xFF1F2A25.toInt(), if (error) STOP else GO, 16)
        message.visibility = if (value.isEmpty()) View.GONE else View.VISIBLE
        if (value.isNotEmpty() && !error && !value.endsWith("…")) main.postDelayed(hideMessage, 3500)
    }

    /** Runs [task] off the main thread, then reloads the list and shows [done] (or the error). */
    private fun act(done: String, task: (Api) -> Unit) {
        if (busy) { say("Still saving, one moment…"); return }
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
                    updateWho()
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
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(eyebrow("New reminder"), LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(link("Cancel") { openAddForm(false) })
        box.addView(header)
        box.addView(text("What should Dad see?", 22f, INK, bold = true).apply { setPadding(0, dp(2), 0, 0) })
        newText = field("e.g. Take your tablets")
        box.addView(newText, gap(box, 12))
        box.addView(fieldLabel("More detail (optional: the first line shows on his card)"), gap(box, 12))
        newDetail = field("e.g. They are in the blue box by the kettle",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE)
        newDetail.minLines = 2
        box.addView(newDetail, gap(box, 6))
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
        box.addView(fieldLabel("When should he see it?"), gap(box, 16))
        newDayButton = button("Now", primary = false) {
            chooseDay(newShowFrom) { newShowFrom = it; newDayButton.text = if (it.isEmpty()) "Now" else "From " + dayText(it) }
        }
        box.addView(newDayButton, gap(box, 6))

        // Top, middle or bottom of his screen: three buttons, the chosen one in amber.
        box.addView(fieldLabel("Where on his screen"), gap(box, 16))
        val places = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((place, label) in listOf("top" to "Top", "middle" to "Middle", "bottom" to "Bottom")) {
            val choice = button(label, primary = false) { setPlace(place) }
            placeButtons[place] = choice
            places.addView(choice, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also {
                if (place != "top") it.leftMargin = dp(8)
            })
        }
        box.addView(places, gap(box, 8))
        criticalButton = button("Mission critical…", primary = false) {
            if (newCritical) setCritical(false) else agreeCritical { setCritical(true) }
        }
        box.addView(criticalButton, gap(box, 8))
        setPlace("bottom")
        setCritical(false)
        box.addView(button("Add to his screen", primary = true) { addReminder() }, gap(box, 14))
        return box
    }

    private fun fieldLabel(value: String) = text(value, 13f, SOFT)

    /** Mission critical takes the place of Top / Middle / Bottom: it always goes first and takes over his screen. */
    private fun setCritical(on: Boolean) {
        newCritical = on
        criticalButton.text = if (on) "MISSION CRITICAL  ·  tap to undo" else "Mission critical…"
        criticalButton.setTextColor(if (on) Color.WHITE else STOP)
        criticalButton.background = if (on) rounded(CRITICAL, null, 18) else rounded(TILE, STOP, 18)
        placeButtons.values.forEach { it.alpha = if (on) 0.35f else 1f; it.isEnabled = !on }
    }

    /**
     * Before anything becomes mission critical, the person must tick that it is mission critical and more
     * important than anything else by far. The button stays off until they do.
     */
    private fun agreeCritical(onAgreed: () -> Unit) {
        val box = vertical().apply { setPadding(dp(22), dp(8), dp(22), 0) }
        box.addView(text("It turns bright red, glows and takes over almost all of Dad's reminders, above everything else.",
            15f, BODY).apply { setLineSpacing(0f, 1.25f) })
        val tick = CheckBox(this).apply {
            text = "This is mission critical and more important than anything else by far"
            textSize = 16f
            setTextColor(INK)
            buttonTintList = android.content.res.ColorStateList.valueOf(STOP)
        }
        box.addView(tick, gap(box, 14))
        val dialog = AlertDialog.Builder(this)
            .setTitle("Make it MISSION CRITICAL?")
            .setView(box)
            .setPositiveButton("Make it mission critical") { _, _ -> onAgreed() }
            .setNegativeButton("Cancel", null)
            .show()
        val yes = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        yes.isEnabled = false
        tick.setOnCheckedChangeListener { _, checked -> yes.isEnabled = checked }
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
        val showFrom = newShowFrom
        val place = newPlace
        val critical = newCritical
        val where = when {
            critical -> "as MISSION CRITICAL"
            place == "top" -> "at the top"
            place == "middle" -> "in the middle"
            else -> "at the bottom"
        }
        act("Added $where" + (if (showFrom.isEmpty()) "." else ". He sees it from ${dayText(showFrom)}.")) { api ->
            val image = if (photo == null) "" else api.upload(Base64.encodeToString(photo, Base64.NO_WRAP))
            api.add(words, detail, image, settings.name, showFrom, place, critical, if (critical) AGREEMENT else "")
            main.post {
                newText.setText(""); newDetail.setText(""); setNewPhoto(null)
                newShowFrom = ""; newDayButton.text = "Now"
                setPlace("bottom"); setCritical(false); openAddForm(false)
            }
        }
    }

    /** Another app shared a photo or some text: start a new reminder with it. */
    private fun handleShare(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        intent.getStringExtra(Intent.EXTRA_TEXT)?.let { shared ->
            val lines = shared.trim().lines()
            openAddForm(true)
            newText.setText(lines.first().take(120))
            if (lines.size > 1) newDetail.setText(lines.drop(1).joinToString("\n").trim())
        }
        @Suppress("DEPRECATION")
        (intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))?.let { openAddForm(true); readNewPhoto(it) }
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
        // On his screen: active, and its day (if one was chosen) has come. The others wait below for their day.
        val due = items.filter { it.status == "active" && it.due }
        // Mission critical ones always come first, as on his phone.
        val active = due.filter { it.isCritical } + due.filter { !it.isCritical }
        val notNow = items.filter { it.status == "active" && !it.due }.sortedBy { it.showFrom }
        val past = items.filter { it.status != "active" }.sortedByDescending { it.completedAt }

        doneToday.removeAllViews()
        doneToday.addView(heading("Done today"))
        val doneNow = past.filter { it.status == "done" && localDay(it.completedAt) == today }
        if (doneNow.isEmpty()) doneToday.addView(text("Nothing ticked off yet today.", 15f, SOFT))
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
            later.addView(heading("Waiting for their day"))
            later.addView(text("These appear on his screen by themselves on the day chosen.", 14f, SOFT).apply { setPadding(0, 0, 0, dp(10)) })
            notNow.forEach { item -> later.addView(activeCard(item, -1, notNow), cardGap()) }
        }

        val shown = minOf(active.size, maxOnScreen)
        summary.text = "$shown of $maxOnScreen in use. Order sets size: 1 and 2 are large (each in its own colour), 3 and 4 medium, 5 to 7 small. " +
            "Use the arrows to reorder, or tap a reminder for more."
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
        val historyTop = LinearLayout(this).apply { gravity = Gravity.BOTTOM }
        historyTop.addView(heading("History"), LinearLayout.LayoutParams(0, -2, 1f))
        if (past.isNotEmpty()) historyTop.addView(link(if (historyOpen) "Hide" else "Show (${minOf(past.size, HISTORY_SHOWN)})") {
            historyOpen = !historyOpen; render()
        })
        history.addView(historyTop)
        if (past.isEmpty()) history.addView(text("Nothing done yet.", 15f, SOFT))
        if (historyOpen) past.take(HISTORY_SHOWN).forEach { history.addView(historyCard(it), cardGap()) }
    }

    private fun cardGap() = LinearLayout.LayoutParams(-1, -2).also { it.bottomMargin = dp(10) }

    /**
     * A reminder card styled like the launcher's: its own colour for each of reminders 1 and 2, red for mission critical, dark for
     * 2 to 7, outlined when not on screen. [up] and [down] add arrow buttons for quick reordering.
     */
    private fun card(
        item: Item, label: String, style: String, meta: String,
        up: (() -> Unit)? = null, down: (() -> Unit)? = null, onTap: () -> Unit,
    ): View {
        val big = style == "big" || style == "big2"
        val critical = style == "critical"
        val title = when { critical -> Color.WHITE; big -> AMBER_INK; style == "quiet" -> BODY; else -> INK }
        val sub = when { critical -> CRITICAL_SUB; big -> AMBER_SUB; else -> SOFT }
        val box = vertical().apply {
            background = when (style) {
                "critical" -> GradientDrawable().apply { setColor(CRITICAL); cornerRadius = dp(24).toFloat(); setStroke(dp(2), 0xFFFCA5A5.toInt()) }
                "big" -> rounded(dayColour(), null, 24)
                "big2" -> rounded(dayColour(3), null, 24)
                "quiet" -> rounded(Color.TRANSPARENT, LINE, 18)
                else -> rounded(CARD, LINE, 20)
            }
            setPadding(dp(16), dp(12), dp(12), dp(14))
            setOnClickListener { onTap() }
        }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(text(label.uppercase(Locale.UK), 11f, if (critical) CRITICAL_SUB else if (big) AMBER_SUB else AMBER, bold = true)
            .apply { letterSpacing = 0.12f }, LinearLayout.LayoutParams(0, -2, 1f))
        fun arrow(symbol: String, action: (() -> Unit)?) {
            if (action == null) return
            top.addView(text(symbol, 18f, if (big) AMBER_INK else if (critical) Color.WHITE else INK, bold = true).apply {
                gravity = Gravity.CENTER
                background = rounded(if (big || critical) 0x22000000 else TILE, null, 12)
                setOnClickListener { action() }
            }, LinearLayout.LayoutParams(dp(40), dp(36)).also { it.leftMargin = dp(6) })
        }
        arrow("↑", up)
        arrow("↓", down)
        box.addView(top)

        val row = LinearLayout(this).apply { gravity = Gravity.TOP }
        val words = vertical()
        words.addView(text(item.text, if (big || critical) 21f else 17f, title, bold = true).apply { setPadding(0, dp(6), 0, 0) })
        if (item.detail.isNotEmpty()) words.addView(text(item.detail, 14f, if (big) AMBER_SUB else if (critical) CRITICAL_SUB else BODY).apply {
            setPadding(0, dp(4), 0, 0); setLineSpacing(0f, 1.2f)
            maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
        })
        words.addView(text(meta, 12f, sub).apply { setPadding(0, dp(8), 0, 0) })
        row.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        if (item.image.isNotEmpty()) {
            val photo = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = rounded(TILE, null, 14)
                clipToOutline = true
            }
            Photos.show(item.image, photo)
            row.addView(photo, LinearLayout.LayoutParams(dp(68), dp(68)).also { it.leftMargin = dp(12); it.topMargin = dp(8) })
        }
        box.addView(row)
        return box
    }

    /**
     * As on Dad's phone: reminder 1 takes today's colour (Monday blue … Sunday violet), reminder 2 the colour of the
     * day [ahead] = 3 days on, so the two large ones never look alike.
     */
    private fun dayColour(ahead: Int = 0): Int = when (java.util.Calendar.getInstance()
        .apply { add(java.util.Calendar.DAY_OF_MONTH, ahead) }.get(java.util.Calendar.DAY_OF_WEEK)) {
        java.util.Calendar.MONDAY -> 0xFF60A5FA
        java.util.Calendar.TUESDAY -> 0xFF4ADE80
        java.util.Calendar.WEDNESDAY -> 0xFFFACC15
        java.util.Calendar.THURSDAY -> 0xFFF472B6
        java.util.Calendar.FRIDAY -> 0xFFFB923C
        java.util.Calendar.SATURDAY -> 0xFFF87171
        else -> 0xFFA78BFA
    }.toInt()

    private fun sizeName(index: Int) = when (index) { 0, 1 -> "large"; 2, 3 -> "medium"; else -> "small" }

    /** [index] -1: a reminder waiting for its day. */
    private fun activeCard(item: Item, index: Int, active: List<Item>): View {
        val onScreenNow = index in 0 until maxOnScreen
        val label = when {
            index < 0 -> "Waiting for " + dayText(item.showFrom)
            item.isCritical && onScreenNow -> "Mission critical · takes over his screen"
            onScreenNow -> "${index + 1} · ${sizeName(index)}"
            else -> "Waiting"
        }
        val style = when {
            item.isCritical && onScreenNow -> "critical"
            !onScreenNow -> "quiet"
            index == 0 -> "big"
            index == 1 -> "big2"
            else -> "normal"
        }
        val meta = (if (index < 0) "Shows on his screen from ${dayText(item.showFrom)}\n" else "") +
            "Added" + (if (item.addedBy.isNotEmpty()) " by ${item.addedBy}" else "") +
            (if (item.createdAt.isNotEmpty()) " on ${whenText(item.createdAt)}" else "")
        val up = if (index > 0) ({ swap(item, active[index - 1]) }) else null
        val down = if (index >= 0 && index < active.size - 1) ({ swap(item, active[index + 1]) }) else null
        return card(item, label, style, meta, up, down) { actions(item, index, active) }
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
        if (item.isCritical) choices.add("No longer mission critical" to {
            act("No longer mission critical.") { it.change(item.id, JSONObject().put("prominence", "normal")) }
        }) else if (index >= 0) choices.add("Make it mission critical…" to {
            agreeCritical {
                act("It is now MISSION CRITICAL.") {
                    it.change(item.id, JSONObject().put("prominence", "critical").put("agreement", AGREEMENT))
                }
            }
        })
        choices.add((if (index < 0) "Change the day" else "Show it from a later day…") to {
            chooseDay(item.showFrom) { day ->
                act(if (day.isEmpty()) "It is on his screen now." else "He sees it from ${dayText(day)}.") {
                    it.change(item.id, JSONObject().put("showFrom", day))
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

    // ---------- The day a reminder first shows ----------

    private fun todayDate(): java.time.LocalDate =
        try { java.time.LocalDate.parse(today) } catch (e: Exception) { java.time.LocalDate.now() }

    /** "2030-08-15" -> "tomorrow (Thursday 15 August)" or "Friday 16 August". */
    private fun dayText(day: String): String = try {
        val date = java.time.LocalDate.parse(day)
        val name = date.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.UK))
        if (date == todayDate().plusDays(1)) "tomorrow ($name)" else name
    } catch (e: Exception) {
        "a later day"
    }

    /** Now, one of the next 7 days, or any later day from a calendar. Gives "" for now, else "YYYY-MM-DD". */
    private fun chooseDay(current: String, onChosen: (String) -> Unit) {
        val start = todayDate()
        val days = (1..7).map { start.plusDays(it.toLong()) }
        val labels = listOf("Now") + days.mapIndexed { i, d ->
            val name = d.format(DateTimeFormatter.ofPattern("EEEE d MMM", Locale.UK))
            if (i == 0) "Tomorrow, $name" else name
        } + "Another day…"
        AlertDialog.Builder(this)
            .setTitle("When should he see it?")
            .setItems(labels.toTypedArray()) { _, which ->
                when (which) {
                    0 -> onChosen("")
                    labels.size - 1 -> {
                        val shown = try { java.time.LocalDate.parse(current) } catch (e: Exception) { start.plusDays(8) }
                        android.app.DatePickerDialog(this, { _, y, m, d ->
                            onChosen(java.time.LocalDate.of(y, m + 1, d).toString())
                        }, shown.year, shown.monthValue - 1, shown.dayOfMonth).apply {
                            datePicker.minDate = start.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                        }.show()
                    }
                    else -> onChosen(days[which - 1].toString())
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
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

    private fun putBack(item: Item) = act("Back on the list.") { api ->
        api.change(item.id, JSONObject().put("status", "active"))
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
