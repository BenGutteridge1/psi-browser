package com.bengutteridge.psi.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import com.bengutteridge.psi.tabs.Tab
import com.bengutteridge.psi.tabs.TabStore
import java.io.FileOutputStream

/**
 * Tab thumbnails: small (360 px wide) WebP files decoded off the main thread into a memory cache.
 * Private tabs' thumbnails are never written to disk.
 */
class Thumbs(private val store: TabStore) {
    private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val main = Handler(Looper.getMainLooper())

    fun cached(tab: Tab): Bitmap? = cache.get(tab.id)

    fun load(tab: Tab, done: (Bitmap?) -> Unit) {
        cache.get(tab.id)?.let { done(it); return }
        if (tab.private) { done(null); return }
        store.runIo {
            val f = store.thumbFile(tab)
            val b = if (f.exists()) BitmapFactory.decodeFile(f.path) else null
            main.post { b?.let { cache.put(tab.id, it) }; done(b) }
        }
    }

    /** Shrinking a full-screen picture takes several ms, so it happens off the main thread (it ran
     *  during the tab-switch slide and cost frames). */
    fun put(tab: Tab, full: Bitmap) {
        store.runIo {
            val w = 360
            val h = (full.height * w / full.width.coerceAtLeast(1)).coerceAtMost((w * 1.6f).toInt())
            val scaled = Bitmap.createBitmap(Bitmap.createScaledBitmap(full, w, (full.height * w / full.width.coerceAtLeast(1)), true), 0, 0, w, h)
            main.post { cache.put(tab.id, scaled); tab.thumbVersion++ }
            if (tab.private) return@runIo
            val f = store.thumbFile(tab)
            f.parentFile?.mkdirs()
            FileOutputStream(f).use { scaled.compress(Bitmap.CompressFormat.WEBP_LOSSY, 70, it) }
        }
    }

    fun drop(tab: Tab) { cache.remove(tab.id) }
}
