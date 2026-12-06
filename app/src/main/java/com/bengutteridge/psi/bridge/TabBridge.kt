package com.bengutteridge.psi.bridge

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import com.bengutteridge.psi.TAG
import com.bengutteridge.psi.core.CryptoBox
import org.json.JSONArray
import org.json.JSONObject
import java.io.EOFException
import java.io.InputStream
import java.net.InetAddress
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.Executors
import javax.crypto.spec.SecretKeySpec

/**
 * Sends tabs between Psi and a paired Mac running Phi+, over the local network. No account, no relay.
 *
 * Psi always makes the connection. Tabs for the Mac go in `POST /tabs`. For tabs from the Mac, while
 * Psi is in front it keeps one signed `POST /inbox` waiting at the Mac, which Phi+ answers the moment
 * something is sent (or empty after 25 s, and Psi asks again). That is instant, needs no listener or
 * advertising on the phone, and doesn't depend on macOS letting Phi+ connect out.
 *
 * Idle cost is nothing: in the background nothing runs. In front, one idle socket. Discovery runs
 * while the Send to Mac sheet is open, and briefly when the Mac has moved. Requests are signed with
 * the key from pairing and handled off the main thread.
 */
class TabBridge(private val context: Context) {
    /** A Mac found on the Wi-Fi. */
    data class Peer(val name: String, val host: InetAddress, val port: Int)
    data class Tab(val url: String, val title: String)

    private val prefs = context.getSharedPreferences("psi_bridge", Context.MODE_PRIVATE)
    private val box = CryptoBox("psi-tab-bridge")
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "psi-bridge").apply { priority = Thread.NORM_PRIORITY - 1 } }
    private val main = Handler(Looper.getMainLooper())
    private val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager

    /** Observable, so the menu and Settings follow pairing. */
    private val pairedState = androidx.compose.runtime.mutableStateOf(prefs.contains("key"))
    val isPaired: Boolean get() = pairedState.value
    val pairedName: String? get() = prefs.getString("name", null)

    // ---- discovery (while the sheet is open, or briefly to find a moved Mac; main thread) ----

    /** Macs found while discovery runs. Main thread only. */
    val found = ArrayList<Peer>()
    var onFound: (() -> Unit)? = null
    private var discovery: NsdManager.DiscoveryListener? = null
    private var discoveryHolds = 0

    /** Holds discovery on until a matching [stopDiscovery]. */
    fun startDiscovery() {
        discoveryHolds++
        if (discovery != null) return
        found.clear()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) {}
            override fun onDiscoveryStopped(type: String) {}
            override fun onStartDiscoveryFailed(type: String, code: Int) { discovery = null }
            override fun onStopDiscoveryFailed(type: String, code: Int) {}
            override fun onServiceLost(info: NsdServiceInfo) {
                main.post { found.removeAll { it.name == info.serviceName }; onFound?.invoke() }
            }
            override fun onServiceFound(info: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, code: Int) {}
                    @Suppress("DEPRECATION")
                    override fun onServiceResolved(resolved: NsdServiceInfo) {
                        val host = preferredHost(resolved) ?: return
                        main.post {
                            val peer = Peer(resolved.serviceName, host, resolved.port)
                            found.removeAll { it.name == peer.name }
                            found += peer
                            // The same Mac again, at a new address: keep the paired one current.
                            if (peer.name == pairedName) {
                                prefs.edit().putString("host", host.hostAddress).putInt("port", peer.port).apply()
                                wake.release()
                            }
                            onFound?.invoke()
                        }
                    }
                })
            }
        }
        discovery = listener
        nsd.discoverServices(MAC_SERVICE, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    /** An IPv4 address when the Mac has one: link-local IPv6 needs a scope that URLs handle badly. */
    private fun preferredHost(info: NsdServiceInfo): InetAddress? {
        val all = if (Build.VERSION.SDK_INT >= 34) info.hostAddresses else listOfNotNull(@Suppress("DEPRECATION") info.host)
        return all.firstOrNull { it is java.net.Inet4Address } ?: all.firstOrNull()
    }

    fun stopDiscovery() {
        discoveryHolds = maxOf(0, discoveryHolds - 1)
        if (discoveryHolds > 0) return
        discovery?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        discovery = null
    }

    // ---- pairing and sending (phone to Mac) ----

    /** Pairs with [peer] using the six-digit [code] Phi+ shows. Keeps the shared key sealed in the keystore. [done] runs on the main thread. */
    fun pair(peer: Peer, code: String, done: (Boolean) -> Unit) {
        io.execute {
            val key = runCatching {
                val body = JSONObject().put("code", code).put("device", Build.MODEL).toString()
                val reply = post(peer, "/pair", body, null) ?: return@runCatching null
                JSONObject(reply).optString("key").takeIf { it.isNotEmpty() }
            }.getOrNull()
            if (key != null) {
                val sealed = Base64.encodeToString(box.encrypt(key.toByteArray()), Base64.NO_WRAP)
                prefs.edit().putString("key", sealed).putString("name", peer.name)
                    .putString("host", peer.host.hostAddress).putInt("port", peer.port).apply()
            }
            main.post { if (key != null) pairedState.value = true; done(key != null) }
        }
    }

    fun unpair() {
        stopReceiving()
        prefs.edit().remove("key").remove("name").remove("host").remove("port").apply()
        pairedState.value = false
    }

    /** Sends [tabs] to the paired Mac in one request. [done] runs on the main thread with whether it was taken. */
    fun send(tabs: List<Tab>, done: (Boolean) -> Unit) {
        io.execute {
            val ok = runCatching {
                val key = pairingKey() ?: return@runCatching false
                val peer = pairedPeer() ?: return@runCatching false
                post(peer, "/tabs", tabsJson(tabs), key) != null
            }.getOrDefault(false)
            main.post { done(ok) }
        }
    }

    // ---- receiving (Mac to phone; only while Psi is in front) ----

    /** Tabs sent from the Mac. Called on the main thread. */
    var onReceive: ((List<Tab>) -> Unit)? = null
    @Volatile private var inbox: Thread? = null
    @Volatile private var inboxSocket: Socket? = null
    /** Released when discovery finds the paired Mac again, to end a back-off early. */
    private val wake = java.util.concurrent.Semaphore(0)
    private var lastRefind = 0L
    private val random = SecureRandom()

    fun startReceiving() {
        if (inbox != null || !isPaired) return
        val t = Thread({ inboxLoop() }, "psi-bridge-inbox").apply { priority = Thread.NORM_PRIORITY - 1; isDaemon = true }
        inbox = t
        t.start()
    }

    fun stopReceiving() {
        val t = inbox ?: return
        inbox = null
        t.interrupt()
        runCatching { inboxSocket?.close() }
    }

    /** Keeps one request waiting at the Mac; each answer may carry tabs. Backs off while the Mac can't be reached. */
    private fun inboxLoop() {
        val me = Thread.currentThread()
        var backoff = 1000L
        while (inbox === me) {
            val key = pairingKey()
            val peer = pairedPeer()
            val nonce = ByteArray(12).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }
            val reply = if (key != null && peer != null)
                post(peer, "/inbox", JSONObject().put("n", nonce).toString(), key, readTimeout = 35_000,
                    // A Mac's handshake sometimes takes a few seconds; waiting beats starting over.
                    connectTimeout = 8000) {
                    inboxSocket = it
                    if (inbox !== me) runCatching { it.close() }
                }
            else null
            if (inbox !== me) break
            if (reply != null) {
                backoff = 1000
                val tabs = runCatching { parseTabs(reply) }.getOrDefault(emptyList())
                if (tabs.isNotEmpty()) main.post { onReceive?.invoke(tabs) }
            } else {
                // The Mac quit, slept or moved: look for it again, and wait a little longer each time.
                main.post { refind() }
                wake.drainPermits()
                try { wake.tryAcquire(backoff, java.util.concurrent.TimeUnit.MILLISECONDS) } catch (_: InterruptedException) { break }
                backoff = minOf(backoff * 2, 30_000)
            }
        }
    }

    /** Looks for the paired Mac for a few seconds, at most once a minute. Main thread. */
    private fun refind() {
        val now = System.currentTimeMillis()
        if (inbox == null || now - lastRefind < 60_000) return
        lastRefind = now
        startDiscovery()
        main.postDelayed({ stopDiscovery() }, 12_000)
    }

    // ---- helpers ----

    private fun pairingKey(): ByteArray? {
        val sealed = prefs.getString("key", null) ?: return null
        return runCatching { box.decrypt(Base64.decode(sealed, Base64.NO_WRAP)) }.getOrNull()
    }

    private fun pairedPeer(): Peer? {
        val host = prefs.getString("host", null) ?: return null
        return Peer(pairedName ?: "", InetAddress.getByName(host), prefs.getInt("port", 0))
    }

    /**
     * POSTs [body] to [peer] over a plain socket. Android's HTTP stack refuses cleartext, and the
     * bridge never leaves the local network, so it speaks the few lines of HTTP itself rather than
     * opening cleartext up for the whole app. With a [key], the request is signed with a timestamp.
     * Returns the reply body on 200, or null.
     */
    private fun post(peer: Peer, path: String, body: String, key: ByteArray?, readTimeout: Int = 3000,
                     connectTimeout: Int = 2000, opened: ((Socket) -> Unit)? = null): String? = try {
        Socket().use { socket ->
            opened?.invoke(socket)
            socket.connect(java.net.InetSocketAddress(peer.host, peer.port), connectTimeout)
            socket.soTimeout = readTimeout
            val bytes = body.toByteArray()
            val head = StringBuilder("POST $path HTTP/1.1\r\nHost: phiplus\r\nContent-Type: application/json\r\n")
            if (key != null) {
                val ts = (System.currentTimeMillis() / 1000).toString()
                head.append("X-Psi-Time: $ts\r\nX-Psi-Sig: ${sign(key, ts, body)}\r\n")
            }
            head.append("Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n")
            socket.getOutputStream().apply { write(head.toString().toByteArray()); write(bytes); flush() }
            val inp = socket.getInputStream()
            val status = readLine(inp).split(' ').getOrNull(1)?.toIntOrNull()
            var length = 0
            while (true) {
                val line = readLine(inp)
                if (line.isEmpty()) break
                if (line.lowercase().startsWith("content-length:")) length = line.substringAfter(':').trim().toIntOrNull() ?: 0
            }
            if (status != 200) { Log.w(TAG, "bridge: HTTP $status on $path"); return@use null }
            if (length !in 0..MAX_BODY) return@use null
            String(ByteArray(length).also { readFully(inp, it) }, Charsets.UTF_8)
        }
    } catch (e: Exception) {
        if (path != "/inbox" || inbox != null) Log.w(TAG, "bridge: ${e.javaClass.simpleName} on $path")
        null
    }

    private fun readLine(inp: InputStream): String {
        val sb = StringBuilder()
        while (true) {
            val c = inp.read()
            if (c < 0 || c == '\n'.code) break
            if (c != '\r'.code) sb.append(c.toChar())
        }
        return sb.toString()
    }

    private fun readFully(inp: InputStream, buf: ByteArray) {
        var off = 0
        while (off < buf.size) {
            val n = inp.read(buf, off, buf.size - off)
            if (n < 0) throw EOFException()
            off += n
        }
    }

    /** Only web addresses are accepted from a Mac, and at most [MAX_TABS] in one send. */
    private fun parseTabs(text: String): List<Tab> {
        val arr = JSONObject(text).optJSONArray("tabs") ?: return emptyList()
        val out = ArrayList<Tab>()
        for (i in 0 until minOf(arr.length(), MAX_TABS)) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url")
            if (url.startsWith("https://") || url.startsWith("http://")) out += Tab(url, o.optString("title"))
        }
        return out
    }

    private fun tabsJson(tabs: List<Tab>): String {
        val arr = JSONArray()
        tabs.take(MAX_TABS).forEach { arr.put(JSONObject().put("url", it.url).put("title", it.title)) }
        return JSONObject().put("tabs", arr).toString()
    }

    companion object {
        /** Phi+ advertises this service on the Mac. */
        const val MAC_SERVICE = "_phiplus-bridge._tcp."
        const val MAX_BODY = 128 * 1024
        const val MAX_TABS = 50

        /** HMAC-SHA256 of "timestamp\nbody", hex. Both sides hold the same key from pairing. */
        fun sign(key: ByteArray, timestamp: String, body: String): String {
            val mac = javax.crypto.Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }
            return mac.doFinal("$timestamp\n$body".toByteArray()).joinToString("") { "%02x".format(it) }
        }
    }
}
