package app.remindershome

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Loads reminder photos. Each photo is downloaded once and kept in the app's cache folder,
 * so it still shows when the phone is offline. No image library: plain HTTP and BitmapFactory.
 */
object Images {
    private const val MAX_BYTES = 8 * 1024 * 1024
    private const val TARGET_WIDTH = 1200

    private val main = Handler(Looper.getMainLooper())
    private val workers = Executors.newFixedThreadPool(2)
    private val memory = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private fun name(url: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(url.toByteArray())
        return "photo_" + digest.joinToString("") { "%02x".format(it) }
    }

    private fun file(context: Context, url: String) = File(context.cacheDir, name(url))

    /** Shows the photo in [view]. If the view is reused for another photo meanwhile, the old one is dropped. */
    fun load(context: Context, url: String, view: ImageView) {
        view.tag = url
        memory.get(url)?.let { view.setImageBitmap(it); return }
        view.setImageDrawable(null)
        val appContext = context.applicationContext
        workers.execute {
            val bitmap = get(appContext, url)
            main.post { if (bitmap != null && view.tag == url) view.setImageBitmap(bitmap) }
        }
    }

    /** Downloads photos ahead of time and deletes ones no longer used. Call off the main thread. */
    fun keepOnly(context: Context, urls: Collection<String>) {
        val wanted = urls.filter { it.isNotBlank() }.map { name(it) }.toSet()
        context.cacheDir.listFiles { f -> f.name.startsWith("photo_") && f.name !in wanted }?.forEach { it.delete() }
        urls.filter { it.isNotBlank() }.forEach { download(context, it) }
    }

    private fun get(context: Context, url: String): Bitmap? {
        memory.get(url)?.let { return it }
        val f = download(context, url) ?: return null
        val bitmap = decode(f) ?: return null
        memory.put(url, bitmap)
        return bitmap
    }

    private fun download(context: Context, url: String): File? {
        val target = file(context, url)
        if (target.exists() && target.length() > 0) return target
        val temp = File(context.cacheDir, target.name + ".part")
        try {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 10_000
            connection.readTimeout = 20_000
            connection.instanceFollowRedirects = true
            try {
                if (connection.responseCode != 200) return null
                connection.inputStream.use { input ->
                    temp.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var total = 0
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > MAX_BYTES) return null
                            output.write(buffer, 0, read)
                        }
                    }
                }
            } finally {
                connection.disconnect()
            }
            return if (temp.renameTo(target)) target else null
        } catch (e: Exception) {
            return null
        } finally {
            temp.delete()
        }
    }

    private fun decode(f: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= TARGET_WIDTH) sample *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
