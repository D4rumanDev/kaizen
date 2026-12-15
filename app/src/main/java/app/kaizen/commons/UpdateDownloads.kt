package app.kaizen.commons

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import java.io.File
import java.io.IOException

/**
 * La copia del APK de una versión nueva en la carpeta «Descargas» de Android, hasta que esa versión queda instalada. Solo llega aquí un fichero que ya pasó todas las
 * comprobaciones, y se instala desde la copia privada de la app: en Descargas pueden escribir otras apps, así que lo de aquí nunca se instala sin que lo pida el usuario.
 *
 * Desde Android 10 va por `MediaStore` (sin permiso, y Kaizen solo ve y borra lo suyo); antes hace falta el permiso de almacenamiento y, sin él, no se copia.
 */
internal object UpdateDownloads {
    private const val MIME = "application/vnd.android.package-archive"
    /** El « (1)» lo añade Android si ya había un fichero con ese nombre. */
    private val NAME = Regex("""^Kaizen-(\d+(?:\.\d+)*)(?: \(\d+\))?\.apk$""")

    fun fileName(tag: String): String = "Kaizen-${tag.removePrefix("v")}.apk"

    /** ¿Es una copia nuestra de una versión que [current] ya tiene (o supera)? Entonces sobra. */
    fun isInstalled(name: String, current: String): Boolean =
        NAME.matchEntire(name)?.let { !UpdateChecker.isNewer(current, it.groupValues[1]) } == true

    /** Falso solo en Android 9 o anterior sin el permiso de almacenamiento. */
    fun canWrite(context: Context): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    /** Deja [apk] en Descargas como [fileName] de [tag], quitando antes las copias anteriores. */
    fun publish(context: Context, apk: File, tag: String) {
        if (!canWrite(context)) return DebugLog.info("Actualizaciones", "Sin permiso de almacenamiento: no se copia el APK a Descargas")
        remove(context) { NAME.matches(it) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) insert(context, apk, fileName(tag))
        else copy(apk, File(legacyFolder().apply { mkdirs() }, fileName(tag)))
    }

    /** Sin dejar en Descargas un APK a medias. */
    private fun copy(apk: File, target: File) {
        try {
            apk.copyTo(target, overwrite = true)
        } catch (e: IOException) {
            target.delete()
            throw e
        }
    }

    /** Borra las copias de versiones ya instaladas. */
    fun removeInstalled(context: Context) {
        if (canWrite(context)) remove(context) { isInstalled(it, UpdateChecker.currentVersion) }
    }

    @Suppress("DEPRECATION")
    private fun legacyFolder(): File = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun insert(context: Context, apk: File, name: String) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, MIME)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("No se pudo crear el fichero en Descargas")
        try {
            val output = resolver.openOutputStream(uri) ?: throw IOException("No se pudo escribir en Descargas")
            output.use { out -> apk.inputStream().use { it.copyTo(out) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    }

    private fun remove(context: Context, unwanted: (String) -> Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) removeFromStore(context, unwanted)
        else legacyFolder().listFiles().orEmpty().filter { unwanted(it.name) }.forEach { it.delete() }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun removeFromStore(context: Context, unwanted: (String) -> Boolean) {
        val resolver = context.contentResolver
        val store = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val columns = arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME)
        val ids = resolver.query(store, columns, "${MediaStore.Downloads.DISPLAY_NAME} LIKE ?", arrayOf("Kaizen-%.apk"), null)?.use { cursor ->
            buildList { while (cursor.moveToNext()) if (unwanted(cursor.getString(1))) add(cursor.getLong(0)) }
        }
        ids.orEmpty().forEach { resolver.delete(ContentUris.withAppendedId(store, it), null, null) }
    }
}
