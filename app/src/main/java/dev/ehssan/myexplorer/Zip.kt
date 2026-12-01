package dev.ehssan.myexplorer

import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

/** ZIP extraction, used both by the manual "Extract" action in Browse and by the background
 *  watcher. Extracts next to the archive into a new folder named after it (never overwrites
 *  an existing folder — picks "<name> (1)" etc.), with zip-slip path-traversal protection. */
object Zip {

    class ExtractException(message: String) : Exception(message)

    fun extract(zipFile: File): File {
        val baseName = zipFile.name.removeSuffix(".zip").removeSuffix(".ZIP").ifEmpty { "archive" }
        val destDir = Fs.uniqueDest(zipFile.parentFile ?: Fs.root(), baseName)
        if (!destDir.mkdirs()) throw ExtractException("could not create destination folder")

        try {
            ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
                var entry = zis.nextEntry
                val canonicalDest = destDir.canonicalPath
                while (entry != null) {
                    val outFile = File(destDir, entry.name)
                    val canonicalOut = outFile.canonicalPath
                    if (!canonicalOut.startsWith(canonicalDest + File.separator) && canonicalOut != canonicalDest) {
                        // zip-slip: entry tries to escape the destination folder — skip it
                        zis.closeEntry()
                        entry = zis.nextEntry
                        continue
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { fos -> zis.copyTo(fos) }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        } catch (e: Exception) {
            Fs.deleteRecursive(destDir)
            throw ExtractException(e.message ?: "extraction failed")
        }
        return destDir
    }

    /** True once a file's size has stopped changing across a short interval — used so the
     *  watcher doesn't try to open a .zip that a download is still writing to. */
    fun isStable(f: File, checkMs: Long = 700): Boolean {
        if (!f.exists()) return false
        val s1 = f.length()
        Thread.sleep(checkMs)
        if (!f.exists()) return false
        val s2 = f.length()
        return s1 == s2 && s2 > 0
    }
}
