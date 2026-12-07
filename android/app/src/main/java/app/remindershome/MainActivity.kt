package app.remindershome

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.ColorStateList
import android.animation.ValueAnimator
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors

// Palette, matching the design canvas. Dark for Dad; Mum's can also be light (see Palette).
private val BG get() = Palette.bg
private val SURFACE get() = Palette.surface
private val TILE get() = Palette.tile
private val LINE get() = Palette.line
private val HANDLE get() = Palette.handle
private val TEXT get() = Palette.text
private val BODY get() = Palette.body
private val DATE get() = Palette.date
private val MUTED get() = Palette.muted
private val QUIET get() = Palette.quiet
private val CHEVRON get() = Palette.chevron
private val AMBER get() = Palette.amber
private const val AMBER_INK = 0xFF1A1405.toInt()
private const val AMBER_SUB = 0xB30D0E11.toInt()  // card subtitle on reminders 1 and 2, over their colour
private const val WHATSAPP = 0xFF25D366.toInt()
private const val CRITICAL = 0xFFDC2626.toInt()
private const val CRITICAL_EDGE = 0xFFFCA5A5.toInt()
private const val CRITICAL_SUB = 0xFFFFE4E6.toInt()
private const val GREEN = 0xFF34D399.toInt()

private const val REFRESH_MILLIS = 60_000L
private const val STALE_MILLIS = 15 * 60_000L
private const val PICK_BACKGROUND = 11
private const val PICK_TOP_PHOTO = 12

class MainActivity : Activity() {
    private lateinit var store: Store
    private lateinit var list: LinearLayout
    private lateinit var dock: GridLayout
    private lateinit var swipeRoot: SwipeLayout
    private lateinit var status: TextView
    private lateinit var scroll: ScrollView
    private lateinit var header: View
    private lateinit var dayLine: TextView
    private lateinit var searchBar: View
    private lateinit var backgroundPhoto: ImageView
    private lateinit var backgroundShade: View
    private lateinit var topPhoto: ImageView
    /** Mum's app: all local, her own reminders only, a light or dark look and a photo at the top. */
    private val mum by lazy { Edition.isMum(this) }
    private var shownTheme = false
    /** Mum's header only: "afternoon · 6 December" under the day's name. */
    private var partLine: TextView? = null
    private val handler = Handler(Looper.getMainLooper())
    private val background = Executors.newSingleThreadExecutor()
    private var sheet: Dialog? = null
    private var shownSignature = ""
    private var resumed = false
    /** The cards on screen now, by reminder id, so new ones can be shown off. */
    private val cardViews = HashMap<Int, View>()
    private var lastError: String? = null

    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val regular = Typeface.create("sans-serif", Typeface.NORMAL)

    private val tick = object : Runnable {
        override fun run() {
            updatePartOfDay()
            sync()
            handler.postDelayed(this, REFRESH_MILLIS)
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun dpf(value: Float) = value * resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        Palette.load(this)
        Palette.paintWindow(this)
        shownTheme = Palette.light

        val root = SwipeLayout(this, upward = true).apply {
            orientation = LinearLayout.VERTICAL
            onSwipe = { openDrawer(focusSearch = false) }
            // Swipe left (finger moving to the left): the Favourites page slides in from the right.
            onSwipeSideways = { toRight -> if (!toRight && sheet?.isShowing != true) openFavourites() }
            setPadding(dp(16), dp(20), dp(16), dp(12))
            fitsSystemWindows = true
            // Settings are for the family: a long, deliberate 3-second hold, so Dad does not open them by chance.
            holdMillis = 3000L
            onLongPress = { x, y -> if (isEmptySpace(x, y)) settingsPanel() }
        }

        swipeRoot = root
        // Mum's app: an optional photo of her choice fills the top third of the screen.
        topPhoto = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = rounded(TILE, null, 24f)
            clipToOutline = true
            visibility = View.GONE
            isClickable = true
            isLongClickable = true
            setOnLongClickListener { swipeRoot.cancelGesture(); topPhotoMenu(); true }
        }
        root.addView(topPhoto, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            resources.displayMetrics.heightPixels / 3 - dp(20)).also { it.bottomMargin = dp(16) })
        header = buildHeader()
        root.addView(header)

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(list)
        }
        val scrollParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        scrollParams.topMargin = dp(14)
        root.addView(scroll, scrollParams)
        // Swipe up opens all apps from anywhere (the app row and search bar too). On the reminders it only
        // does so once they cannot scroll down any further.
        root.canSwipe = { x, y -> sheet?.isShowing != true && (!scroll.contains(x, y) || !scroll.canScrollVertically(1)) }

        status = TextView(this).apply {
            textSize = 11f
            setTextColor(MUTED)
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(0, dp(6), 0, dp(6))
        }
        root.addView(status)

        // Handle and search bar: a hint that all apps are one swipe up.
        val handleBar = View(this).apply { background = rounded(HANDLE, null, 2f) }
        val handleParams = LinearLayout.LayoutParams(dp(36), dp(4))
        handleParams.gravity = Gravity.CENTER_HORIZONTAL
        handleParams.topMargin = dp(8)
        handleParams.bottomMargin = dp(10)
        root.addView(handleBar, handleParams)

        searchBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(SURFACE, LINE, if (mum) 14f else 24f)
            setPadding(dp(18), 0, dp(18), 0)
            isClickable = true
            setOnClickListener { openDrawer(focusSearch = true) }
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_search)
                imageTintList = ColorStateList.valueOf(MUTED)
            }, LinearLayout.LayoutParams(dp(18), dp(18)))
            addView(TextView(context).apply {
                text = "Search apps, contacts and the web"
                textSize = 14f
                setTextColor(MUTED)
                maxLines = 1
                setPadding(dp(10), 0, 0, 0)
            })
        }
        root.addView(searchBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)))

        dock = GridLayout(this).apply {
            columnCount = DOCK_COLUMNS
            // Mum's app row sits straight on the page, with no panel behind it.
            background = if (mum) null else rounded(SURFACE, LINE, 24f)
            setPadding(dp(4), dp(10), dp(4), dp(10))
        }
        val dockParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        dockParams.topMargin = dp(10)
        root.addView(dock, dockParams)

        // His background photo sits behind everything, with a dark shade so the words stay readable.
        val frame = FrameLayout(this).apply { setBackgroundColor(BG) }
        backgroundPhoto = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        backgroundShade = View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, Palette.shade)
        }
        val fill = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        frame.addView(backgroundPhoto, fill)
        frame.addView(backgroundShade, FrameLayout.LayoutParams(fill))
        frame.addView(root, FrameLayout.LayoutParams(fill))
        setContentView(frame)
        showBackground()
        showTopPhoto()
        render(force = true)
        if (intent?.action == Background.PICK_ACTION) pickBackground()
    }

    // ---------- Background photo ----------

    private fun showBackground() {
        background.execute {
            val bitmap = Background.load(this)
            handler.post {
                if (isFinishing || isDestroyed) return@post
                backgroundPhoto.setImageBitmap(bitmap)
                backgroundPhoto.visibility = if (bitmap == null) View.GONE else View.VISIBLE
                backgroundShade.visibility = backgroundPhoto.visibility
            }
        }
    }

    private fun showTopPhoto() {
        if (!mum) return
        background.execute {
            val bitmap = TopPhoto.load(this)
            handler.post {
                if (isFinishing || isDestroyed) return@post
                topPhoto.setImageBitmap(bitmap)
                topPhoto.visibility = if (bitmap == null) View.GONE else View.VISIBLE
            }
        }
    }

    /** Hold the photo at the top: change it or take it away. */
    private fun topPhotoMenu() {
        AlertDialog.Builder(this, Palette.dialogTheme)
            .setTitle("Photo at the top")
            .setItems(arrayOf("Choose a different photo", "Remove the photo")) { _, which ->
                when (which) {
                    0 -> pickPhoto(PICK_TOP_PHOTO)
                    1 -> { TopPhoto.remove(this); showTopPhoto() }
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    /** True when the point is not on a reminder, the search bar or the dock (the clock counts as empty). */
    private fun isEmptySpace(rawX: Float, rawY: Float): Boolean {
        if (sheet?.isShowing == true) return false
        val busy = mutableListOf(searchBar, dock, topPhoto)
        for (i in 0 until list.childCount) busy.add(list.getChildAt(i))
        val rect = android.graphics.Rect()
        return busy.none { it.isShown && it.getGlobalVisibleRect(rect) && rect.contains(rawX.toInt(), rawY.toInt()) }
    }

    private fun pickBackground() = pickPhoto(PICK_BACKGROUND)

    private fun pickPhoto(request: Int) {
        val pick = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        try {
            startActivityForResult(Intent.createChooser(pick, "Choose a photo"), request)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "No photo app found", Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        val photo = when (requestCode) { PICK_BACKGROUND -> Background; PICK_TOP_PHOTO -> TopPhoto; else -> return }
        background.execute {
            val saved = try { photo.save(this, uri) } catch (e: Exception) { false }
            handler.post {
                if (isFinishing || isDestroyed) return@post
                if (saved) { if (photo === TopPhoto) showTopPhoto() else showBackground() }
                else Toast.makeText(this, "That photo could not be used", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        // Mum's look follows the phone when she chose that, so check it each time she comes back.
        if (mum) { Palette.load(this); if (Palette.light != shownTheme) { recreate(); return } }
        // Works as a plain launcher until the family connects it: no setup screen in the way.
        buildDock()
        render(force = true)
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Focus comes back once the lock screen has gone, so this is when he actually sees the screen.
        if (hasFocus) handler.postDelayed({ showOffNew() }, 250)
    }

    override fun onPause() {
        resumed = false
        handler.removeCallbacks(tick)
        super.onPause()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        // Home pressed while already here: close any open reminder and refresh.
        sheet?.dismiss()
        sync()
        if (intent?.action == Background.PICK_ACTION) pickBackground()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // This is the home screen. Back does nothing.
    }

    // ---------- Shapes ----------

    private fun rounded(fill: Int, stroke: Int?, radiusDp: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dpf(radiusDp)
            if (stroke != null) setStroke(dp(1), stroke)
        }

    // ---------- Header: date and big clock ----------

    /**
     * Time, day and date. The clock is the biggest thing on the screen, on the left. To its right: "Sunday afternoon"
     * on one line (the day in its own colour, the same every week), and the date under it.
     */
    private fun buildHeader(): View {
        if (mum) return buildPaperHeader()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            // Baseline alignment: the bottom of the date sits on the same line as the bottom of the time.
            isBaselineAligned = true
            setPadding(dp(4), 0, dp(4), 0)
        }
        box.addView(TextClock(this).apply {
            format12Hour = "h:mm"
            format24Hour = "HH:mm"
            textSize = 52f
            letterSpacing = -0.03f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            includeFontPadding = false
            maxLines = 1
            setTextColor(TEXT)
        })
        val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        // Long lines ("Wednesday afternoon") shrink to fit beside the clock rather than wrap.
        fun fit(view: TextView, max: Int) {
            view.maxLines = 1
            view.setAutoSizeTextTypeUniformWithConfiguration(12, max, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        }
        // "Sunday afternoon": one line, one size, only the day in its colour.
        dayLine = TextView(this).apply {
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            includeFontPadding = false
            setTextColor(TEXT)
            fit(this, 21)
        }
        words.addView(dayLine, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(26)))
        words.addView(TextClock(this).apply {
            format12Hour = "d MMMM"
            format24Hour = "d MMMM"
            typeface = medium
            setTextColor(DATE)
            fit(this, 15)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(21)).also { it.topMargin = dp(2) })
        words.baselineAlignedChildIndex = 1  // the date line
        val wordsParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        wordsParams.leftMargin = dp(14)
        box.addView(words, wordsParams)
        updatePartOfDay()
        return box
    }

    /**
     * Mum's header ("morning paper", look 2): a large, thin clock on the left; on the right the day's name in its
     * colour with "afternoon · 6 December" under it; a fine line underneath.
     */
    private fun buildPaperHeader(): View {
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(dp(2), 0, dp(2), dp(14))
        }
        box.addView(TextClock(this).apply {
            format12Hour = "h:mm"
            format24Hour = "HH:mm"
            textSize = 64f
            letterSpacing = -0.05f
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            includeFontPadding = false
            maxLines = 1
            setTextColor(TEXT)
        })
        val words = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        dayLine = TextView(this).apply {
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.END
            maxLines = 1
        }
        words.addView(dayLine)
        partLine = TextView(this).apply {
            textSize = 14f
            gravity = Gravity.END
            setTextColor(MUTED)
            maxLines = 1
            setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        }
        words.addView(partLine, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(20)))
        box.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.leftMargin = dp(12) })
        column.addView(box)
        column.addView(View(this).apply { setBackgroundColor(LINE) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
        updatePartOfDay()
        return column
    }

    /** Each day of the week always has the same colour, so the colour itself says what day it is. */
    private fun dayColour(day: Int): Int = when (day) {
        java.util.Calendar.MONDAY -> 0xFF60A5FA     // blue
        java.util.Calendar.TUESDAY -> 0xFF4ADE80    // green
        java.util.Calendar.WEDNESDAY -> 0xFFFACC15  // yellow
        java.util.Calendar.THURSDAY -> 0xFFF472B6   // pink
        java.util.Calendar.FRIDAY -> 0xFFFB923C     // orange
        java.util.Calendar.SATURDAY -> 0xFFF87171   // red
        else -> 0xFFA78BFA                          // Sunday: violet
    }.toInt()

    private fun updatePartOfDay() {
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val part = when (hour) {
            in 5..11 -> "morning"
            in 12..16 -> "afternoon"
            in 17..20 -> "evening"
            else -> "night"
        }
        val now = java.util.Calendar.getInstance()
        val day = java.text.SimpleDateFormat("EEEE", Locale.getDefault()).format(now.time)
        partLine?.let { part2 ->
            // Mum's header: the day's name alone, then "afternoon · 6 December" under it.
            dayLine.text = day
            dayLine.setTextColor(Palette.dayText(dayColour(now.get(java.util.Calendar.DAY_OF_WEEK))))
            part2.text = "$part · " + java.text.SimpleDateFormat("d MMMM", Locale.getDefault()).format(now.time)
            return
        }
        val line = android.text.SpannableString("$day $part")
        line.setSpan(android.text.style.ForegroundColorSpan(Palette.dayText(dayColour(now.get(java.util.Calendar.DAY_OF_WEEK)))),
            0, day.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        dayLine.text = line
    }

    // ---------- Settings panel (hold an empty part of the home screen) ----------

    /** Shows [panel] as a dark panel sliding up from the bottom of the screen. */
    private fun showAsSheet(dialog: Dialog, panel: View) {
        dialog.setContentView(panel)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            setWindowAnimations(android.R.style.Animation_InputMethod)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            setDimAmount(0.66f)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                attributes = attributes.also { it.blurBehindRadius = dp(6) }
            }
        }
        dialog.show()
    }

    private fun settingsPanel() {
        if (sheet?.isShowing == true) return
        val dialog = Dialog(this)
        dialog.setCanceledOnTouchOutside(true)

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = sheetBackground()
            setPadding(dp(24), dp(10), dp(24), dp(24))
        }
        val handleBar = View(this).apply { background = rounded(HANDLE, null, 2f) }
        val handleParams = LinearLayout.LayoutParams(dp(40), dp(4))
        handleParams.gravity = Gravity.CENTER_HORIZONTAL
        handleParams.bottomMargin = dp(20)
        panel.addView(handleBar, handleParams)
        panel.addView(TextView(this).apply {
            text = "SETTINGS"
            textSize = 12f
            typeface = medium
            letterSpacing = 0.12f
            setTextColor(AMBER)
        })
        panel.addView(TextView(this).apply {
            text = "Home screen"
            textSize = 26f
            typeface = medium
            setTextColor(TEXT)
            setPadding(0, dp(8), 0, dp(6))
        })

        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun row(title: String, sub: String?, action: () -> Unit) {
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(14), dp(4), dp(14))
                isClickable = true
                setOnClickListener { dialog.dismiss(); action() }
            }
            val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            words.addView(TextView(this).apply {
                text = title; textSize = 16f; typeface = medium; setTextColor(TEXT)
            })
            if (!sub.isNullOrEmpty()) words.addView(TextView(this).apply {
                text = sub; textSize = 13f; setTextColor(MUTED); setPadding(0, dp(2), 0, 0)
            })
            line.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            line.addView(chevron(CHEVRON), LinearLayout.LayoutParams(dp(18), dp(18)))
            rows.addView(line)
            rows.addView(View(this).apply { setBackgroundColor(LINE) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
        }

        val hasPhoto = Background.exists(this)
        row("Background photo", if (hasPhoto) "Choose a different photo" else "Choose one of your photos") {
            pickBackground()
        }
        if (hasPhoto) row("Remove background photo", null) { Background.remove(this); showBackground() }
        if (mum) {
            val hasTop = TopPhoto.exists(this)
            row("Photo at the top", if (hasTop) "Choose a different photo" else "Fill the top of the screen with one of your photos") {
                pickPhoto(PICK_TOP_PHOTO)
            }
            if (hasTop) row("Remove photo at the top", null) { TopPhoto.remove(this); showTopPhoto() }
            val looks = listOf(Palette.LIGHT to "Light", Palette.DARK to "Dark", Palette.SYSTEM to "Same as the phone")
            val now = looks.firstOrNull { it.first == store.theme }?.second ?: "Same as the phone"
            row("Light or dark", now) {
                AlertDialog.Builder(this, Palette.dialogTheme)
                    .setTitle("Light or dark")
                    .setSingleChoiceItems(looks.map { it.second }.toTypedArray(), looks.indexOfFirst { it.first == store.theme }) { d, which ->
                        d.dismiss()
                        store.theme = looks[which].first
                        recreate()
                    }
                    .setNegativeButton("Close", null)
                    .show()
            }
        }
        row("Favourite apps", "Choose the apps at the bottom of the screen") {
            startActivity(Intent(this, AppsActivity::class.java).putExtra(AppsActivity.PICK_DOCK, true))
        }
        row("All apps", null) { openDrawer(focusSearch = false) }
        if (store.isConfigured) {
            val last = store.lastSync
            val updated = if (last == 0L) "Not updated yet" else "Last updated " +
                java.text.SimpleDateFormat("EEE 'at' HH:mm", Locale.UK).format(java.util.Date(last))
            row("Refresh reminders", updated) { sync(announce = true) }
        }
        if (!mum) row(
            if (store.isConfigured) "Reminders connection" else "Connect reminders",
            "For the family: website address and key",
        ) { startActivity(Intent(this, SetupActivity::class.java)) }
        row("Default home app", null) { open(Intent(Settings.ACTION_HOME_SETTINGS)) }
        row("Phone settings", null) { open(Intent(Settings.ACTION_SETTINGS)) }

        // A long list scrolls, so Close stays on screen.
        val maxRowsHeight = (resources.displayMetrics.heightPixels * 0.6f).toInt()
        val rowsScroll = object : ScrollView(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxRowsHeight, MeasureSpec.AT_MOST))
            }
        }
        rowsScroll.isVerticalScrollBarEnabled = false
        rowsScroll.addView(rows)
        panel.addView(rowsScroll)

        val close = TextView(this).apply {
            text = "Close"
            textSize = 16f
            typeface = medium
            gravity = Gravity.CENTER
            setTextColor(BG)
            background = rounded(TEXT, null, 18f)
            isClickable = true
            setOnClickListener { dialog.dismiss() }
        }
        val closeParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52))
        closeParams.topMargin = dp(16)
        panel.addView(close, closeParams)

        dialog.setOnDismissListener { if (sheet === dialog) sheet = null }
        sheet = dialog
        showAsSheet(dialog, panel)
    }

    // ---------- Reminder cards ----------

    private fun render(force: Boolean = false) {
        val reminders = store.visible()
        val signature0 = reminders.joinToString("|") {
            "${it.id}:${it.text}:${it.detail}:${it.prominence}:${it.addedBy}:${it.createdAt}:${it.image}"
        }
        val newTop = newTopId(reminders)
        val signature = signature0 + "|" + today() + "|" + newTop
        if (force || signature != shownSignature) {
            shownSignature = signature
            list.removeAllViews()
            cardViews.clear()
            if (reminders.isEmpty()) {
                list.addView(TextView(this).apply {
                    text = "Nothing to remember right now."
                    textSize = 17f
                    setTextColor(MUTED)
                    setPadding(dp(4), dp(40), dp(4), 0)
                })
                if (mum) {
                    list.addView(TextView(this).apply {
                        text = "To add one, tap the + at the bottom of the screen."
                        textSize = 13f
                        setTextColor(MUTED)
                        setPadding(dp(4), dp(10), dp(4), 0)
                    })
                } else if (!store.isConfigured) {
                    list.addView(TextView(this).apply {
                        text = "Reminders are not connected yet. To connect, hold an empty part of the screen " +
                            "and choose Connect reminders."
                        textSize = 13f
                        setLineSpacing(0f, 1.3f)
                        setTextColor(CHEVRON)
                        setPadding(dp(4), dp(10), dp(4), 0)
                    })
                }
            }
            reminders.forEachIndexed { index, reminder ->
                val params = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
                params.bottomMargin = dp(when {
                    reminder.prominence == "critical" -> 12
                    mum -> if (index < 2) 10 else 0
                    else -> 6
                })
                val card = when {
                    reminder.prominence == "critical" -> buildCritical(reminder, takeOver = index == 0)
                    mum -> buildPaper(reminder, sizeFor(index), last = index == reminders.lastIndex)
                    else -> buildCard(reminder, sizeFor(index), isNew = reminder.id == newTop)
                }
                cardViews[reminder.id] = card
                list.addView(card, params)
            }
        }
        updateStatus()
        showOffNew()
    }

    /**
     * The id of reminder 1 if it is new to Dad (the family put a different one at the top since he last opened
     * reminder 1), otherwise 0. The first list ever shown counts as seen.
     */
    private fun newTopId(reminders: List<Reminder>): Int {
        val top = reminders.firstOrNull { it.prominence != "critical" } ?: return 0
        if (reminders.indexOf(top) != reminders.count { it.prominence == "critical" }) return 0
        if (top.id <= 0 || top.onlyMe || top.addedBy.equals("Dad", ignoreCase = true)) return 0
        val seen = store.seenTopId
        if (seen == null) { if (store.lastSync > 0L) store.seenTopId = top.id; return 0 }
        return if (seen == top.id) 0 else top.id
    }

    /**
     * MISSION CRITICAL: bright red, glowing, and (for the first one) about three quarters of the reminder area.
     */
    private fun buildCritical(reminder: Reminder, takeOver: Boolean): View {
        val frame = FrameLayout(this).apply {
            clipChildren = false
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        val glow = View(this).apply {
            background = GradientDrawable().apply { setColor(0x99EF4444.toInt()); cornerRadius = dpf(30f) }
        }
        frame.addView(glow, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(CRITICAL); cornerRadius = dpf(26f); setStroke(dp(3), CRITICAL_EDGE)
            }
            setPadding(dp(22), dp(20), dp(22), dp(20))
            isClickable = true
            setOnClickListener { openReminder(reminder) }
        }
        wear(card, reminder, 26f, onColour = true)
        card.addView(TextView(this).apply {
            text = "●  MISSION CRITICAL"
            textSize = 13f
            typeface = Typeface.create(medium, Typeface.BOLD)
            letterSpacing = 0.16f
            setTextColor(CRITICAL_SUB)
        })
        card.addView(TextView(this).apply {
            text = reminder.text
            textSize = if (takeOver) 32f else 22f
            typeface = Typeface.create(medium, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setLineSpacing(0f, 1.05f)
            setPadding(0, dp(12), 0, 0)
        })
        if (reminder.detail.isNotBlank()) card.addView(TextView(this).apply {
            text = if (takeOver) reminder.detail.trim() else shortLine(reminder)
            textSize = if (takeOver) 17f else 14f
            setTextColor(CRITICAL_SUB)
            setLineSpacing(0f, 1.3f)
            maxLines = if (takeOver) 8 else 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(10), 0, 0)
        })
        if (takeOver) {
            card.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
            card.addView(TextView(this).apply {
                text = "Tap to open"
                textSize = 14f
                typeface = medium
                setTextColor(Color.WHITE)
                alpha = 0.85f
            })
        }
        frame.addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (takeOver) {
            // Almost the whole reminder area, leaving a glimpse of what comes next.
            frame.minimumHeight = (scroll.height * 0.74f).toInt().coerceAtLeast(dp(320))
            scroll.post {
                val wanted = (scroll.height * 0.74f).toInt().coerceAtLeast(dp(320))
                if (frame.minimumHeight != wanted) { frame.minimumHeight = wanted; frame.requestLayout() }
            }
        }
        // The glow breathes, on and on, while it is on screen.
        val pulse = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 800L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener {
                val v = it.animatedValue as Float
                glow.alpha = 0.35f + 0.65f * v
                glow.scaleX = 1f + 0.025f * v
                glow.scaleY = 1f + 0.04f * v
            }
        }
        frame.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = pulse.start()
            override fun onViewDetachedFromWindow(v: View) = pulse.cancel()
        })
        return frame
    }

    private fun today() = java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK)

    /**
     * Reminders that were not on his screen last time he looked arrive with a show: they rise into place, a
     * band of light sweeps across them and a ring pulses round them. Reminder 1 gets a bigger, longer one.
     * Only runs while he can actually see the screen; his own reminders are not news to him.
     */
    private fun showOffNew() {
        if (!resumed || !hasWindowFocus() || sheet?.isShowing == true) return
        if (!store.isConfigured || store.lastSync == 0L) return
        val shown = store.visible().filter { it.id > 0 && it.id in cardViews }
        val seen = store.seenIds
        store.seenIds = shown.map { it.id }.toSet()
        if (seen == null) return
        var delay = 150L
        shown.forEachIndexed { index, reminder ->
            if (reminder.id in seen || reminder.addedBy.equals("Dad", ignoreCase = true)) return@forEachIndexed
            val card = cardViews[reminder.id] ?: return@forEachIndexed
            animateNew(card, index == 0, delay)
            delay += 220L
        }
    }

    private fun animateNew(card: View, first: Boolean, delay: Long) {
        val radius = dpf(if (first) 24f else 20f)
        val shine = Shine(radius, if (first) TEXT else dayColour(today()), dpf(if (first) 4f else 3f))
        val worn = card.foreground  // an old reminder's cracks come back once the show is over
        card.foreground = shine
        card.alpha = 0f
        card.translationY = dpf(if (first) 60f else 30f)
        card.scaleX = if (first) 0.85f else 0.95f
        card.scaleY = card.scaleX
        card.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
            .setStartDelay(delay).setDuration(if (first) 650L else 450L)
            .setInterpolator(OvershootInterpolator(if (first) 2.2f else 1.4f)).start()

        // Light sweeps across (twice for reminder 1), then the ring pulses.
        val sweeps = if (first) 2 else 1
        ValueAnimator.ofFloat(0f, sweeps.toFloat()).apply {
            startDelay = delay + 350L
            duration = 750L * sweeps
            interpolator = DecelerateInterpolator()
            addUpdateListener { shine.progress = (it.animatedValue as Float) % 1f }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { shine.progress = -1f }
            })
            start()
        }
        val pulses = if (first) 4 else 2
        ValueAnimator.ofFloat(0f, pulses.toFloat()).apply {
            startDelay = delay + 350L
            duration = 900L * pulses
            addUpdateListener {
                val v = it.animatedValue as Float
                shine.glow = Math.sin(Math.PI * (v % 1f)).toFloat()
                if (first) {
                    // A gentle heartbeat on the big card.
                    val beat = 1f + 0.03f * shine.glow
                    card.scaleX = beat; card.scaleY = beat
                }
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    card.foreground = worn
                    card.scaleX = 1f; card.scaleY = 1f
                }
            })
            start()
        }
    }

    /** The first line of the detail, shown under the title on the card. */
    private fun shortLine(reminder: Reminder): String =
        reminder.detail.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: ""

    private fun chevron(color: Int) = ImageView(this).apply {
        setImageResource(R.drawable.ic_chevron)
        imageTintList = ColorStateList.valueOf(color)
    }

    /** A rounded photo, cropped to fill its box. */
    private fun photoView(url: String, radiusDp: Float): ImageView = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = rounded(TILE, null, radiusDp)
        clipToOutline = true
        Images.load(this@MainActivity, url, this)
    }

    /** Order sets size: numbers 1 and 2 are large ("big", "big2"), 3 and 4 medium, 5 to 7 small. */
    private fun sizeFor(index: Int) = when (index) {
        0 -> "big"
        1 -> "big2"
        in 2..3 -> "normal"
        else -> "quiet"
    }

    /**
     * The two large reminders each have their own colour: reminder 1 the colour of the day, reminder 2 the colour
     * of the day three days on (Monday blue with Thursday pink, Tuesday green with Friday orange, and so on), so
     * the two never look alike.
     */
    private fun bigColour(size: String): Int =
        if (size == "big2") dayColour((today() - 1 + 3) % 7 + 1) else dayColour(today())

    private fun buildCard(reminder: Reminder, size: String, isNew: Boolean = false): View {
        val card = buildCardRow(reminder, size, isNew)
        val radius = when (size) { "quiet" -> 16f; "normal" -> 20f; else -> 24f }
        // Only the two large reminders show their photo on the home screen. The others show it when opened.
        if (reminder.image.isBlank() || !size.startsWith("big")) return card.also { wear(it, reminder, radius, size.startsWith("big")) }
        val big = true
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            setOnClickListener { openReminder(reminder) }
            background = if (big) rounded(if (isNew) Color.WHITE else bigColour(size), null, 24f)
                else rounded(SURFACE, LINE, 20f)
            setPadding(dp(10), dp(10), dp(10), 0)
        }
        column.addView(photoView(reminder.image, if (big) 18f else 14f),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(120)))
        // The text row sits under the photo, inside the same card.
        card.background = null
        card.setPadding(dp(10), dp(if (big) 14 else 12), dp(6), dp(if (big) 16 else 14))
        column.addView(card)
        wear(column, reminder, radius, onColour = true)
        return column
    }

    /**
     * Ageing: a reminder left on his screen cracks a little more every day (see [Wear]), so old ones look
     * worn out. Counted from the day it first showed: the day it was added, or the day the family chose.
     */
    private fun wear(card: View, reminder: Reminder, radiusDp: Float, onColour: Boolean) {
        val days = daysOnScreen(reminder)
        if (days <= 0) return
        card.foreground = Wear(days, (reminder.createdAt + reminder.text).hashCode(), dpf(radiusDp),
            resources.displayMetrics.density, onColour)
    }

    private fun daysOnScreen(reminder: Reminder): Int {
        val zone = ZoneId.systemDefault()
        val added = try { Instant.parse(reminder.createdAt).atZone(zone).toLocalDate() } catch (e: Exception) { return 0 }
        val chosen = try { LocalDate.parse(reminder.showFrom) } catch (e: Exception) { null }
        val start = if (chosen != null && chosen.isAfter(added)) chosen else added
        return java.time.temporal.ChronoUnit.DAYS.between(start, LocalDate.now(zone)).toInt().coerceIn(0, Wear.MAX_DAYS)
    }

    /**
     * Mum's reminders ("morning paper", look 2). 1 and 2: soft panels washed with their colour (1 the day's, 2 the
     * day three on), the words in ink. 3 to 7: numbered lines with a fine rule between, 3 and 4 a little larger.
     */
    private fun buildPaper(reminder: Reminder, size: String, last: Boolean): View {
        val short = shortLine(reminder)
        if (size.startsWith("big")) {
            val first = size == "big"
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                isClickable = true
                setOnClickListener { openReminder(reminder) }
                background = rounded(Palette.tint(bigColour(size)), null, if (first) 18f else 16f)
                if (first) setPadding(dp(18), dp(16), dp(18), dp(18)) else setPadding(dp(18), dp(14), dp(18), dp(15))
            }
            if (first) card.addView(TextView(this).apply {
                text = "FIRST THING"
                textSize = 11f
                typeface = Typeface.create(medium, Typeface.BOLD)
                letterSpacing = 0.12f
                setTextColor(Palette.dayText(bigColour(size)))
                setPadding(0, 0, 0, dp(6))
            })
            card.addView(TextView(this).apply {
                text = reminder.text
                textSize = if (first) 24f else 19f
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                letterSpacing = -0.01f
                setLineSpacing(0f, 1.08f)
                setTextColor(TEXT)
            })
            if (short.isNotEmpty()) card.addView(TextView(this).apply {
                text = short
                textSize = if (first) 14f else 13f
                setTextColor(BODY)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(4), 0, 0)
            })
            wear(card, reminder, if (first) 18f else 16f, onColour = true)
            return card
        }
        val bigger = size == "normal"
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            setOnClickListener { openReminder(reminder) }
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = true
            setPadding(dp(2), dp(if (bigger) 12 else 10), dp(2), dp(if (bigger) 12 else 10))
        }
        row.addView(TextView(this).apply {
            text = (list.childCount + 1).toString()
            textSize = 12f
            setTextColor(Palette.number)
        }, LinearLayout.LayoutParams(dp(26), ViewGroup.LayoutParams.WRAP_CONTENT))
        row.addView(TextView(this).apply {
            text = reminder.text
            textSize = if (bigger) 16f else 14f
            typeface = if (bigger) Typeface.create("sans-serif-medium", Typeface.BOLD) else regular
            setTextColor(TEXT)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        column.addView(row)
        if (!last) column.addView(View(this).apply { setBackgroundColor(LINE) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
        wear(column, reminder, 0f, onColour = Palette.light)
        return column
    }

    /** [isNew]: reminder 1 is new to Dad, so it turns white with a NEW badge until he opens it. */
    private fun buildCardRow(reminder: Reminder, size: String, isNew: Boolean = false): LinearLayout {
        val big = size.startsWith("big")
        val quiet = size == "quiet"
        val short = shortLine(reminder)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setOnClickListener { openReminder(reminder) }
            when {
                big -> {
                    // Reminder 1 wears the colour of the day (or white while it is new to him), reminder 2 its own colour.
                    background = rounded(if (isNew) Color.WHITE else bigColour(size), null, 24f)
                    setPadding(dp(16), dp(16), dp(14), dp(16))
                }
                quiet -> {
                    background = rounded(Color.TRANSPARENT, LINE, 16f)
                    setPadding(dp(16), dp(9), dp(12), dp(9))
                }
                else -> {
                    background = rounded(SURFACE, LINE, 20f)
                    setPadding(dp(16), dp(12), dp(12), dp(12))
                }
            }
        }

        val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (big && isNew) words.addView(TextView(this).apply {
            text = "NEW"
            textSize = 11f
            typeface = Typeface.create(medium, Typeface.BOLD)
            letterSpacing = 0.12f
            setTextColor(AMBER_INK)
            background = rounded(dayColour(today()), null, 6f)
            setPadding(dp(7), dp(2), dp(7), dp(2))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also {
            it.bottomMargin = dp(6)
        })
        words.addView(TextView(this).apply {
            text = reminder.text
            when {
                big -> {
                    textSize = 20f; typeface = medium; setTextColor(AMBER_INK)
                    letterSpacing = -0.01f; setLineSpacing(0f, 1.05f)
                }
                quiet -> { textSize = 13f; typeface = medium; setTextColor(QUIET) }
                else -> { textSize = 15f; typeface = medium; setTextColor(TEXT) }
            }
        })
        if (short.isNotEmpty() && !quiet) {
            words.addView(TextView(this).apply {
                text = short
                textSize = if (big) 13f else 12f
                setTextColor(if (big) AMBER_SUB else MUTED)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(if (big) 6 else 3), 0, 0)
            })
        }
        card.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val arrowParams = LinearLayout.LayoutParams(dp(16), dp(16))
        arrowParams.leftMargin = dp(12)
        card.addView(chevron(if (big) AMBER_INK else CHEVRON), arrowParams)
        return card
    }

    // ---------- The reminder sheet ----------

    private fun meta(reminder: Reminder): String {
        val parts = mutableListOf<String>()
        if (reminder.addedBy.isNotBlank() && !mum) parts.add("From ${reminder.addedBy.trim()}")
        val time = try {
            val zone = ZoneId.systemDefault()
            val at = Instant.parse(reminder.createdAt).atZone(zone)
            val today = LocalDate.now(zone)
            val clock = at.format(DateTimeFormatter.ofPattern("HH:mm", Locale.UK))
            when (at.toLocalDate()) {
                today -> "today at $clock"
                today.minusDays(1) -> "yesterday at $clock"
                else -> at.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)) + " at $clock"
            }
        } catch (e: Exception) {
            null
        }
        if (time != null) parts.add(time)
        if (reminder.onlyMe && !mum) parts.add("Only you can see this")
        return parts.joinToString(" · ")
    }

    private fun sheetBackground() = GradientDrawable().apply {
        setColor(SURFACE)
        val r = dpf(32f)
        cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
    }

    private fun openReminder(reminder: Reminder) {
        if (sheet?.isShowing == true) return
        // Opening reminder 1 means he has noticed it: it goes back to the colour of the day.
        if (reminder.prominence != "critical" && reminder.id > 0 &&
            store.visible().firstOrNull { it.prominence != "critical" }?.id == reminder.id) {
            store.seenTopId = reminder.id
        }
        val dialog = Dialog(this)
        dialog.setCanceledOnTouchOutside(true)
        dialog.setCancelable(true)

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = sheetBackground()
            setPadding(dp(24), dp(10), dp(24), dp(28))
        }

        // Handle bar
        val handleBar = View(this).apply { background = rounded(HANDLE, null, 2f) }
        val handleParams = LinearLayout.LayoutParams(dp(40), dp(4))
        handleParams.gravity = Gravity.CENTER_HORIZONTAL
        handleParams.bottomMargin = dp(20)
        panel.addView(handleBar, handleParams)

        // Title, detail and who added it. Long text scrolls so the buttons stay on screen.
        val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (reminder.image.isNotBlank()) {
            val photoParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(240))
            photoParams.bottomMargin = dp(18)
            words.addView(photoView(reminder.image, 20f), photoParams)
        }
        val labelRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        labelRow.addView(TextView(this).apply {
            text = if (reminder.prominence == "critical") "MISSION CRITICAL" else "REMINDER"
            textSize = 12f
            typeface = medium
            letterSpacing = 0.12f
            setTextColor(if (reminder.prominence == "critical") 0xFFF87171.toInt() else AMBER)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (reminder.phone.isNotBlank() && !reminder.onlyMe && !reminder.addedBy.equals("Dad", ignoreCase = true)) {
            labelRow.addView(whatsappButton(reminder), LinearLayout.LayoutParams(dp(36), dp(36)))
        }
        words.addView(labelRow)
        words.addView(TextView(this).apply {
            text = reminder.text
            textSize = 28f
            typeface = medium
            letterSpacing = -0.01f
            setTextColor(TEXT)
            setPadding(0, dp(10), 0, 0)
        })
        if (reminder.detail.isNotBlank()) {
            words.addView(TextView(this).apply {
                text = reminder.detail.trim()
                textSize = 16f
                setLineSpacing(0f, 1.3f)
                setTextColor(BODY)
                setPadding(0, dp(10), 0, 0)
            })
        }
        val metaText = meta(reminder)
        if (metaText.isNotEmpty()) {
            words.addView(TextView(this).apply {
                text = metaText
                textSize = 13f
                setTextColor(MUTED)
                setPadding(0, dp(10), 0, 0)
            })
        }
        val share = if (reminder.image.isNotBlank()) 0.6f else 0.42f
        val maxWordsHeight = (resources.displayMetrics.heightPixels * share).toInt()
        val wordsScroll = object : ScrollView(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(
                    widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxWordsHeight, MeasureSpec.AT_MOST)
                )
            }
        }
        wordsScroll.isVerticalScrollBarEnabled = false
        wordsScroll.addView(words)
        panel.addView(wordsScroll)

        val divider = View(this).apply { setBackgroundColor(LINE) }
        val dividerParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
        dividerParams.topMargin = dp(20)
        dividerParams.bottomMargin = dp(20)
        panel.addView(divider, dividerParams)

        panel.addView(TextView(this).apply {
            text = "Have you finished this?"
            textSize = 14f
            setTextColor(MUTED)
            setPadding(0, 0, 0, dp(10))
        })

        val notYet = TextView(this).apply {
            text = "Not yet, keep it"
            textSize = 16f
            typeface = medium
            gravity = Gravity.CENTER
            setTextColor(BG)
            background = rounded(TEXT, null, 18f)
            isClickable = true
            setOnClickListener { dialog.dismiss() }
        }
        panel.addView(notYet, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))

        // Dad: open it, then hold for 3 seconds. Mum: open it, then hold for 1 second.
        val hold = HoldButton(this).apply { if (mum) holdMillis = 1000L }
        val holdParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        holdParams.topMargin = dp(10)
        panel.addView(hold, holdParams)

        panel.addView(TextView(this).apply {
            text = if (mum) "Press and hold for 1 second" else "Press and hold for 3 seconds"
            textSize = 12f
            setTextColor(MUTED)
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
        })

        hold.onHeld = {
            dialog.setCancelable(false)
            // One of his own that has not reached the server yet: just drop it from the queue.
            when {
                reminder.onlyMe -> store.removePrivate(reminder.createdAt)
                reminder.id < 0 -> store.removePendingAdd(reminder.createdAt)
                else -> store.addPending(reminder.id)
            }
            sync()
            showThanks(dialog, panel, reminder)
        }

        dialog.setOnDismissListener {
            if (sheet === dialog) sheet = null
            render()
        }
        sheet = dialog
        showAsSheet(dialog, panel)
    }

    /** A small round WhatsApp icon: opens a chat with whoever added it, with the reminder already typed in. */
    private fun whatsappButton(reminder: Reminder): View = ImageView(this).apply {
        setImageResource(R.drawable.ic_whatsapp)
        imageTintList = ColorStateList.valueOf(WHATSAPP)
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x2225D366) }
        setPadding(dp(8), dp(8), dp(8), dp(8))
        val who = reminder.addedBy.trim().split(Regex("\\s+")).firstOrNull().orEmpty()
        contentDescription = if (who.isEmpty()) "Message on WhatsApp" else "Message $who on WhatsApp"
        isClickable = true
        setOnClickListener { openWhatsApp(reminder) }
    }

    private fun openWhatsApp(reminder: Reminder) {
        val message = "About my reminder: ${reminder.text}\n"
        val link = Uri.parse("https://wa.me/${reminder.phone}?text=" + Uri.encode(message))
        val intent = Intent(Intent.ACTION_VIEW, link)
        try {
            startActivity(Intent(intent).setPackage("com.whatsapp"))
        } catch (e: ActivityNotFoundException) {
            try {
                startActivity(intent)
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(this, "WhatsApp is not on this phone", Toast.LENGTH_LONG).show()
            }
        }
    }

    /**
     * The reward for finishing one: one of twelve celebrations (`Celebration.Style`, from common gold stars to a rare
     * bowling strike) with its headline bouncing in. Closes by itself after about 3.5 seconds.
     */
    private fun showThanks(dialog: Dialog, panel: LinearLayout, reminder: Reminder) {
        panel.removeAllViews()
        panel.gravity = Gravity.CENTER_HORIZONTAL
        panel.setPadding(0, 0, 0, 0)

        val stageHeight = dp(400)
        val tickTop = dp(56)
        val stage = FrameLayout(this).apply { clipChildren = false }
        // One of seven celebrations, picked at random (some much rarer than others).
        val celebration = Celebration(this, (tickTop + dp(44)).toFloat() / stageHeight)
        stage.addView(celebration,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), tickTop, dp(24), dp(40))
        }
        val tick = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(GREEN)
                setStroke(dp(4), AMBER)
            }
        }
        tick.addView(ImageView(this).apply { setImageResource(R.drawable.ic_check) },
            FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER))
        column.addView(tick, LinearLayout.LayoutParams(dp(88), dp(88)))

        val cheer = TextView(this).apply {
            text = celebration.style.headline
            textSize = 44f
            typeface = Typeface.create(medium, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(AMBER)
            setShadowLayer(dpf(14f), 0f, 0f, 0xAAF6C445.toInt())
            setPadding(0, dp(22), 0, 0)
        }
        column.addView(cheer)
        val what = TextView(this).apply {
            text = reminder.text
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(BODY)
            setPadding(0, dp(14), 0, 0)
        }
        column.addView(what)
        stage.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        panel.addView(stage, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, stageHeight))

        // The tick pops, then "Well done!" lands with a wobble, then the reminder fades in.
        tick.scaleX = 0f; tick.scaleY = 0f
        tick.animate().scaleX(1f).scaleY(1f).setDuration(450).setInterpolator(OvershootInterpolator(3f)).start()
        cheer.alpha = 0f; cheer.scaleX = 0.2f; cheer.scaleY = 0.2f; cheer.rotation = -12f
        cheer.animate().alpha(1f).scaleX(1f).scaleY(1f).rotation(0f).setStartDelay(300).setDuration(600)
            .setInterpolator(OvershootInterpolator(2.5f)).start()
        what.alpha = 0f
        what.animate().alpha(1f).setStartDelay(800).setDuration(400).start()

        handler.postDelayed({ if (dialog.isShowing && !isFinishing && !isDestroyed) dialog.dismiss() }, 3600)
    }

    // ---------- Sync with the family list ----------

    private fun sync(announce: Boolean = false) {
        if (!store.isConfigured) return
        background.execute {
            var error: String? = null
            try {
                for (mine in store.pendingAdds) {
                    if (Api.add(store, mine)) store.removePendingAdd(mine.createdAt)
                }
                for ((id, time) in store.pending) {
                    if (Api.complete(store, id, time)) store.removePending(id)
                }
                // Only replace the list once every completion and every new reminder of his has reached the
                // server, otherwise a finished reminder could come back, or a new one disappear.
                if (store.pending.isEmpty() && store.pendingAdds.isEmpty()) {
                    store.cached = Api.fetch(store)
                    store.lastSync = System.currentTimeMillis()
                    // Keep photos on the phone so they still show offline.
                    Images.keepOnly(this, store.cached.map { it.image })
                } else {
                    error = "Waiting to send changes"
                }
            } catch (e: Exception) {
                error = e.message ?: "No connection"
            }
            handler.post {
                if (isFinishing || isDestroyed) return@post
                lastError = error
                // Never rebuild the cards under an open reminder; it re-renders when the sheet closes.
                if (sheet?.isShowing == true) updateStatus() else render()
                if (announce) {
                    Toast.makeText(this, error ?: "Up to date", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    /** A small line, only shown when the list may be out of date. */
    private fun updateStatus() {
        if (!store.isConfigured) {
            status.visibility = View.GONE
            return
        }
        val last = store.lastSync
        val stale = last == 0L || System.currentTimeMillis() - last > STALE_MILLIS
        if (lastError == null && !stale) {
            status.visibility = View.GONE
            return
        }
        val time = if (last == 0L) "never" else
            java.text.SimpleDateFormat("EEE HH:mm", Locale.UK).format(java.util.Date(last))
        status.text = "Offline · last updated $time"
        status.visibility = View.VISIBLE
    }

    // ---------- Dad's own reminders ----------

    /** The panel behind the dock's "+": he types (or speaks) a reminder and puts it at the top or the bottom. */
    private fun addReminderPanel() {
        if (sheet?.isShowing == true) return
        val dialog = Dialog(this)
        dialog.setCanceledOnTouchOutside(true)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = sheetBackground()
            setPadding(dp(20), dp(8), dp(20), dp(16))
        }
        val handleBar = View(this).apply { background = rounded(HANDLE, null, 2f) }
        val handleParams = LinearLayout.LayoutParams(dp(40), dp(4))
        handleParams.gravity = Gravity.CENTER_HORIZONTAL
        handleParams.bottomMargin = dp(14)
        panel.addView(handleBar, handleParams)
        panel.addView(TextView(this).apply {
            text = "NEW REMINDER"
            textSize = 11f
            typeface = medium
            letterSpacing = 0.12f
            setTextColor(AMBER)
        })
        val title = TextView(this).apply {
            text = "What do you want to remember?"
            textSize = 20f
            typeface = medium
            setTextColor(TEXT)
            setPadding(0, dp(6), 0, dp(10))
        }
        panel.addView(title)
        val words = android.widget.EditText(this).apply {
            hint = "Type here, or tap the microphone"
            textSize = 16f
            setTextColor(TEXT)
            setHintTextColor(MUTED)
            background = rounded(TILE, LINE, 16f)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = 4
            filters = arrayOf(android.text.InputFilter.LengthFilter(200))
        }
        panel.addView(words, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // When he wants to see it: now, tomorrow, or a day he picks. Until then it waits off his screen.
        var showFrom = ""
        val tomorrow = LocalDate.now().plusDays(1)
        val dayName = { day: String ->
            val date = LocalDate.parse(day)
            val name = date.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.UK))
            if (date == tomorrow) "tomorrow ($name)" else name
        }
        panel.addView(TextView(this).apply {
            text = "When do you want to see it?"
            textSize = 14f
            typeface = medium
            setTextColor(TEXT)
            setPadding(0, dp(12), 0, dp(8))
        })
        val whenNote = TextView(this).apply {
            textSize = 13f
            setTextColor(AMBER)
            setPadding(0, dp(8), 0, 0)
            visibility = View.GONE
        }
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val chipViews = mutableListOf<TextView>()
        fun showWhen(pickLabel: String = "Pick a day…") {
            val chosen = when { showFrom.isEmpty() -> 0; showFrom == tomorrow.toString() -> 1; else -> 2 }
            chipViews.forEachIndexed { i, chip ->
                chip.setTextColor(if (i == chosen) AMBER_INK else TEXT)
                chip.background = if (i == chosen) rounded(AMBER, null, 13f) else rounded(TILE, LINE, 13f)
            }
            chipViews[2].text = if (chosen == 2) pickLabel else "Pick a day…"
            whenNote.text = if (showFrom.isEmpty()) "" else "It will show on your screen from ${dayName(showFrom)}."
            whenNote.visibility = if (showFrom.isEmpty()) View.GONE else View.VISIBLE
        }
        listOf("Now", "Tomorrow", "Pick a day…").forEachIndexed { i, label ->
            val chip = TextView(this).apply {
                text = label
                textSize = 14f
                typeface = medium
                gravity = Gravity.CENTER
                maxLines = 1
                isClickable = true
                setOnClickListener {
                    when (i) {
                        0 -> { showFrom = ""; showWhen() }
                        1 -> { showFrom = tomorrow.toString(); showWhen() }
                        else -> {
                            val start = if (showFrom.isEmpty()) tomorrow.plusDays(1) else LocalDate.parse(showFrom)
                            android.app.DatePickerDialog(this@MainActivity, { _, y, m, d ->
                                val date = LocalDate.of(y, m + 1, d)
                                showFrom = date.toString()
                                showWhen(date.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)))
                            }, start.year, start.monthValue - 1, start.dayOfMonth).apply {
                                datePicker.minDate = tomorrow.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                            }.show()
                        }
                    }
                }
            }
            chipViews.add(chip)
            chips.addView(chip, LinearLayout.LayoutParams(0, dp(40), 1f).also { if (i > 0) it.leftMargin = dp(8) })
        }
        showWhen()
        panel.addView(chips)
        panel.addView(whenNote)

        // "Only for me": kept on this phone only, so the family never sees it.
        var onlyMe = false
        val tickBox = ImageView(this).apply {
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        fun showTick() {
            tickBox.setImageDrawable(if (onlyMe) getDrawable(R.drawable.ic_check) else null)
            tickBox.background = if (onlyMe) rounded(AMBER, null, 7f) else rounded(Color.TRANSPARENT, MUTED, 7f)
        }
        showTick()
        val privateRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
            isClickable = true
            setOnClickListener { onlyMe = !onlyMe; showTick() }
        }
        privateRow.addView(tickBox, LinearLayout.LayoutParams(dp(22), dp(22)))
        val privateWords = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        privateWords.addView(TextView(this).apply {
            text = "Only for me"
            textSize = 14f
            typeface = medium
            setTextColor(TEXT)
        })
        privateWords.addView(TextView(this).apply {
            text = "The family will not see it"
            textSize = 12f
            setTextColor(MUTED)
        })
        privateRow.addView(privateWords)
        // Mum's are all on her phone only, so there is nothing to choose.
        if (!mum) panel.addView(privateRow)

        fun add(place: String) {
            val text = words.text.toString().trim()
            if (text.isEmpty()) {
                title.text = "Write something first"
                return
            }
            if (onlyMe || mum) store.addPrivate(text, place, showFrom) else store.addPendingAdd(text, place, showFrom)
            dialog.dismiss()
            render(force = true)
            if (!onlyMe) sync()
            val later = if (showFrom.isEmpty()) "" else " It will show from ${dayName(showFrom)}."
            Toast.makeText(this, (if (onlyMe && !mum) "Added, just for you: $text." else "Added: $text.") + later, Toast.LENGTH_LONG).show()
        }
        fun bigButton(label: String, fill: Int, ink: Int, action: () -> Unit) = TextView(this).apply {
            text = label
            textSize = 15f
            typeface = medium
            gravity = Gravity.CENTER
            setTextColor(ink)
            background = rounded(fill, null, 15f)
            isClickable = true
            setOnClickListener { action() }
        }
        // How important it is sets where it goes: the top (still under the family's reminder 1), the middle of his
        // screen, or the bottom.
        panel.addView(TextView(this).apply {
            text = "How important is this?"
            textSize = 14f
            typeface = medium
            setTextColor(TEXT)
            setPadding(0, dp(14), 0, 0)
        })
        fun answer(label: String, fill: Int, ink: Int, place: String) {
            val button = bigButton(label, fill, ink) { add(place) }
            if (place == "bottom") button.background = rounded(TILE, HANDLE, 15f)
            panel.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).also {
                it.topMargin = dp(8)
            })
        }
        answer("More than anything", AMBER, AMBER_INK, "top")
        answer("Moderately", TEXT, BG, "middle")
        answer("Not critical today", TILE, TEXT, "bottom")
        val cancel = TextView(this).apply {
            text = "Cancel"
            textSize = 14f
            typeface = medium
            gravity = Gravity.CENTER
            setTextColor(MUTED)
            isClickable = true
            setOnClickListener { dialog.dismiss() }
        }
        panel.addView(cancel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)).also { it.topMargin = dp(4) })

        dialog.setOnDismissListener { if (sheet === dialog) sheet = null; render() }
        sheet = dialog
        // Open with the keyboard up, and keep the buttons above it.
        dialog.window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        )
        showAsSheet(dialog, panel)
        words.requestFocus()
    }

    // ---------- The dock: up to 9 apps and the "Add" button, two rows of 5 ----------

    private fun buildDock() {
        dock.removeAllViews()
        val apps = dockApps(this, store)
        // One row of 7. Dad's "Add" button always takes the first place, once reminders are connected.
        val withAdd = store.isConfigured || mum
        val cells = if (withAdd) apps.size + 1 else apps.size
        dock.visibility = if (cells == 0) View.GONE else View.VISIBLE
        if (withAdd) {
            val add = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                isClickable = true
                setOnClickListener { addReminderPanel() }
            }
            add.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_plus)
                // Dad's: a dashed amber square. Mum's: a dashed violet circle.
                val edge = if (mum) Palette.accent else AMBER
                imageTintList = ColorStateList.valueOf(edge)
                background = GradientDrawable().apply {
                    if (mum) shape = GradientDrawable.OVAL else { setColor(TILE); cornerRadius = dpf(15f) }
                    setStroke(dp(2), edge, dpf(4f), dpf(3f))
                }
                setPadding(dp(10), dp(10), dp(10), dp(10))
            }, LinearLayout.LayoutParams(dp(40), dp(40)))
            add.contentDescription = "Add a reminder"
            val params = GridLayout.LayoutParams(GridLayout.spec(0), GridLayout.spec(0, 1f))
            params.width = 0
            params.setMargins(dp(1), 0, dp(1), 0)
            dock.addView(add, params)
        }
        for ((i, app) in apps.withIndex()) {
            val index = if (withAdd) i + 1 else i
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                isClickable = true
                setOnClickListener {
                    app.key?.let { store.recordLaunch(it) }
                    open(Intent(app.intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            val icon = ImageView(this).apply {
                if (app.icon != null) setImageDrawable(app.icon)
                else setImageResource(android.R.drawable.sym_def_app_icon)
            }
            cell.addView(icon, LinearLayout.LayoutParams(dp(40), dp(40)))
            // Hold to pick it up, drag onto another app to swap places. Let go without moving: the menu.
            cell.setOnLongClickListener {
                if (app.key == null) { favouriteMenu(app); return@setOnLongClickListener true }
                swipeRoot.cancelGesture()
                cell.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                cell.startDragAndDrop(android.content.ClipData.newPlainText("app", app.key), BigShadow(icon), app, 0)
                cell.alpha = 0.25f
                true
            }
            cell.setOnDragListener { _, event ->
                val dragged = event.localState as? DockApp ?: return@setOnDragListener false
                when (event.action) {
                    android.view.DragEvent.ACTION_DRAG_STARTED -> true
                    android.view.DragEvent.ACTION_DRAG_ENTERED -> {
                        if (dragged !== app) cell.background = rounded(0x33F6C445, AMBER, 15f)
                        true
                    }
                    android.view.DragEvent.ACTION_DRAG_EXITED -> { cell.background = null; true }
                    android.view.DragEvent.ACTION_DROP -> {
                        cell.background = null
                        if (dragged === app) handler.post { favouriteMenu(app) }
                        else handler.post { moveFavourite(dragged, app) }
                        true
                    }
                    android.view.DragEvent.ACTION_DRAG_ENDED -> {
                        cell.background = null
                        cell.alpha = 1f
                        true
                    }
                    else -> true
                }
            }
            cell.contentDescription = app.label  // icons only, no labels
            val params = GridLayout.LayoutParams(GridLayout.spec(0), GridLayout.spec(index, 1f))
            params.width = 0
            params.setMargins(dp(1), 0, dp(1), 0)
            dock.addView(cell, params)
        }
    }

    /** Puts [moving] where [target] is; the apps in between shift along one place. */
    private fun moveFavourite(moving: DockApp, target: DockApp) {
        val keys = dockApps(this, store).mapNotNull { it.key }.toMutableList()
        val from = keys.indexOf(moving.key)
        val to = keys.indexOf(target.key)
        if (from < 0 || to < 0) return
        keys.add(to, keys.removeAt(from))
        store.dockApps = keys
        buildDock()
    }

    /** The picked-up icon, a little bigger than in the dock, under the finger. */
    private class BigShadow(view: View) : View.DragShadowBuilder(view) {
        override fun onProvideShadowMetrics(size: android.graphics.Point, touch: android.graphics.Point) {
            val v = view
            size.set((v.width * 1.3f).toInt(), (v.height * 1.3f).toInt())
            touch.set(size.x / 2, size.y / 2)
        }

        override fun onDrawShadow(canvas: android.graphics.Canvas) {
            canvas.scale(1.3f, 1.3f)
            view.draw(canvas)
        }
    }

    private fun favouriteMenu(app: DockApp) {
        val key = app.key ?: return
        AlertDialog.Builder(this, Palette.dialogTheme)
            .setTitle(app.label)
            .setItems(arrayOf("Remove from the app row", "Add other apps")) { _, which ->
                when (which) {
                    0 -> { removeFavourite(this, store, key); buildDock() }
                    1 -> openDrawer(focusSearch = false)
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun openFavourites() {
        if (isFinishing) return
        startActivity(Intent(this, FavouritesActivity::class.java))
        overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left_little)
    }

    private fun openDrawer(focusSearch: Boolean) {
        if (isFinishing) return
        startActivity(Intent(this, DrawerActivity::class.java).putExtra(DrawerActivity.FOCUS_SEARCH, focusSearch))
        overridePendingTransition(R.anim.slide_up, 0)
    }

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "That could not be opened", Toast.LENGTH_LONG).show()
        } catch (e: SecurityException) {
            Toast.makeText(this, "That could not be opened", Toast.LENGTH_LONG).show()
        }
    }

    override fun onDestroy() {
        sheet?.dismiss()
        background.shutdown()
        super.onDestroy()
    }
}
