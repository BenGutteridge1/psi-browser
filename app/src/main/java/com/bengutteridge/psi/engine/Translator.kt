package com.bengutteridge.psi.engine

import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.view.textclassifier.TextClassificationManager
import android.view.textclassifier.TextLanguage
import com.bengutteridge.psi.PsiApp
import com.bengutteridge.psi.TAG
import com.bengutteridge.psi.core.CryptoBox
import com.bengutteridge.psi.core.Translate
import com.bengutteridge.psi.tabs.Tab
import org.json.JSONObject
import org.mozilla.geckoview.GeckoResult
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/**
 * Translate a selection (through DeepL with your key) and whole pages (Firefox's
 * on-device engine, so the page never leaves the phone).
 *
 * The selection's language is worked out on the phone. Text goes to DeepL only when you tap the
 * chip or the Translate menu item; in private tabs it goes over Tor like the page itself.
 */
class Translator(private val app: PsiApp, private val events: Events) {
    interface Events {
        fun openTranslateSettings()
        fun torPortFor(tab: Tab): Int?   // null: send directly; 0: Tor not ready
        fun onSelectionLanguage(tab: Tab, foreignName: String?)
    }

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "psi-translate").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    private val box = CryptoBox("psi-deepl-key")

    var key: String
        get() = app.settings.deeplKeySealed.takeIf { it.isNotEmpty() }?.let {
            runCatching { String(box.decrypt(Base64.decode(it, Base64.NO_WRAP))) }.getOrNull()
        } ?: ""
        set(v) {
            app.settings.deeplKeySealed = if (v.isBlank()) "" else Base64.encodeToString(box.encrypt(v.trim().toByteArray()), Base64.NO_WRAP)
        }

    fun onPageRequest(tab: Tab, m: JSONObject): GeckoResult<Any>? = when (m.optString("type")) {
        "detectLanguage" -> later { detect(m.optString("text")).also { r ->
            main.post { events.onSelectionLanguage(tab, if (r.optBoolean("foreign")) r.optString("name") else null) } } }
        "translate" -> later { translate(tab, m.optString("text")) }
        "openTranslateSettings" -> { events.openTranslateSettings(); null }
        else -> null
    }

    private fun later(work: () -> JSONObject): GeckoResult<Any> {
        val r = GeckoResult<Any>()
        io.execute {
            val out = runCatching(work).getOrElse { JSONObject().put("error", it.message ?: "failed") }
            Log.d(TAG, "translate reply: ${out.toString().take(200)}")
            // GeckoView passes strings back to the page reliably; JSONObject replies are refused.
            main.post { r.complete(out.toString()) }
        }
        return r
    }

    /** Is [text] in a language other than yours? Decided on the phone (Android's language detector). */
    private fun detect(text: String): JSONObject {
        val target = Translate.target(app.settings.translateTarget)
        val out = JSONObject().put("foreign", false).put("targetName", target.name)
        if (!app.settings.translateChip || text.count { it.isLetter() } < 3) return out
        val tc = app.getSystemService(TextClassificationManager::class.java)?.textClassifier ?: return out
        val res = tc.detectLanguage(TextLanguage.Request.Builder(text).build())
        if (res.localeHypothesisCount == 0) return out
        val top = res.getLocale(0)
        val lang = top.toLanguageTag().substringBefore('-')
        val score = res.getConfidenceScore(top)
        // Also not foreign: any language your phone is set up in.
        val yours = (0 until android.os.LocaleList.getDefault().size()).map { android.os.LocaleList.getDefault()[it].language } + target.gecko
        if (score >= 0.6f && lang !in yours) out.put("foreign", true).put("lang", lang).put("name", Translate.languageName(lang))
        return out
    }

    private fun translate(tab: Tab, text: String): JSONObject {
        val key = key
        if (key.isBlank()) return JSONObject().put("error", "nokey")
        val target = Translate.target(app.settings.translateTarget)
        val tor = events.torPortFor(tab)
        if (tor == 0) return JSONObject().put("error", "Tor isn't connected yet")
        val body = "text=" + URLEncoder.encode(text, "UTF-8") + "&target_lang=" + target.deepl
        val (code, reply) = post(Translate.endpoint(key), key.trim(), body, tor)
        if (code != 200) {
            Log.w(TAG, "DeepL $code")
            return JSONObject().put("error", when (code) {
                403 -> "DeepL didn't accept the key"
                456 -> "this month's DeepL allowance is used up"
                429 -> "DeepL is busy, try again"
                else -> "DeepL answered $code"
            })
        }
        val t = JSONObject(reply).getJSONArray("translations").getJSONObject(0)
        val from = t.optString("detected_source_language").lowercase()
        return JSONObject().put("text", t.optString("text")).put("from", from)
            .put("fromName", Translate.languageName(from)).put("toName", target.name)
    }

    /**
     * POSTs to DeepL. With [torPort], the connection goes through Tor's SOCKS port with the host name
     * unresolved, so Tor looks DeepL up and your network sees neither the lookup nor the address.
     */
    private fun post(url: String, key: String, body: String, torPort: Int?): Pair<Int, String> {
        val u = URL(url)
        if (torPort == null) {
            val conn = u.openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"; conn.connectTimeout = 15_000; conn.readTimeout = 30_000; conn.doOutput = true
                conn.setRequestProperty("Authorization", "DeepL-Auth-Key $key")
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                conn.outputStream.use { it.write(body.toByteArray()) }
                val code = conn.responseCode
                return code to ((if (code < 400) conn.inputStream else conn.errorStream)?.bufferedReader()?.readText() ?: "")
            } finally { conn.disconnect() }
        }
        Log.d(TAG, "DeepL over Tor (SOCKS $torPort, name resolved by Tor)")
        val raw = java.net.Socket(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", torPort)))
        raw.soTimeout = 45_000
        raw.connect(InetSocketAddress.createUnresolved(u.host, 443), 45_000)
        val tls = (javax.net.ssl.SSLSocketFactory.getDefault() as javax.net.ssl.SSLSocketFactory).createSocket(raw, u.host, 443, true) as javax.net.ssl.SSLSocket
        tls.use { s ->
            s.startHandshake()
            if (!javax.net.ssl.HttpsURLConnection.getDefaultHostnameVerifier().verify(u.host, s.session)) error("DeepL's certificate didn't match")
            val bytes = body.toByteArray()
            val req = "POST ${u.path} HTTP/1.1\r\nHost: ${u.host}\r\nAuthorization: DeepL-Auth-Key $key\r\n" +
                "Content-Type: application/x-www-form-urlencoded\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
            s.outputStream.apply { write(req.toByteArray()); write(bytes); flush() }
            val input = java.io.BufferedInputStream(s.inputStream)
            fun line(): String { val sb = StringBuilder(); while (true) { val c = input.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) sb.append(c.toChar()) }; return sb.toString() }
            val code = line().split(' ').getOrNull(1)?.toIntOrNull() ?: 0
            var length = -1; var chunked = false
            while (true) { val h = line(); if (h.isEmpty()) break
                val (k, v) = h.substringBefore(':').trim().lowercase() to h.substringAfter(':').trim()
                if (k == "content-length") length = v.toInt(); if (k == "transfer-encoding" && v.contains("chunked")) chunked = true }
            val out = java.io.ByteArrayOutputStream()
            when {
                chunked -> while (true) { val n = line().substringBefore(';').trim().toInt(16); if (n == 0) break
                    val buf = ByteArray(n); var r = 0; while (r < n) { val k = input.read(buf, r, n - r); if (k < 0) break; r += k }; out.write(buf, 0, r); line() }
                length >= 0 -> { val buf = ByteArray(length); var r = 0; while (r < length) { val k = input.read(buf, r, length - r); if (k < 0) break; r += k }; out.write(buf, 0, r) }
                else -> input.copyTo(out)
            }
            return code to out.toString("UTF-8")
        }
    }
}
