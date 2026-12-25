package app.clipback.store

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import app.clipback.Quality
import app.clipback.Settings
import app.clipback.audio.ClipEncoder
import app.clipback.core.ClipName
import app.clipback.core.Wav
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** One saved clip, either a private file or a document in a folder the person picked. */
class Clip(val name: String, val time: Long, val bytes: Long, val file: File?, val doc: Uri?) {
    val title get() = name.substringBeforeLast('.')
    val ext get() = name.substringAfterLast('.')
    val key get() = file?.path ?: doc.toString()
}

/**
 * The only class that writes audio to storage, and [save] is its only way in. It is called for a
 * trigger (or a tap on "Clip now") and nothing else.
 */
class ClipStore(context: Context) {
    private val app = context.applicationContext
    private val settings = Settings(app)
    private val dir = File(app.filesDir, "clips")

    /** Saves a snapshot and returns the clip's name and whether it fell back to private storage. */
    @Synchronized
    fun save(pcm: ShortArray, sampleRate: Int, quality: Quality, time: Long): Saved {
        dir.mkdirs()
        // A half-written clip has a dot name, so the library never shows it.
        val part = File(dir, ".saving")
        try {
            var ext = if (quality == Quality.LOSSLESS) "wav" else "m4a"
            if (ext == "m4a") {
                try {
                    ClipEncoder.aac(pcm, sampleRate, quality.bitRate, part)
                } catch (_: Exception) {
                    ext = "wav" // Better a bigger clip than a lost one.
                }
            }
            if (ext == "wav") ClipEncoder.wav(pcm, sampleRate, part)

            settings.folder?.let { tree ->
                val name = runCatching { copyToFolder(part, Uri.parse(tree), time, ext) }.getOrNull()
                if (name != null) return Saved(name, false)
            }
            val name = ClipName.make(time, ext) { File(dir, it).exists() }
            if (!part.renameTo(File(dir, name))) throw IOException("Couldn't finish the clip")
            return Saved(name, settings.folder != null)
        } finally {
            part.delete()
        }
    }

    class Saved(val name: String, val folderFailed: Boolean)

    private fun copyToFolder(src: File, tree: Uri, time: Long, ext: String): String {
        val taken = listFolder(tree).map { it.name }.toSet()
        val name = ClipName.make(time, ext) { it in taken }
        val parent = clipFolder(tree) ?: throw IOException("Folder is gone")
        val doc = DocumentsContract.createDocument(app.contentResolver, parent, mime(ext), name)
            ?: throw IOException("Folder refused the clip")
        try {
            app.contentResolver.openOutputStream(doc, "w")!!.use { out -> src.inputStream().use { it.copyTo(out) } }
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(app.contentResolver, doc) }
            throw e
        }
        return name
    }

    /** Clears a part-written clip left by a crash or a dead battery. Call only while nothing saves. */
    @Synchronized
    fun tidy() { File(dir, ".saving").delete() }

    fun list(): List<Clip> {
        val own = dir.listFiles().orEmpty().filter { ClipName.isClip(it.name) }
            .map { Clip(it.name, it.lastModified(), it.length(), it, null) }
        val picked = settings.folder?.let { runCatching { listFolder(Uri.parse(it)) }.getOrNull() }.orEmpty()
        return (own + picked).sortedByDescending { it.time }
    }

    private fun listFolder(tree: Uri): List<Clip> {
        val out = ArrayList<Clip>()
        val parent = clipFolder(tree) ?: return out
        val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(parent))
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED, DocumentsContract.Document.COLUMN_SIZE,
        )
        app.contentResolver.query(kids, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                if (!ClipName.isClip(name)) continue
                out += Clip(name, c.getLong(2), c.getLong(3), null, DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)))
            }
        }
        return out
    }

    /** This app's own subfolder inside the picked folder, so other people's files are never listed. */
    private fun clipFolder(tree: Uri): Uri? {
        val top = DocumentsContract.getTreeDocumentId(tree)
        val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, top)
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        app.contentResolver.query(kids, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                if (c.getString(1) == FOLDER && c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                    return DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
                }
            }
        }
        return DocumentsContract.createDocument(
            app.contentResolver, DocumentsContract.buildDocumentUriUsingTree(tree, top),
            DocumentsContract.Document.MIME_TYPE_DIR, FOLDER,
        )
    }

    fun find(name: String) = list().firstOrNull { it.name == name }

    fun delete(clip: Clip): Boolean = clip.file?.delete()
        ?: runCatching { DocumentsContract.deleteDocument(app.contentResolver, clip.doc!!) }.getOrDefault(false)

    /** Null on success, otherwise what to tell the person. */
    fun rename(clip: Clip, typed: String): String? {
        val name = ClipName.clean(typed, clip.ext) ?: return "Type a name first."
        if (name == clip.name) return null
        if (list().any { it.name.equals(name, true) && it.key != clip.key }) return "Another clip already has that name."
        val ok = if (clip.file != null) clip.file.renameTo(File(dir, name))
        else runCatching { DocumentsContract.renameDocument(app.contentResolver, clip.doc!!, name) }.isSuccess
        return if (ok) null else "Couldn't rename this clip."
    }

    /** Address other apps can read this one clip through, once the person shares it. */
    fun uri(clip: Clip): Uri = clip.doc ?: ClipProvider.uri(clip.file!!.name)

    fun copyTo(clip: Clip, target: Uri): Boolean = runCatching {
        app.contentResolver.openOutputStream(target, "w")!!.use { out ->
            app.contentResolver.openInputStream(uri(clip))!!.use { it.copyTo(out) }
        }
    }.isSuccess

    fun durationMs(clip: Clip): Long = durations.getOrPut("${clip.key}|${clip.bytes}") {
        val r = MediaMetadataRetriever()
        try {
            if (clip.file != null) r.setDataSource(clip.file.path) else r.setDataSource(app, clip.doc)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
        } catch (_: Exception) {
            if (clip.ext == "wav") (clip.bytes - Wav.HEADER_BYTES) * 1000 / 96_000 else 0
        } finally {
            r.release()
        }
    }

    companion object {
        const val FOLDER = "ClipBack"
        private val durations = ConcurrentHashMap<String, Long>()
        fun mime(ext: String) = if (ext == "wav") "audio/x-wav" else "audio/mp4"
    }
}
