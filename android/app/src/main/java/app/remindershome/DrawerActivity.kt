package app.remindershome

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.SearchManager
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

private const val D_BG = 0xFF0D0E11.toInt()
private const val D_SURFACE = 0xFF17191E.toInt()
private const val D_TILE = 0xFF22252C.toInt()
private const val D_LINE = 0xFF262930.toInt()
private const val D_HANDLE = 0xFF3A3E48.toInt()
private const val D_TEXT = 0xFFF3F4F6.toInt()
private const val D_MUTED = 0xFF8C93A0.toInt()
private const val D_LABEL = 0xFFA9AFBA.toInt()
private const val D_FAINT = 0xFF5B616D.toInt()
private const val D_GREEN = 0xFF34D399.toInt()
private const val D_BLUE = 0xFF7CC4FF.toInt()

private const val CONTACTS_REQUEST = 7

/** All apps in a grid, with a search box: apps first, then settings, then contacts, then Google. */
class DrawerActivity : Activity() {
    companion object {
        const val FOCUS_SEARCH = "focusSearch"
        /** Opened to choose an app for the Favourites page: tapping an app returns its key as [PICKED]. */
        const val PICK = "pick"
        const val PICKED = "picked"
    }

    private class App(val label: String, val key: String, val intent: Intent, var icon: Drawable? = null)

    private class SettingsItem(val label: String, val action: String, val words: String)

    /** One row of the search results. */
    private sealed class Row {
        class Header(val title: String) : Row()
        class AppRow(val app: App) : Row()
        class SettingRow(val item: SettingsItem) : Row()
        class ContactRow(val name: String, val detail: String, val uri: Uri, val photo: String?) : Row()
        object AllowContacts : Row()
        class WebRow(val query: String) : Row()
    }

    private lateinit var store: Store
    private val picking: Boolean get() = intent.getBooleanExtra(PICK, false)
    private lateinit var search: EditText
    private lateinit var grid: ListView
    private lateinit var results: ListView
    private lateinit var allLabel: View
    private lateinit var recentBox: LinearLayout
    private lateinit var recentRow: LinearLayout
    /** Every app on the phone, and the ones shown (not hidden). */
    private var allApps: List<App> = emptyList()
    private var apps: List<App> = emptyList()
    private val hidden: List<App> get() = allApps.filter { it.key in store.hiddenApps }
    private var rows: List<Row> = emptyList()
    private val main = Handler(Looper.getMainLooper())
    private val background = Executors.newSingleThreadExecutor()
    private var searchVersion = 0

    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private val settings = listOf(
        SettingsItem("Wi-Fi", Settings.ACTION_WIFI_SETTINGS, "wifi wireless internet network"),
        SettingsItem("Bluetooth", Settings.ACTION_BLUETOOTH_SETTINGS, "headphones hearing aid car pair"),
        SettingsItem("Mobile data", Settings.ACTION_DATA_ROAMING_SETTINGS, "4g 5g roaming sim network"),
        SettingsItem("Aeroplane mode", Settings.ACTION_AIRPLANE_MODE_SETTINGS, "airplane flight mode"),
        SettingsItem("Display and brightness", Settings.ACTION_DISPLAY_SETTINGS, "screen brightness dark font size text"),
        SettingsItem("Sound and volume", Settings.ACTION_SOUND_SETTINGS, "volume ringtone ring loud quiet vibrate"),
        SettingsItem("Do not disturb", Settings.ACTION_SOUND_SETTINGS, "silent quiet dnd"),
        SettingsItem("Battery", Settings.ACTION_BATTERY_SAVER_SETTINGS, "power charge saver"),
        SettingsItem("Notifications", Settings.ACTION_SETTINGS, "alerts notification"),
        SettingsItem("Apps", Settings.ACTION_APPLICATION_SETTINGS, "applications uninstall"),
        SettingsItem("Location", Settings.ACTION_LOCATION_SOURCE_SETTINGS, "gps where"),
        SettingsItem("Security and lock screen", Settings.ACTION_SECURITY_SETTINGS, "password pin fingerprint lock"),
        SettingsItem("Accessibility", Settings.ACTION_ACCESSIBILITY_SETTINGS, "hearing vision magnify talkback"),
        SettingsItem("Date and time", Settings.ACTION_DATE_SETTINGS, "clock time zone"),
        SettingsItem("Language and keyboard", Settings.ACTION_LOCALE_SETTINGS, "language keyboard input"),
        SettingsItem("Storage", Settings.ACTION_INTERNAL_STORAGE_SETTINGS, "space memory full"),
        SettingsItem("Cast screen", Settings.ACTION_CAST_SETTINGS, "tv chromecast mirror"),
        SettingsItem("Background photo", Background.PICK_ACTION, "background wallpaper picture photo image"),
        SettingsItem("Home app", Settings.ACTION_HOME_SETTINGS, "launcher home screen"),
        SettingsItem("About phone", Settings.ACTION_DEVICE_INFO_SETTINGS, "phone number model version"),
        SettingsItem("All settings", Settings.ACTION_SETTINGS, "settings preferences options"),
    )

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun rounded(fill: Int, radiusDp: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radiusDp).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)

        val root = SwipeLayout(this, upward = false).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(D_BG)
            setPadding(dp(20), dp(14), dp(20), 0)
            fitsSystemWindows = true
            onSwipe = { finish() }
        }

        val handleBar = View(this).apply { background = rounded(D_HANDLE, 2) }
        val handleParams = LinearLayout.LayoutParams(dp(36), dp(4))
        handleParams.gravity = Gravity.CENTER_HORIZONTAL
        handleParams.bottomMargin = dp(18)
        root.addView(handleBar, handleParams)

        root.addView(buildSearchField())

        // Most used: up to 8 apps he opens most and lately, above the full list, topped up with his favourites.
        recentBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(TextView(context).apply {
                text = "MOST USED"
                textSize = 12f
                typeface = medium
                letterSpacing = 0.14f
                setTextColor(D_MUTED)
                setPadding(dp(4), dp(18), dp(4), dp(14))
            })
        }
        recentRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(6))
        }
        recentBox.addView(recentRow)
        recentBox.addView(View(this).apply { setBackgroundColor(D_LINE) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))

        allLabel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(18), dp(4), dp(14))
            addView(TextView(context).apply {
                text = "ALL APPS"
                textSize = 12f
                typeface = medium
                letterSpacing = 0.14f
                setTextColor(D_MUTED)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(context).apply {
                text = "Hold an app for more"
                textSize = 12f
                setTextColor(D_FAINT)
            })
        }

        // Most used and the "All apps" heading scroll away with the list (they are its header).
        val listTop = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        listTop.addView(recentBox)
        listTop.addView(allLabel)

        val body = FrameLayout(this)
        grid = ListView(this).apply {
            divider = null
            selector = rounded(Color.TRANSPARENT, 0)
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(0, 0, 0, dp(24))
            addHeaderView(listTop, null, false)
            adapter = rowsAdapter
        }
        // Swipe down closes All apps whenever the visible list is at its top, even mid-search.
        // Starting above the list (handle, search box, recently used) always closes it.
        root.canSwipe = { x, y ->
            val list: View = if (results.visibility == View.VISIBLE) results else grid
            !list.contains(x, y) || !list.canScrollVertically(-1)
        }
        results = ListView(this).apply {
            divider = null
            selector = rounded(Color.TRANSPARENT, 0)
            isVerticalScrollBarEnabled = false
            adapter = resultsAdapter
            visibility = View.GONE
            setOnItemClickListener { _, _, position, _ -> openRow(rows[position]) }
            setOnItemLongClickListener { _, _, position, _ ->
                val row = rows[position]
                if (row is Row.AppRow) { appMenu(row.app); true } else false
            }
        }
        body.addView(grid)
        body.addView(results)
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        setContentView(root)
        loadApps()

        if (picking) Toast.makeText(this, "Tap the app to add", Toast.LENGTH_LONG).show()
        if (intent.getBooleanExtra(FOCUS_SEARCH, false)) {
            search.requestFocus()
            main.postDelayed({
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
                    .showSoftInput(search, InputMethodManager.SHOW_IMPLICIT)
            }, 250)
        }
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(0, R.anim.slide_down)
    }

    override fun onDestroy() {
        background.shutdown()
        super.onDestroy()
    }

    // ---------- Search box ----------

    private fun buildSearchField(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(D_SURFACE, 26, D_LINE)
            setPadding(dp(18), 0, dp(14), 0)
        }
        box.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_search)
            imageTintList = ColorStateList.valueOf(D_MUTED)
        }, LinearLayout.LayoutParams(dp(18), dp(18)))

        search = EditText(this).apply {
            hint = "Search apps, contacts and the web"
            setHintTextColor(D_MUTED)
            setTextColor(D_TEXT)
            textSize = 16f
            background = null
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_GO
            setPadding(dp(10), 0, dp(10), 0)
            setOnEditorActionListener { _, actionId, event ->
                val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
                if (actionId == EditorInfo.IME_ACTION_GO || enter) {
                    rows.firstOrNull { it !is Row.Header }?.let { openRow(it) }
                    true
                } else false
            }
        }
        box.addView(search, LinearLayout.LayoutParams(0, dp(52), 1f))

        val clear = TextView(this).apply {
            text = "Clear"
            textSize = 13f
            setTextColor(D_MUTED)
            visibility = View.GONE
            setPadding(dp(6), dp(10), dp(4), dp(10))
            setOnClickListener { search.setText("") }
        }
        box.addView(clear)

        search.setOnFocusChangeListener { _, focused ->
            box.background = rounded(D_SURFACE, 26, if (focused) D_GREEN else D_LINE)
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val query = s?.toString()?.trim() ?: ""
                clear.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
                runSearch(query)
            }
        })
        return box
    }

    // ---------- Apps ----------

    private fun loadApps() {
        background.execute {
            val pm = packageManager
            val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val list = pm.queryIntentActivities(query, 0)
                .filter { it.activityInfo.packageName != packageName }
                .map {
                    val key = "${it.activityInfo.packageName}/${it.activityInfo.name}"
                    val intent = Intent(Intent.ACTION_MAIN)
                        .addCategory(Intent.CATEGORY_LAUNCHER)
                        .setClassName(it.activityInfo.packageName, it.activityInfo.name)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                    App(it.loadLabel(pm).toString(), key, intent).also { app ->
                        app.icon = try { it.loadIcon(pm) } catch (e: Exception) { null }
                    }
                }
                .sortedBy { it.label.lowercase() }
            main.post {
                if (isFinishing || isDestroyed) return@post
                allApps = list
                refreshApps()
                showRecent()
                runSearch(search.text.toString().trim())
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (apps.isNotEmpty()) showRecent()
    }

    private fun launch(app: App) {
        if (picking) {
            // Choosing an app for the Favourites page: hand it back instead of opening it.
            setResult(RESULT_OK, Intent().putExtra(PICKED, app.key))
            finish()
            return
        }
        store.recordLaunch(app.key)
        open(app.intent)
    }

    private fun showRecent() {
        val usage = store.usage()
        val used = apps.filter { (usage[it.key] ?: 0.0) > 0.05 }.sortedByDescending { usage[it.key] }
        // Until he has used enough apps here, his favourites (the dock) fill the empty places.
        val favourites = dockApps(this, store).mapNotNull { fav -> fav.key }
            .mapNotNull { key -> apps.firstOrNull { it.key == key || it.key.substringBefore('/') == key.substringBefore('/') } }
        val top = (used + favourites).distinct().take(8)
        recentRow.removeAllViews()
        for (rowApps in top.chunked(4)) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 0, 0, dp(12))
            }
            for (app in rowApps) {
                val cell = gridAdapter.getView(apps.indexOf(app), null, row)
                cell.isClickable = true
                cell.setOnClickListener { launch(app) }
                cell.setOnLongClickListener { appMenu(app); true }
                row.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            // Keep 4 equal columns, lined up with the grid below, even with fewer apps.
            repeat(4 - rowApps.size) { row.addView(View(this), LinearLayout.LayoutParams(0, 0, 1f)) }
            recentRow.addView(row)
        }
        val searching = search.text.isNotEmpty()
        recentBox.visibility = if (top.isEmpty() || searching) View.GONE else View.VISIBLE
    }

    /** Shows every app except hidden ones, and redraws the grid and Most used. */
    private fun refreshApps() {
        val hiddenKeys = store.hiddenApps
        apps = allApps.filter { it.key !in hiddenKeys }
        gridAdapter.notifyDataSetChanged()
        rowsAdapter.notifyDataSetChanged()
        showRecent()
    }

    private fun setHidden(app: App, hide: Boolean) {
        store.hiddenApps = if (hide) store.hiddenApps + app.key else store.hiddenApps - app.key
        refreshApps()
        runSearch(search.text.toString().trim())
        Toast.makeText(this, if (hide) "Hidden. Find it under Hidden apps at the end of the list."
            else "Back in the app list", Toast.LENGTH_LONG).show()
    }

    /** The "Hidden apps" tile at the end of the list: open one, or put it back in the list. */
    private fun hiddenAppsMenu() {
        val list = hidden
        if (list.isEmpty()) return
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Hidden apps")
            .setItems(list.map { it.label }.toTypedArray()) { _, which ->
                val app = list[which]
                AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle(app.label)
                    .setItems(arrayOf("Open", "Show in app list")) { _, choice ->
                        if (choice == 0) launch(app) else setHidden(app, false)
                    }
                    .setNegativeButton("Close", null)
                    .show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun appMenu(app: App) {
        if (picking) { launch(app); return }
        val key = app.key
        val inRow = isFavourite(this, store, key)
        val onPage = key in store.pageApps
        val options = arrayOf(
            if (inRow) "Remove from the app row" else "Add to the app row",
            if (onPage) "Remove from Favourites page" else "Add to Favourites page",
            "Hide from app list",
            "App info",
        )
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(app.label)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> if (inRow) {
                        removeFavourite(this, store, key)
                        Toast.makeText(this, "Removed from the app row", Toast.LENGTH_SHORT).show()
                    } else if (addFavourite(this, store, key)) {
                        Toast.makeText(this, "Added to the app row", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(
                            this, "The app row is full ($DOCK_SIZE). Remove one first.", Toast.LENGTH_LONG
                        ).show()
                    }
                    1 -> if (onPage) {
                        store.pageApps = store.pageApps - key
                        Toast.makeText(this, "Removed from Favourites page", Toast.LENGTH_SHORT).show()
                    } else if (store.pageApps.size >= PAGE_SIZE) {
                        Toast.makeText(this, "Favourites page is full ($PAGE_SIZE). Remove one first.", Toast.LENGTH_LONG).show()
                    } else {
                        store.pageApps = store.pageApps + key
                        Toast.makeText(this, "Added to Favourites page", Toast.LENGTH_SHORT).show()
                    }
                    2 -> setHidden(app, true)
                    3 -> open(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                            .setData(Uri.parse("package:" + key.substringBefore('/')))
                    )
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    /** The app grid as rows of 4, so it can sit in a list under a header that scrolls away. */
    private val rowsAdapter = object : BaseAdapter() {
        override fun getCount() = (gridAdapter.count + 3) / 4
        override fun getItem(position: Int) = position
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = LinearLayout(this@DrawerActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 0, 0, dp(22))
            }
            for (column in 0 until 4) {
                val index = position * 4 + column
                val params = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                params.setMargins(dp(4), 0, dp(4), 0)
                if (index >= gridAdapter.count) {
                    row.addView(View(this@DrawerActivity), params)
                    continue
                }
                val cell = gridAdapter.getView(index, null, row)
                cell.isClickable = true
                cell.setOnClickListener { if (index < apps.size) launch(apps[index]) else hiddenAppsMenu() }
                cell.setOnLongClickListener {
                    if (index < apps.size) appMenu(apps[index]) else hiddenAppsMenu()
                    true
                }
                row.addView(cell, params)
            }
            return row
        }
    }

    private val gridAdapter = object : BaseAdapter() {
        // One more place at the end for "Hidden apps", when any are hidden.
        override fun getCount() = apps.size + if (allApps.size > apps.size) 1 else 0
        override fun getItem(position: Int): Any = if (position < apps.size) apps[position] else "hidden"
        override fun getViewTypeCount() = 1
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val cell = (convertView as? LinearLayout) ?: LinearLayout(this@DrawerActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(ImageView(context), LinearLayout.LayoutParams(dp(52), dp(52)))
                addView(TextView(context).apply {
                    textSize = 11f
                    typeface = medium
                    setTextColor(D_LABEL)
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, dp(6), 0, 0)
                })
            }
            val iconView = cell.getChildAt(0) as ImageView
            if (position >= apps.size) {
                iconView.setImageResource(R.drawable.ic_hidden)
                iconView.background = rounded(D_TILE, 16)
                iconView.setPadding(dp(13), dp(13), dp(13), dp(13))
                (cell.getChildAt(1) as TextView).text = "Hidden apps (${allApps.size - apps.size})"
                return cell
            }
            val app = apps[position]
            iconView.background = null
            iconView.setPadding(0, 0, 0, 0)
            iconView.setImageDrawable(app.icon)
            (cell.getChildAt(1) as TextView).text = app.label
            return cell
        }
    }

    // ---------- Search ----------

    private fun hasContactsPermission() =
        checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    private fun runSearch(query: String) {
        val empty = query.isEmpty()
        grid.visibility = if (empty) View.VISIBLE else View.GONE
        allLabel.visibility = if (empty) View.VISIBLE else View.GONE
        if (empty) showRecent() else recentBox.visibility = View.GONE
        results.visibility = if (empty) View.GONE else View.VISIBLE
        if (empty) return

        val version = ++searchVersion
        val q = query.lowercase()
        // Apps: names starting with the text first, then any word starting with it, then anywhere.
        val appMatches = apps.mapNotNull { app ->
            val label = app.label.lowercase()
            val rank = when {
                label.startsWith(q) -> 0
                label.split(' ', '-', '.').any { it.startsWith(q) } -> 1
                label.contains(q) -> 2
                else -> return@mapNotNull null
            }
            rank to app
        }.let { found ->
            val usage = store.usage()
            found.sortedWith(compareBy({ it.first }, { -(usage[it.second.key] ?: 0.0) })).map { it.second }
        }
        val settingMatches = settings.filter {
            it.label.lowercase().contains(q) || it.words.split(' ').any { w -> w.startsWith(q) }
        }.take(5)

        val canSearchContacts = hasContactsPermission()
        background.execute {
            val contacts = if (canSearchContacts) findContacts(query) else emptyList()
            main.post {
                if (version != searchVersion || isFinishing || isDestroyed) return@post
                val list = mutableListOf<Row>()
                if (appMatches.isNotEmpty()) {
                    list.add(Row.Header("Apps"))
                    appMatches.forEach { list.add(Row.AppRow(it)) }
                }
                if (settingMatches.isNotEmpty()) {
                    list.add(Row.Header("Settings"))
                    settingMatches.forEach { list.add(Row.SettingRow(it)) }
                }
                if (contacts.isNotEmpty()) {
                    list.add(Row.Header("Contacts"))
                    list.addAll(contacts)
                } else if (!canSearchContacts) {
                    list.add(Row.Header("Contacts"))
                    list.add(Row.AllowContacts)
                }
                list.add(Row.Header("Search the web"))
                list.add(Row.WebRow(query))
                rows = list
                resultsAdapter.notifyDataSetChanged()
                results.setSelection(0)
            }
        }
    }

    private fun findContacts(query: String): List<Row.ContactRow> {
        val found = mutableListOf<Row.ContactRow>()
        try {
            val uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_FILTER_URI, Uri.encode(query))
            val columns = arrayOf(
                ContactsContract.Contacts._ID,
                ContactsContract.Contacts.LOOKUP_KEY,
                ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
                ContactsContract.Contacts.PHOTO_THUMBNAIL_URI,
                ContactsContract.Contacts.HAS_PHONE_NUMBER,
            )
            contentResolver.query(uri, columns, null, null, null)?.use { c ->
                while (c.moveToNext() && found.size < 6) {
                    val id = c.getLong(0)
                    val name = c.getString(2) ?: continue
                    val lookup = ContactsContract.Contacts.getLookupUri(id, c.getString(1))
                        ?: ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, id)
                    val number = if (c.getInt(4) > 0) firstNumber(id) else ""
                    found.add(Row.ContactRow(name, number, lookup, c.getString(3)))
                }
            }
        } catch (e: Exception) {
            // Contacts are a bonus: search still works without them.
        }
        return found
    }

    private fun firstNumber(contactId: Long): String {
        contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
            "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
            arrayOf(contactId.toString()), null,
        )?.use { if (it.moveToFirst()) return it.getString(0) ?: "" }
        return ""
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == CONTACTS_REQUEST) runSearch(search.text.toString().trim())
    }

    private fun openRow(row: Row) {
        when (row) {
            is Row.Header -> {}
            is Row.AppRow -> launch(row.app)
            is Row.SettingRow -> if (picking) {} else if (row.item.action == Background.PICK_ACTION) {
                startActivity(Intent(this, MainActivity::class.java).setAction(Background.PICK_ACTION))
            } else {
                open(Intent(row.item.action))
            }
            is Row.ContactRow -> if (!picking) open(Intent(Intent.ACTION_VIEW, row.uri))
            is Row.AllowContacts -> requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), CONTACTS_REQUEST)
            is Row.WebRow -> if (!picking) {
                val webSearch = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, row.query)
                if (webSearch.resolveActivity(packageManager) != null) open(webSearch)
                else open(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(row.query))))
            }
        }
    }

    private fun open(intent: Intent) {
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Toast.makeText(this, "That could not be opened", Toast.LENGTH_LONG).show()
        }
    }

    private val resultsAdapter = object : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(position: Int) = if (rows[position] is Row.Header) 0 else 1
        override fun isEnabled(position: Int) = rows[position] !is Row.Header

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = rows[position]
            if (row is Row.Header) {
                val header = (convertView as? TextView) ?: TextView(this@DrawerActivity).apply {
                    textSize = 12f
                    typeface = medium
                    letterSpacing = 0.14f
                    setTextColor(D_MUTED)
                }
                header.text = row.title.uppercase()
                header.setPadding(dp(4), if (position == 0) dp(18) else dp(22), dp(4), dp(8))
                return header
            }
            val view = (convertView as? LinearLayout) ?: LinearLayout(this@DrawerActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(8), dp(10), dp(8))
                addView(ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_INSIDE },
                    LinearLayout.LayoutParams(dp(40), dp(40)))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(14), 0, 0, 0)
                    addView(TextView(context).apply {
                        textSize = 16f; typeface = medium; setTextColor(D_TEXT)
                        maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    })
                    addView(TextView(context).apply {
                        textSize = 13f; setTextColor(D_MUTED)
                        maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    })
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            val icon = view.getChildAt(0) as ImageView
            val words = view.getChildAt(1) as LinearLayout
            val title = words.getChildAt(0) as TextView
            val sub = words.getChildAt(1) as TextView
            // The first result is what Enter opens, so it is highlighted.
            val first = rows.indexOfFirst { it !is Row.Header } == position
            view.background = if (first) rounded(D_SURFACE, 16, D_LINE) else null
            icon.imageTintList = null
            icon.background = null
            icon.setPadding(0, 0, 0, 0)

            fun tinted(res: Int, tint: Int) {
                icon.setImageResource(res)
                icon.imageTintList = ColorStateList.valueOf(tint)
                icon.background = rounded(D_TILE, 13)
                icon.setPadding(dp(10), dp(10), dp(10), dp(10))
            }
            when (row) {
                is Row.AppRow -> { icon.setImageDrawable(row.app.icon); title.text = row.app.label; sub.text = "" }
                is Row.SettingRow -> { tinted(R.drawable.ic_settings, D_LABEL); title.text = row.item.label; sub.text = "Settings" }
                is Row.ContactRow -> {
                    if (row.photo != null) {
                        icon.setImageURI(Uri.parse(row.photo))
                        icon.clipToOutline = true
                        icon.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(D_TILE) }
                    } else {
                        tinted(R.drawable.ic_person, 0xFFC4B5FD.toInt())
                        icon.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF3B2F5C.toInt()) }
                    }
                    title.text = row.name
                    sub.text = row.detail
                }
                is Row.AllowContacts -> {
                    tinted(R.drawable.ic_person, D_LABEL)
                    title.text = "Search your contacts too"
                    sub.text = "Tap to allow"
                }
                is Row.WebRow -> {
                    tinted(R.drawable.ic_search, D_BLUE)
                    title.text = "Search Google for “${row.query}”"
                    sub.text = ""
                }
                is Row.Header -> {}
            }
            sub.visibility = if (sub.text.isNullOrEmpty()) View.GONE else View.VISIBLE
            return view
        }
    }
}

/**
 * A column that reports a vertical swipe (up or down) when [canSwipe] allows it (given where the finger went
 * down, on screen), and a long, still press ([holdMillis]).
 * It watches touches in dispatchTouchEvent, before any child sees them: a scrolling list inside would
 * otherwise claim the finger after a few pixels and the swipe would never be noticed.
 */
class SwipeLayout(context: android.content.Context, private val upward: Boolean) : LinearLayout(context) {
    var onSwipe: (() -> Unit)? = null
    var canSwipe: (Float, Float) -> Boolean = { _, _ -> true }
    /** A sideways swipe: true when the finger moved to the right. */
    var onSwipeSideways: ((Boolean) -> Unit)? = null
    /** How long the finger must stay still for [onLongPress]. */
    var holdMillis = 700L
    /** Called after a still, long press, with the screen position. */
    var onLongPress: ((Float, Float) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
    private val distance = 50 * density      // a slow swipe
    private val flickDistance = 26 * density // or a short, quick flick
    private val wobble = 24 * density        // a finger held still for seconds drifts a little
    private var startX = 0f
    private var startY = 0f
    private var startTime = 0L
    private var allowed = false
    private var fired = false
    private var rawX = 0f
    private var rawY = 0f
    private val longPress = Runnable { onLongPress?.invoke(rawX, rawY) }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.x; startY = event.y; startTime = event.eventTime
                rawX = event.rawX; rawY = event.rawY
                fired = false
                // Decided at the start: a list scrolled part-way keeps the gesture for itself.
                allowed = canSwipe(event.rawX, event.rawY)
                if (onLongPress != null) postDelayed(longPress, holdMillis)
            }
            MotionEvent.ACTION_MOVE -> {
                if (fired) return true
                val dx = event.x - startX
                val dy = if (upward) startY - event.y else event.y - startY
                if (Math.abs(dx) > wobble || Math.abs(event.y - startY) > wobble) removeCallbacks(longPress)
                if (allowed && dy > distance && dy > Math.abs(dx)) return fire(event)
                if (onSwipeSideways != null && Math.abs(dx) > distance && Math.abs(dx) > Math.abs(event.y - startY) * 1.5f) {
                    return fire(event) { onSwipeSideways?.invoke(dx > 0) }
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                if (fired) return true
                val dx = event.x - startX
                val dy = if (upward) startY - event.y else event.y - startY
                val quick = event.eventTime - startTime < 350
                if (allowed && quick && dy > flickDistance && dy > Math.abs(dx)) return fire(event)
                if (onSwipeSideways != null && quick && Math.abs(dx) > flickDistance && Math.abs(dx) > Math.abs(event.y - startY) * 1.5f) {
                    return fire(event) { onSwipeSideways?.invoke(dx > 0) }
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                if (fired) return true
            }
        }
        return super.dispatchTouchEvent(event)
    }

    /** Ignores the rest of the current touch (an icon is being dragged instead). */
    fun cancelGesture() {
        fired = true
        removeCallbacks(longPress)
    }

    /** Tells the children the touch is over, then reports the swipe. */
    private fun fire(event: MotionEvent, report: () -> Unit = { onSwipe?.invoke() }): Boolean {
        fired = true
        removeCallbacks(longPress)
        val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
        report()
        return true
    }
}

/** Whether the point ([x], [y], on screen) is inside this view. */
fun View.contains(x: Float, y: Float): Boolean {
    if (!isShown) return false
    val at = IntArray(2)
    getLocationOnScreen(at)
    return x >= at[0] && x < at[0] + width && y >= at[1] && y < at[1] + height
}
