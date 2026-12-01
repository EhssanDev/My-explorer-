package dev.ehssan.myexplorer

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat

/** Storage + notification permission helpers. minSdk is 30, so "all files access" is the
 *  one permission that matters for real browsing/writing across the device. */
object Perm {

    fun hasAllFiles(): Boolean = Environment.isExternalStorageManager()

    fun requestAllFiles(activity: Activity) {
        try {
            val i = Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
            i.data = Uri.parse("package:" + activity.packageName)
            activity.startActivity(i)
        } catch (e: Exception) {
            val i = Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            activity.startActivity(i)
        }
    }

    fun hasNotif(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            ctx, android.Manifest.permission.POST_NOTIFICATIONS
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    fun requestNotif(activity: Activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        activity.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 71)
    }
}
