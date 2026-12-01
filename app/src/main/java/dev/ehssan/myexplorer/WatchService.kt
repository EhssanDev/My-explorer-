package dev.ehssan.myexplorer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.FileObserver
import android.os.IBinder
import java.io.File

/** Foreground service that watches a set of folders (Cfg.watchFolders) for new .zip files
 *  and extracts them automatically, as soon as the file finishes writing. */
class WatchService : Service() {

    companion object {
        private const val CH_STATUS = "watch_status"
        private const val CH_RESULT = "watch_result"
        private const val ID_STATUS = 501
        const val EXTRA_OPEN_PATH = "open_path"
        private var nextResultId = 600

        fun start(ctx: Context) {
            if (!Cfg.watchEnabled(ctx)) return
            if (!Perm.hasAllFiles()) return
            val i = Intent(ctx, WatchService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, WatchService::class.java))
        }

        /** Call after the watch toggle or folder list changes, so the service picks it up. */
        fun restart(ctx: Context) {
            stop(ctx)
            start(ctx)
        }
    }

    private val observers = mutableListOf<FileObserver>()
    private val pendingPaths = mutableSetOf<String>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        L.load(this)
        ensureChannels()
        startForeground(ID_STATUS, buildStatusNotification())
        registerObservers()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onDestroy() {
        observers.forEach { it.stopWatching() }
        observers.clear()
        super.onDestroy()
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_STATUS, L.t("المراقبة التلقائية"), NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_RESULT, L.t("تم فك ضغط"), NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    private fun buildStatusNotification(): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, CH_STATUS)
            .setSmallIcon(R.drawable.ic_folder)
            .setContentTitle(L.t("مراقبة الملفات المضغوطة نشطة"))
            .setContentIntent(pi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .build()
    }

    private fun registerObservers() {
        observers.forEach { it.stopWatching() }
        observers.clear()
        val folders = Cfg.watchFolders(this)
        for (path in folders) {
            val dir = File(path)
            if (!dir.isDirectory) continue
            val obs = object : FileObserver(dir, CREATE or MOVED_TO) {
                override fun onEvent(event: Int, name: String?) {
                    if (name == null) return
                    val f = File(dir, name)
                    if (!Fs.isZip(f)) return
                    onNewZip(f)
                }
            }
            obs.startWatching()
            observers.add(obs)
        }
    }

    private fun onNewZip(f: File) {
        val path = f.absolutePath
        synchronized(pendingPaths) {
            if (pendingPaths.contains(path)) return
            pendingPaths.add(path)
        }
        Thread {
            try {
                if (Zip.isStable(f)) {
                    val dest = Zip.extract(f)
                    if (Cfg.deleteZipAfterExtract(this)) f.delete()
                    notifyResult(f.name, dest, true)
                }
            } catch (e: Exception) {
                notifyResult(f.name, f, false)
            } finally {
                synchronized(pendingPaths) { pendingPaths.remove(path) }
            }
        }.start()
    }

    private fun notifyResult(zipName: String, dest: File, success: Boolean) {
        val nm = getSystemService(NotificationManager::class.java)
        val openIntent = Intent(this, MainActivity::class.java)
        openIntent.flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        if (success) openIntent.putExtra(EXTRA_OPEN_PATH, dest.absolutePath)
        val pi = PendingIntent.getActivity(
            this, dest.absolutePath.hashCode(), openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val title = if (success) L.t("تم فك ضغط") + " $zipName" else L.t("فشل فك الضغط") + " $zipName"
        val text = if (success) L.t("اضغط لفتح المجلد") else ""
        val n = Notification.Builder(this, CH_RESULT)
            .setSmallIcon(if (success) R.drawable.ic_check_circle else R.drawable.ic_close)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try { nm.notify(nextResultId++, n) } catch (e: SecurityException) { }
    }
}
