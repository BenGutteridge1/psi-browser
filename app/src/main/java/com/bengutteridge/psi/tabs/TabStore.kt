package com.bengutteridge.psi.tabs

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bengutteridge.psi.TAG
import com.bengutteridge.psi.core.CryptoBox
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Both tab spaces and their files. The tab list is written at most every 400 ms, off the main
 * thread. Each tab's session state is its own file, so a busy tab never rewrites the whole list.
 * The private list and states are encrypted with a keystore key; private thumbnails stay in memory.
 */
class TabStore(context: Context) {
    val normal = mutableStateListOf<Tab>()
    val private = mutableStateListOf<Tab>()
    var currentNormalId by mutableStateOf<String?>(null)
    var currentPrivateId by mutableStateOf<String?>(null)
    var inPrivate by mutableStateOf(false)

    private val normalDir = File(context.filesDir, "tabs").apply { mkdirs() }
    private val privateDir = File(context.filesDir, "ptabs").apply { mkdirs() }
    /** Private tabs' data key: open only while the private space is unlocked. */
    val vault = com.bengutteridge.psi.core.PrivateVault(context, privateDir)
    /** Stage 2–3 key, kept only to move existing private tabs to the vault once. */
    private val legacy = CryptoBox("psi-private-tabs")
    private fun seal(private: Boolean, b: ByteArray) = if (private) vault.encrypt(b) else b
    private fun open(private: Boolean, b: ByteArray): ByteArray =
        if (!private) b else try { vault.decrypt(b) } catch (e: javax.crypto.AEADBadTagException) { legacy.decrypt(b) }
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "psi-tabs-io").apply { priority = Thread.NORM_PRIORITY - 1 } }
    private val main = Handler(Looper.getMainLooper())
    private val dirty = BooleanArray(2)

    fun list(private: Boolean) = if (private) this.private else normal
    fun currentId(private: Boolean) = if (private) currentPrivateId else currentNormalId
    fun current(private: Boolean = inPrivate): Tab? = currentId(private)?.let { id -> list(private).firstOrNull { it.id == id } }
    fun find(id: String): Tab? = normal.firstOrNull { it.id == id } ?: private.firstOrNull { it.id == id }

    fun load() {
        readIndex(false)?.let { normal.addAll(it.tabs); currentNormalId = it.currentId ?: it.tabs.lastOrNull()?.id }
        Log.i(TAG, "tabs loaded: ${normal.size} normal (private tabs stay locked until unlocked)")
    }

    /** Whether any private tabs are saved, without opening them. */
    fun hasPrivateTabs() = File(privateDir, "index.bin").exists()

    /** After the vault opens: reads the private tab list (and re-encrypts anything from the old key). */
    fun loadPrivate() {
        if (private.isNotEmpty()) return
        readIndex(true)?.let { idx ->
            private.addAll(idx.tabs); currentPrivateId = idx.currentId ?: idx.tabs.lastOrNull()?.id
            writeIndex(true) // always rewritten with the vault key
        }
        Log.i(TAG, "private tabs unlocked: ${private.size}")
    }

    /** Locking: saves the list, then forgets it and the key from memory. */
    fun lockPrivate() {
        if (private.isNotEmpty()) writeIndex(true)
        private.toList().forEach { it.state = null; it.stateLoaded = false }
        private.clear(); currentPrivateId = null
        io.execute { vault.lock() } // after any queued private writes
    }

    fun newTab(private: Boolean, url: String? = null, afterId: String? = null, first: Boolean = false): Tab {
        val tab = Tab(UUID.randomUUID().toString(), private, url)
        tab.stateLoaded = true
        val l = list(private)
        val at = if (first) 0 else afterId?.let { id -> l.indexOfFirst { it.id == id } }?.takeIf { it >= 0 }?.plus(1) ?: l.size
        l.add(at, tab)
        changed(private)
        return tab
    }

    fun select(tab: Tab) {
        tab.lastActive = System.currentTimeMillis()
        if (tab.private) currentPrivateId = tab.id else currentNormalId = tab.id
        changed(tab.private)
    }

    /** Removes [tab]; returns its index so it can be put back by [restore]. */
    fun remove(tab: Tab): Int {
        val l = list(tab.private)
        val i = l.indexOf(tab)
        if (i < 0) return -1
        l.removeAt(i)
        if (currentId(tab.private) == tab.id) {
            val next = l.getOrNull(i.coerceAtMost(l.size - 1))
            if (tab.private) currentPrivateId = next?.id else currentNormalId = next?.id
        }
        changed(tab.private)
        return i
    }

    /** Drag to reorder in the tab overview. */
    fun move(private: Boolean, from: Int, to: Int) {
        val l = list(private)
        if (from !in l.indices || to !in l.indices || from == to) return
        l.add(to, l.removeAt(from))
        changed(private)
    }

    fun restore(tab: Tab, index: Int) {
        val l = list(tab.private)
        l.add(index.coerceIn(0, l.size), tab)
        changed(tab.private)
    }

    /** Deletes the saved state of a tab that is gone for good (after the undo window). */
    fun forget(tab: Tab) {
        io.execute { stateFile(tab).delete(); thumbFile(tab).delete() }
    }

    /** Burn: private tabs, their saved pages and the key that encrypted them, all gone. */
    fun burnPrivate() {
        private.clear(); currentPrivateId = null
        io.execute {
            privateDir.listFiles()?.forEach { it.deleteRecursively() }
            vault.destroy()
        }
    }

    fun clear(private: Boolean) {
        val l = list(private)
        val gone = l.toList()
        l.clear()
        if (private) currentPrivateId = null else currentNormalId = null
        changed(private)
        io.execute { gone.forEach { stateFile(it).delete(); thumbFile(it).delete() } }
    }

    fun changed(private: Boolean) {
        val k = if (private) 1 else 0
        if (dirty[k]) return
        dirty[k] = true
        main.postDelayed({ dirty[k] = false; writeIndex(private) }, 400)
    }

    private fun writeIndex(private: Boolean) {
        val json = TabCodec.encode(list(private).toList(), currentId(private))
        io.execute {
            try {
                val bytes = json.toByteArray()
                if (private && !vault.unlocked) return@execute
                atomicWrite(File(dir(private), if (private) "index.bin" else "index.json"), seal(private, bytes))
            } catch (e: Exception) { Log.e(TAG, "tab index write failed", e) }
        }
    }

    private fun readIndex(private: Boolean): TabCodec.Index? = try {
        val f = File(dir(private), if (private) "index.bin" else "index.json")
        if (!f.exists()) null
        else {
            val raw = f.readBytes()
            TabCodec.decode(String(open(private, raw)), private)
        }
    } catch (e: Exception) { Log.e(TAG, "tab index read failed", e); null }

    fun saveState(tab: Tab, state: String) {
        tab.state = state; tab.stateLoaded = true
        io.execute {
            try {
                val bytes = state.toByteArray()
                if (tab.private && !vault.unlocked) return@execute
                atomicWrite(stateFile(tab), seal(tab.private, bytes))
            } catch (e: Exception) { Log.e(TAG, "state write failed", e) }
        }
    }

    /** Reads a tab's saved state off the main thread, then calls [done] on the main thread. */
    fun loadState(tab: Tab, done: (String?) -> Unit) {
        if (tab.stateLoaded) { done(tab.state); return }
        io.execute {
            val s = try {
                val f = stateFile(tab)
                if (f.exists()) f.readBytes().let { String(open(tab.private, it)) } else null
            } catch (e: Exception) { Log.e(TAG, "state read failed", e); null }
            main.post { tab.state = s; tab.stateLoaded = true; done(s) }
        }
    }

    fun thumbFile(tab: Tab) = File(normalDir, "thumbs/${tab.id}.webp")
    fun runIo(block: () -> Unit) = io.execute(block)

    private fun dir(private: Boolean) = if (private) privateDir else normalDir
    private fun stateFile(tab: Tab) = File(dir(tab.private), "state/${tab.id}" + if (tab.private) ".bin" else ".json")

    private fun atomicWrite(f: File, bytes: ByteArray) {
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }
}
