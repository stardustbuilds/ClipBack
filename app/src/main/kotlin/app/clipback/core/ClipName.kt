package app.clipback.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ClipName {
    private val stamp get() = SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US)

    /** "Clip 2026-12-24 21.24.05.m4a", with " (2)" and so on when two clips land in one second. */
    fun make(time: Long, ext: String, taken: (String) -> Boolean): String {
        val base = "Clip " + stamp.format(Date(time))
        var name = "$base.$ext"
        var n = 2
        while (taken(name)) name = "$base (${n++}).$ext"
        return name
    }

    /** A file name safe for storage, or null when nothing usable is left. */
    fun clean(typed: String, ext: String): String? {
        val t = typed.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ")
            .trim().trimStart('.').take(80).trim()
        return if (t.isEmpty()) null else "$t.$ext"
    }

    fun isClip(name: String) = !name.startsWith(".") && (name.endsWith(".m4a") || name.endsWith(".wav"))
}
