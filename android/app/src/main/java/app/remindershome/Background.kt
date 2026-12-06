package app.remindershome

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.File

/** The home screen background photo, picked by Dad from his own photos and kept in the app's files. */
object Background {
    const val PICK_ACTION = "app.remindershome.PICK_BACKGROUND"

    private fun file(context: Context) = File(context.filesDir, "background.jpg")

    fun exists(context: Context) = file(context).exists()

    fun remove(context: Context) {
        file(context).delete()
    }

    /** Copies the chosen photo, upright and resized to the screen. Call off the main thread. */
    fun save(context: Context, uri: Uri): Boolean {
        val resolver = context.contentResolver
        val screen = context.resources.displayMetrics
        val longest = maxOf(screen.widthPixels, screen.heightPixels)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // Reading only the size always returns no picture, so check the size, not the result.
        val stream = resolver.openInputStream(uri) ?: return false
        stream.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= longest) sample *= 2
        val decoded = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return false

        // Photos from a camera are often stored sideways with a note saying which way is up.
        val degrees = try {
            resolver.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        } catch (e: Exception) {
            0f
        }
        val upright = if (degrees == 0f) decoded else
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, Matrix().apply { postRotate(degrees) }, true)

        val temp = File(context.filesDir, "background.part")
        temp.outputStream().use { upright.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        return temp.renameTo(file(context))
    }

    fun load(context: Context): Bitmap? {
        val f = file(context)
        if (!f.exists()) return null
        return BitmapFactory.decodeFile(f.path)
    }
}
