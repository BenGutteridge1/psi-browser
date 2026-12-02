package com.bengutteridge.psi.engine

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bengutteridge.psi.TAG
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.WebResponse
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.Executors

/** One download. Observable for the Downloads sheet. */
class Download(val id: String, val name: String, val mime: String, val total: Long, val at: Long = System.currentTimeMillis()) {
    var uri by mutableStateOf<String?>(null)
    var done by mutableLongStateOf(0L)
    /** "running", "done", "failed" or "cancelled". */
    var status by mutableStateOf("running")
    @Volatile var cancel = false
}

/**
 * Files a page hands over. Normal tabs save to Downloads and are listed; private tabs ask where to
 * save each file (Android's file picker) and are never listed or remembered.
 * The file itself arrives through Gecko, so a private tab's download comes over Tor like the page.
 */
class Downloads(private val context: Context) {
    val list = mutableStateListOf<Download>()
    private val io = Executors.newFixedThreadPool(2) { r -> Thread(r, "psi-download").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    private val file = File(context.filesDir, "downloads.json")

    fun load() {
        runCatching {
            val a = JSONArray(file.readText())
            for (i in 0 until a.length()) a.getJSONObject(i).let { o ->
                list += Download(o.getString("id"), o.getString("name"), o.optString("mime"), o.optLong("total", -1), o.optLong("at")).apply {
                    uri = o.optString("uri").ifEmpty { null }; done = o.optLong("done"); status = o.optString("status").let { if (it == "running") "failed" else it }
                }
            }
        }
    }

    private fun save() {
        val a = JSONArray()
        list.forEach { d -> a.put(JSONObject().put("id", d.id).put("name", d.name).put("mime", d.mime).put("total", d.total)
            .put("at", d.at).put("uri", d.uri ?: "").put("done", d.done).put("status", d.status)) }
        val text = a.toString()
        io.execute { runCatching { file.writeText(text) } }
    }

    /** Saves a normal tab's download to Downloads. */
    fun saveToDownloads(r: WebResponse, onDone: (Download) -> Unit) {
        val (name, mime) = nameAndType(r)
        val d = Download(java.util.UUID.randomUUID().toString(), name, mime, length(r))
        list.add(0, d); save()
        io.execute {
            val resolver = context.contentResolver
            var item: Uri? = null
            try {
                item = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }) ?: error("couldn't create the file")
                resolver.openOutputStream(item)!!.use { out -> copy(r.body!!, out, d) }
                resolver.update(item, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
                main.post { d.uri = item.toString(); d.status = "done"; save(); onDone(d) }
            } catch (e: Exception) {
                Log.w(TAG, "download failed", e)
                item?.let { runCatching { resolver.delete(it, null, null) } }
                main.post { d.status = if (d.cancel) "cancelled" else "failed"; save(); onDone(d) }
            } finally { runCatching { r.body?.close() } }
        }
    }

    /** Writes a private tab's download to [target] (chosen by you). Nothing is listed or kept. */
    fun saveTo(r: WebResponse, target: Uri?, onDone: (Boolean) -> Unit) {
        io.execute {
            val ok = try {
                if (target == null) false else {
                    context.contentResolver.openOutputStream(target)!!.use { out -> copy(r.body!!, out, null) }; true
                }
            } catch (e: Exception) {
                Log.w(TAG, "private download failed", e)
                target?.let { runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, it) } }
                false
            } finally { runCatching { r.body?.close() } }
            main.post { onDone(ok) }
        }
    }

    private fun copy(input: InputStream, out: OutputStream, d: Download?) {
        val buf = ByteArray(64 * 1024)
        var total = 0L; var lastPost = 0L
        while (true) {
            if (d?.cancel == true) error("cancelled")
            val n = input.read(buf); if (n < 0) break
            out.write(buf, 0, n); total += n
            val now = System.nanoTime()
            if (d != null && now - lastPost > 200_000_000) { lastPost = now; val t = total; main.post { d.done = t } }
        }
        if (d != null) { val t = total; main.post { d.done = t } }
    }

    fun remove(d: Download) { d.cancel = true; list.remove(d); save() }
    fun clear() { list.filter { it.status != "running" }.forEach { list.remove(it) }; save() }

    companion object {
        fun length(r: WebResponse) = header(r, "content-length")?.toLongOrNull() ?: -1L

        fun header(r: WebResponse, name: String) = r.headers.entries.firstOrNull { it.key.equals(name, true) }?.value

        /** The file name from Content-Disposition, else the address, with an extension that matches its type. */
        fun nameAndType(r: WebResponse): Pair<String, String> {
            val disp = header(r, "content-disposition")
            val rawType = header(r, "content-type")?.substringBefore(';')?.trim()?.lowercase()
            var name = disp?.let { fromDisposition(it) }
                ?: Uri.parse(r.uri).lastPathSegment?.takeIf { it.isNotBlank() && !r.uri.startsWith("blob:") && !r.uri.startsWith("data:") }
                ?: "download"
            name = name.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_").trim().trimStart('.').take(120).ifEmpty { "download" }
            val ext = name.substringAfterLast('.', "").lowercase()
            val type = rawType?.takeIf { it != "application/octet-stream" && it.contains('/') }
                ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
            if (ext.isEmpty()) MimeTypeMap.getSingleton().getExtensionFromMimeType(type)?.let { name = "$name.$it" }
            return name to type
        }

        fun fromDisposition(d: String): String? {
            Regex("filename\\*\\s*=\\s*([^']*)'[^']*'([^;]+)", RegexOption.IGNORE_CASE).find(d)?.let { m ->
                return runCatching { java.net.URLDecoder.decode(m.groupValues[2].trim().replace("+", "%2B"), m.groupValues[1].ifEmpty { "UTF-8" }) }.getOrNull()
            }
            Regex("filename\\s*=\\s*\"([^\"]*)\"", RegexOption.IGNORE_CASE).find(d)?.let { return it.groupValues[1] }
            Regex("filename\\s*=\\s*([^;]+)", RegexOption.IGNORE_CASE).find(d)?.let { return it.groupValues[1].trim() }
            return null
        }
    }
}
