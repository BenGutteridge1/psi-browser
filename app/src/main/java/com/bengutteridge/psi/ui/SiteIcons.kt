package com.bengutteridge.psi.ui

import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import com.bengutteridge.psi.core.LocalPsi
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Sites' own icons. The page script fetches each one as part of the page (over Tor in private tabs)
 * and hands Psi a 64 px PNG. Normal sites' icons are kept on disk; private tabs' only in memory.
 */
class SiteIcons(private val dir: File) {
    /** host → icon, or null when the site has none. Absent: not known yet. */
    private val normal = mutableStateMapOf<String, ImageBitmap?>()
    private val private = mutableStateMapOf<String, ImageBitmap?>()
    private val asked = HashSet<String>()
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "psi-icons").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    private val main = Handler(Looper.getMainLooper())

    private fun file(host: String) = File(dir, MessageDigest.getInstance("SHA-1").digest(host.toByteArray()).joinToString("") { "%02x".format(it) } + ".png")

    fun has(host: String, inPrivate: Boolean) = (if (inPrivate) private else normal).containsKey(host)
    fun get(host: String, inPrivate: Boolean): ImageBitmap? = if (inPrivate) private[host] ?: normal[host] else normal[host]

    /** Loads a normal site's saved icon from disk (once). */
    fun request(host: String) {
        if (host.isEmpty() || normal.containsKey(host) || !asked.add(host)) return
        io.execute {
            val f = file(host)
            val bmp = if (f.exists()) runCatching { BitmapFactory.decodeFile(f.path)?.asImageBitmap() }.getOrNull() else null
            if (bmp != null) main.post { normal[host] = bmp }
        }
    }

    /** The page reported its icon ([png] base64) or that it has none. */
    fun put(host: String, inPrivate: Boolean, png: String?) {
        if (host.isEmpty()) return
        if (png == null) { (if (inPrivate) private else normal).putIfAbsent(host, null); return }
        io.execute {
            val bytes = runCatching { Base64.decode(png, Base64.DEFAULT) }.getOrNull() ?: return@execute
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() ?: return@execute
            if (!inPrivate) runCatching { dir.mkdirs(); file(host).writeBytes(bytes) }
            main.post { (if (inPrivate) private else normal)[host] = bmp }
        }
    }

    fun forgetPrivate() = private.clear()
    fun clearAll() { normal.clear(); asked.clear(); io.execute { dir.listFiles()?.forEach { it.delete() } } }
}

/**
 * A site's icon on a light rounded tile (so dark logos show on dark surfaces), or a Psi globe when
 * the site has none or it isn't known yet.
 */
@Composable
fun SiteIcon(b: Browser, host: String, size: Dp, inPrivate: Boolean = false, modifier: Modifier = Modifier) {
    val c = LocalPsi.current
    LaunchedEffect(host) { b.icons.request(host) }
    val icon = b.icons.get(host, inPrivate)
    if (icon != null) Box(modifier.size(size).clip(RoundedCornerShape(size * 0.28f)).background(Color.White.copy(alpha = 0.94f))
        .padding(size * 0.12f)) {
        Image(icon, null, contentScale = ContentScale.Fit, modifier = Modifier.size(size))
    } else Box(modifier.size(size).background(c.fill2, CircleShape), contentAlignment = Alignment.Center) {
        Icon(PsiIcons.Globe, null, tint = c.ink2, modifier = Modifier.size(size * 0.62f))
    }
}
