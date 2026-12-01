package dev.ehssan.myexplorer

import android.content.Context
import android.os.Environment
import java.io.File

/** App settings: watch toggle + the set of folders the background service watches for new
 *  ZIP files. Stored as plain absolute paths in a SharedPreferences string set. */
object Cfg {
    private const val PREFS = "me_cfg"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun watchEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("watch", true)

    fun setWatchEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("watch", on).apply()
    }

    fun defaultDownloadDir(): File =
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)

    fun watchFolders(ctx: Context): MutableSet<String> {
        val saved = prefs(ctx).getStringSet("folders", null)
        if (saved != null) return LinkedHashSet(saved)
        val defaults = linkedSetOf(defaultDownloadDir().absolutePath)
        prefs(ctx).edit().putStringSet("folders", defaults).apply()
        return defaults
    }

    fun addWatchFolder(ctx: Context, path: String) {
        val set = watchFolders(ctx)
        set.add(path)
        prefs(ctx).edit().putStringSet("folders", set).apply()
    }

    fun removeWatchFolder(ctx: Context, path: String) {
        val set = watchFolders(ctx)
        set.remove(path)
        prefs(ctx).edit().putStringSet("folders", set).apply()
    }

    fun deleteZipAfterExtract(ctx: Context): Boolean = prefs(ctx).getBoolean("delete_zip", false)
}
