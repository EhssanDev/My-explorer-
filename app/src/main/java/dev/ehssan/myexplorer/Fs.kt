package dev.ehssan.myexplorer

import android.os.Environment
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale

enum class Cat { IMAGE, VIDEO, AUDIO, DOC, APK, ZIP, OTHER }

data class Entry(
    val file: File,
    val isDir: Boolean,
    val size: Long,
    val lastModified: Long
) {
    val name: String get() = file.name
    val cat: Cat get() = if (isDir) Cat.OTHER else Fs.catOf(file.name)
}

/** Filesystem helpers: listing, copy/move/delete/rename, category detection and formatting.
 *  Everything here assumes MANAGE_EXTERNAL_STORAGE has already been granted. */
object Fs {

    fun root(): File = Environment.getExternalStorageDirectory()

    fun catOf(name: String): Cat {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        return when (ext) {
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif" -> Cat.IMAGE
            "mp4", "mkv", "webm", "3gp", "mov", "avi" -> Cat.VIDEO
            "mp3", "wav", "ogg", "m4a", "flac", "aac" -> Cat.AUDIO
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv" -> Cat.DOC
            "apk" -> Cat.APK
            "zip", "rar", "7z", "tar", "gz" -> Cat.ZIP
            else -> Cat.OTHER
        }
    }

    fun isZip(f: File): Boolean = f.isFile && f.name.lowercase(Locale.US).endsWith(".zip")

    /** sortMode: 0 = name (folders first), 1 = newest first, 2 = largest first. */
    fun list(dir: File, sortMode: Int = 0): List<Entry> {
        val files = dir.listFiles() ?: return emptyList()
        val entries = files
            .filter { !it.name.startsWith(".") }
            .map { Entry(it, it.isDirectory, if (it.isDirectory) 0L else it.length(), it.lastModified()) }
        return when (sortMode) {
            1 -> entries.sortedWith(compareByDescending<Entry> { it.isDir }.thenByDescending { it.lastModified })
            2 -> entries.sortedWith(compareByDescending<Entry> { it.isDir }.thenByDescending { it.size })
            else -> entries.sortedWith(compareByDescending<Entry> { it.isDir }.thenBy { it.name.lowercase(Locale.US) })
        }
    }

    private const val VISIT_BUDGET = 6000

    fun listRecursive(dir: File, matches: (File) -> Boolean, out: MutableList<File>, limit: Int = 300) {
        listRecursiveBudgeted(dir, matches, out, limit, intArrayOf(0))
    }

    private fun listRecursiveBudgeted(dir: File, matches: (File) -> Boolean, out: MutableList<File>, limit: Int, visited: IntArray) {
        if (out.size >= limit || visited[0] >= VISIT_BUDGET) return
        visited[0]++
        val files = dir.listFiles() ?: return
        for (f in files) {
            if (out.size >= limit || visited[0] >= VISIT_BUDGET) return
            if (f.isDirectory) {
                if (!f.name.startsWith(".")) listRecursiveBudgeted(f, matches, out, limit, visited)
            } else if (matches(f)) {
                out.add(f)
            }
        }
    }

    fun humanSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var v = bytes.toDouble()
        var i = -1
        do { v /= 1024.0; i++ } while (v >= 1024 && i < units.size - 1)
        return String.format(Locale.US, "%.1f %s", v, units[i])
    }

    fun uniqueDest(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var n = 1
        do {
            candidate = File(dir, "$base ($n)$ext")
            n++
        } while (candidate.exists())
        return candidate
    }

    fun copy(src: File, destDir: File): File {
        val dest = uniqueDest(destDir, src.name)
        copyInto(src, dest)
        return dest
    }

    private fun copyInto(src: File, dest: File) {
        if (src.isDirectory) {
            dest.mkdirs()
            src.listFiles()?.forEach { copyInto(it, File(dest, it.name)) }
        } else {
            FileInputStream(src).use { input ->
                FileOutputStream(dest).use { output -> input.copyTo(output) }
            }
        }
    }

    fun move(src: File, destDir: File): File {
        val dest = uniqueDest(destDir, src.name)
        if (!src.renameTo(dest)) {
            copyInto(src, dest)
            deleteRecursive(src)
        }
        return dest
    }

    fun deleteRecursive(f: File): Boolean {
        if (f.isDirectory) {
            f.listFiles()?.forEach { deleteRecursive(it) }
        }
        return f.delete()
    }

    fun rename(f: File, newName: String): File? {
        val dest = File(f.parentFile, newName)
        if (dest.exists()) return null
        return if (f.renameTo(dest)) dest else null
    }

    fun createFolder(parent: File, name: String): File? {
        val dest = File(parent, name)
        if (dest.exists()) return null
        return if (dest.mkdirs()) dest else null
    }

    fun countEntries(dir: File): Pair<Int, Int> {
        val files = dir.listFiles() ?: return 0 to 0
        val dirs = files.count { it.isDirectory }
        return dirs to (files.size - dirs)
    }
}
