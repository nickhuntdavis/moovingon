package app.remindershome

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.Toast

/** Plain list of every installed app, for the family (reached from the hidden menu). */
class AppsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(query, 0)
            .filter { it.activityInfo.packageName != packageName }
            .map { it.loadLabel(packageManager).toString() to it.activityInfo }
            .sortedBy { it.first.lowercase() }

        val listView = ListView(this)
        listView.fitsSystemWindows = true
        listView.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, apps.map { it.first })
        listView.setOnItemClickListener { _, _, position, _ ->
            val info = apps[position].second
            try {
                startActivity(
                    Intent(Intent.ACTION_MAIN)
                        .addCategory(Intent.CATEGORY_LAUNCHER)
                        .setClassName(info.packageName, info.name)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (e: Exception) {
                Toast.makeText(this, "That could not be opened", Toast.LENGTH_LONG).show()
            }
        }
        setContentView(listView)
    }
}
