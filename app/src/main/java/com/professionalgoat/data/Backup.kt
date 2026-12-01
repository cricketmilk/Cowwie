package com.professionalgoat.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * Everything worth keeping, in one file, kept somewhere that outlives the app.
 *
 * App storage is erased when an app is uninstalled, and a phone can be lost.
 * So after every change the roster, the follow-ups, who gets each list and
 * your details are also written to `Documents/Shachiku/shachiku-backup.json`
 * on the phone's shared storage, which uninstalling does not touch. *Restore
 * from a backup* reads such a file back.
 *
 * The file holds personnel data in the clear, on the phone only. It does not
 * hold the paste page's key, the desk pairing or the API key: those are
 * re-made by pairing again.
 */
object Backup {

    const val FILE_NAME = "shachiku-backup.json"
    private const val FOLDER = "Shachiku"
    private const val MARK = "shachiku"

    class Restored(val hires: Int, val followUps: Int)

    private val worker = Executors.newSingleThreadExecutor()

    private fun file(context: Context, name: String) = SafeFile(File(context.filesDir, name))

    /** The backup as text. */
    fun bundle(context: Context): String {
        val settings = Settings(context)
        fun array(name: String) = try { JSONArray(file(context, name).raw() ?: "[]") } catch (_: Exception) { JSONArray() }
        fun obj(name: String) = try { JSONObject(file(context, name).raw() ?: "{}") } catch (_: Exception) { JSONObject() }
        return JSONObject()
            .put("app", MARK)
            .put("version", 1)
            .put("exportedAt", System.currentTimeMillis())
            .put("hires", array("hires.json"))
            .put("contacts", obj("department-contacts.json"))
            .put("tasks", array("tasks.json"))
            .put("details", JSONObject().put("name", settings.senderName).put("organization", settings.senderOrg).put("workEmail", settings.workEmail))
            .toString(2)
    }

    /** True when there is anything to back up: an empty app must never replace a good backup. */
    fun hasData(context: Context): Boolean =
        (file(context, "hires.json").raw()?.length ?: 0) > 2 || (file(context, "tasks.json").raw()?.length ?: 0) > 2

    /**
     * Replaces what is on the phone with [text], a backup made by [bundle].
     * What was there is kept as that day's snapshot by [SafeFile]. Throws
     * with a sentence fit to show when [text] is not one of our backups.
     */
    fun restore(context: Context, text: String): Restored {
        val o = try { JSONObject(text) } catch (_: Exception) { throw IllegalArgumentException("That file isn't a Shachiku backup.") }
        if (o.optString("app") != MARK || !o.has("hires")) throw IllegalArgumentException("That file isn't a Shachiku backup.")
        val hires = o.optJSONArray("hires") ?: JSONArray()
        val tasks = o.optJSONArray("tasks") ?: JSONArray()
        file(context, "hires.json").write(hires.toString())
        file(context, "tasks.json").write(tasks.toString())
        o.optJSONObject("contacts")?.let { file(context, "department-contacts.json").write(it.toString()) }
        o.optJSONObject("details")?.let { d ->
            val settings = Settings(context)
            if (settings.senderName.isBlank()) settings.senderName = d.optString("name")
            if (settings.senderOrg.isBlank()) settings.senderOrg = d.optString("organization")
            if (settings.workEmail.isBlank()) settings.workEmail = d.optString("workEmail")
        }
        saveOutside(context)
        return Restored(hires.length(), tasks.length())
    }

    /** Called after every save. Off the main thread; never throws. */
    fun saveOutside(context: Context) {
        val app = context.applicationContext
        worker.execute { try { writeOutside(app) } catch (_: Exception) { } }
    }

    /**
     * Writes the backup to Documents/Shachiku. Our own earlier file is
     * overwritten in place; a file left by a previous install belongs to that
     * install and cannot be touched, so a fresh one is made beside it.
     */
    private fun writeOutside(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !hasData(context)) return
        val resolver = context.contentResolver
        val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val folder = "${Environment.DIRECTORY_DOCUMENTS}/$FOLDER/"
        var target: Uri? = null
        resolver.query(
            collection, arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.RELATIVE_PATH}=? AND ${MediaStore.MediaColumns.DISPLAY_NAME}=?", arrayOf(folder, FILE_NAME), null,
        )?.use { c -> if (c.moveToFirst()) target = Uri.withAppendedPath(collection, c.getLong(0).toString()) }
        val uri = target ?: resolver.insert(collection, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, FILE_NAME)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
        }) ?: return
        resolver.openOutputStream(uri, "wt")?.use { it.write(bundle(context).toByteArray(Charsets.UTF_8)) }
    }
}
