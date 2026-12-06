package app.remindershome

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

private const val INK = 0xFF1F2933.toInt()
private const val SOFT = 0xFF62707D.toInt()
private const val GREEN = 0xFF1F6F4A.toInt()
private const val REFRESH_MILLIS = 60_000L
private const val SECRET_HOLD_MILLIS = 5_000L

class MainActivity : Activity() {
    private lateinit var store: Store
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val background = Executors.newSingleThreadExecutor()
    private var confirmDialog: Dialog? = null
    private var shownSignature = ""
    private var lastError: String? = null

    private val tick = object : Runnable {
        override fun run() {
            sync()
            handler.postDelayed(this, REFRESH_MILLIS)
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(10))
            fitsSystemWindows = true
        }

        root.addView(buildHeader())

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        root.addView(buildAppRow())

        status = TextView(this).apply {
            textSize = 12f
            setTextColor(SOFT)
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, 0)
        }
        root.addView(status)

        setContentView(root)
        render(force = true)
    }

    override fun onResume() {
        super.onResume()
        if (!store.isConfigured) {
            startActivity(Intent(this, SetupActivity::class.java))
            return
        }
        render(force = true)
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        super.onPause()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        // Home button pressed while already here: close any open question and refresh.
        confirmDialog?.dismiss()
        sync()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // This is the home screen. Back does nothing.
    }

    // ---------- Header: day, date and time ----------

    private fun buildHeader(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(10))
        }
        box.addView(TextClock(this).apply {
            format12Hour = "EEEE d MMMM"
            format24Hour = "EEEE d MMMM"
            textSize = 26f
            setTextColor(INK)
            typeface = Typeface.DEFAULT_BOLD
        })
        box.addView(TextClock(this).apply {
            format12Hour = "h:mm a"
            format24Hour = "HH:mm"
            textSize = 22f
            setTextColor(SOFT)
        })
        // Hidden door for the family: hold the date for 5 seconds.
        val open = Runnable { showFamilyMenu() }
        box.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> handler.postDelayed(open, SECRET_HOLD_MILLIS)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> handler.removeCallbacks(open)
            }
            true
        }
        return box
    }

    private fun showFamilyMenu() {
        val options = arrayOf("All apps", "Refresh now", "Connection setup", "Choose home app", "Phone settings")
        AlertDialog.Builder(this)
            .setTitle("Family menu")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> startActivity(Intent(this, AppsActivity::class.java))
                    1 -> sync(announce = true)
                    2 -> startActivity(Intent(this, SetupActivity::class.java))
                    3 -> open(Intent(Settings.ACTION_HOME_SETTINGS))
                    4 -> open(Intent(Settings.ACTION_SETTINGS))
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    // ---------- Reminders ----------

    private fun render(force: Boolean = false) {
        val reminders = store.visible()
        val signature = reminders.joinToString("|") { "${it.id}:${it.text}:${it.detail}:${it.prominence}" }
        if (!force && signature == shownSignature) {
            updateStatus()
            return
        }
        shownSignature = signature

        list.removeAllViews()
        if (reminders.isEmpty()) {
            list.addView(TextView(this).apply {
                text = if (store.isConfigured) "Nothing to remember right now." else "Not set up yet."
                textSize = 26f
                setTextColor(SOFT)
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        for (reminder in reminders) {
            val weight = when (reminder.prominence) {
                "big" -> 2.2f
                "quiet" -> 0.6f
                else -> 1f
            }
            val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, weight)
            params.bottomMargin = dp(10)
            list.addView(buildCard(reminder), params)
        }
        updateStatus()
    }

    private fun rounded(fill: Int, stroke: Int, radiusDp: Int = 20): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(2), stroke)
        }

    private fun buildCard(reminder: Reminder): View {
        val big = reminder.prominence == "big"
        val quiet = reminder.prominence == "quiet"

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(10), dp(12), dp(10))
            background = when {
                big -> rounded(0xFFFFE08A.toInt(), 0xFFE0B93F.toInt())
                quiet -> rounded(0xFFECEEF0.toInt(), 0xFFDFE3E8.toInt())
                else -> rounded(0xFFFFFFFF.toInt(), 0xFFDFE3E8.toInt())
            }
        }

        val words = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        words.addView(TextView(this).apply {
            text = reminder.text
            setTextColor(INK)
            typeface = if (quiet) Typeface.DEFAULT else Typeface.DEFAULT_BOLD
            setAutoSizeTextTypeUniformWithConfiguration(
                if (quiet) 14 else 18, if (big) 44 else if (quiet) 20 else 30, 1,
                android.util.TypedValue.COMPLEX_UNIT_SP
            )
            maxLines = if (big) 4 else if (quiet) 2 else 3
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        if (reminder.detail.isNotBlank() && !quiet) {
            words.addView(TextView(this).apply {
                text = reminder.detail
                setTextColor(INK)
                textSize = if (big) 20f else 17f
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
        }
        card.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))

        val done = TextView(this).apply {
            text = "Done?"
            textSize = if (quiet) 16f else 19f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(GREEN)
            gravity = Gravity.CENTER
            background = rounded(0xFFFFFFFF.toInt(), GREEN, 14)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setOnClickListener { askIfDone(reminder) }
        }
        val doneParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        doneParams.leftMargin = dp(10)
        card.addView(done, doneParams)
        return card
    }

    // ---------- "Is it really done?" ----------

    private fun askIfDone(reminder: Reminder) {
        if (confirmDialog?.isShowing == true) return
        val dialog = Dialog(this, android.R.style.Theme_Material_Light_NoActionBar)
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        dialog.setCancelable(true)

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(28), dp(22), dp(24))
            setBackgroundColor(0xFFF6F4EF.toInt())
            fitsSystemWindows = true
        }

        column.addView(TextView(this).apply {
            text = "Is this really done?"
            textSize = 32f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(INK)
        })

        val quote = TextView(this).apply {
            text = reminder.text
            textSize = 30f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(INK)
            gravity = Gravity.CENTER
            background = rounded(0xFFFFE08A.toInt(), 0xFFE0B93F.toInt())
            setPadding(dp(18), dp(22), dp(18), dp(22))
        }
        val quoteScroll = ScrollView(this).apply { addView(quote) }
        val quoteParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        quoteParams.topMargin = dp(18)
        column.addView(quoteScroll, quoteParams)

        column.addView(TextView(this).apply {
            text = "If you say yes, it will go away from your screen.\nOnly say yes if you have finished it."
            textSize = 21f
            setTextColor(INK)
            setPadding(0, dp(18), 0, dp(18))
        })

        val notYet = TextView(this).apply {
            text = "Not yet. Keep it."
            textSize = 26f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            background = rounded(INK, INK, 18)
            setOnClickListener { dialog.dismiss() }
        }
        column.addView(notYet, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(110)))

        val hold = HoldButton(this)
        val holdParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        holdParams.topMargin = dp(18)
        column.addView(hold, holdParams)

        hold.onHeld = {
            store.addPending(reminder.id)
            render()
            sync()
            showThanks(dialog, reminder)
        }

        dialog.setContentView(column)
        dialog.setOnDismissListener {
            if (confirmDialog === dialog) confirmDialog = null
            render()
        }
        confirmDialog = dialog
        dialog.show()
    }

    private fun showThanks(dialog: Dialog, reminder: Reminder) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(28), dp(28), dp(28))
            setBackgroundColor(0xFFE3EFE8.toInt())
        }
        box.addView(TextView(this).apply {
            text = "✓"
            textSize = 90f
            setTextColor(GREEN)
            gravity = Gravity.CENTER
        })
        box.addView(TextView(this).apply {
            text = "Thank you.\nThat is done."
            textSize = 34f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(INK)
            gravity = Gravity.CENTER
        })
        box.addView(TextView(this).apply {
            text = reminder.text
            textSize = 22f
            setTextColor(SOFT)
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
        })
        dialog.setContentView(
            box, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        handler.postDelayed({ if (dialog.isShowing && !isFinishing && !isDestroyed) dialog.dismiss() }, 3000)
    }

    // ---------- Sync with the family list ----------

    private fun sync(announce: Boolean = false) {
        if (!store.isConfigured) return
        background.execute {
            var error: String? = null
            try {
                for ((id, time) in store.pending) {
                    if (Api.complete(store, id, time)) store.removePending(id)
                }
                // Only replace the list once every completion has reached the server,
                // otherwise a finished reminder could come back on screen.
                if (store.pending.isEmpty()) {
                    store.cached = Api.fetch(store)
                    store.lastSync = System.currentTimeMillis()
                } else {
                    error = "Waiting to send a completed reminder"
                }
            } catch (e: Exception) {
                error = e.message ?: "No connection"
            }
            handler.post {
                if (isFinishing || isDestroyed) return@post
                lastError = error
                val open = confirmDialog?.isShowing == true
                if (!open) render() else updateStatus()
                if (announce) {
                    Toast.makeText(this, error ?: "Up to date", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun updateStatus() {
        val last = store.lastSync
        val time = if (last == 0L) "never" else SimpleDateFormat("EEE HH:mm", Locale.UK).format(Date(last))
        status.text = if (lastError == null) "Updated $time" else "Updated $time (offline)"
    }

    // ---------- The four apps ----------

    private class Shortcut(val label: String, val intent: Intent?, val icon: Drawable?)

    private fun launchFor(vararg packages: String): Intent? =
        packages.firstNotNullOfOrNull { packageManager.getLaunchIntentForPackage(it) }

    private fun iconFor(intent: Intent?): Drawable? {
        if (intent == null) return null
        return try {
            packageManager.resolveActivity(intent, 0)?.loadIcon(packageManager)
        } catch (e: Exception) {
            null
        }
    }

    private fun shortcuts(): List<Shortcut> {
        val phone = Intent(Intent.ACTION_DIAL)
        val whatsapp = launchFor("com.whatsapp", "com.whatsapp.w4b")
        val camera = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        val photos = launchFor(
            "com.google.android.apps.photos", "com.sec.android.gallery3d",
            "com.miui.gallery", "com.oneplus.gallery", "com.motorola.gallery"
        ) ?: Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY)
        return listOf(
            Shortcut("Phone", phone, iconFor(phone)),
            Shortcut("WhatsApp", whatsapp, iconFor(whatsapp)),
            Shortcut("Camera", camera, iconFor(camera)),
            Shortcut("Photos", photos, iconFor(photos)),
        )
    }

    private fun buildAppRow(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, 0)
        }
        for (shortcut in shortcuts()) {
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(2), dp(8), dp(2), dp(8))
                background = rounded(0xFFFFFFFF.toInt(), 0xFFDFE3E8.toInt(), 16)
                setOnClickListener {
                    if (shortcut.intent == null) {
                        Toast.makeText(context, "${shortcut.label} is not installed", Toast.LENGTH_LONG).show()
                    } else {
                        open(Intent(shortcut.intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
            }
            cell.addView(ImageView(this).apply {
                if (shortcut.icon != null) setImageDrawable(shortcut.icon)
                else setImageResource(android.R.drawable.sym_def_app_icon)
            }, LinearLayout.LayoutParams(dp(52), dp(52)))
            cell.addView(TextView(this).apply {
                text = shortcut.label
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(INK)
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(0, dp(4), 0, 0)
            })
            val params = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            params.marginStart = dp(4)
            params.marginEnd = dp(4)
            row.addView(cell, params)
        }
        return row
    }

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "That could not be opened", Toast.LENGTH_LONG).show()
        }
    }

    override fun onDestroy() {
        confirmDialog?.dismiss()
        background.shutdown()
        super.onDestroy()
    }
}
