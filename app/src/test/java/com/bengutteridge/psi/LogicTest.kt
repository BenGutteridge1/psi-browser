package com.bengutteridge.psi

import com.bengutteridge.psi.core.History
import com.bengutteridge.psi.core.Suggest
import com.bengutteridge.psi.core.UrlInput
import com.bengutteridge.psi.tabs.LivePolicy
import com.bengutteridge.psi.tabs.Tab
import com.bengutteridge.psi.tabs.TabCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePolicyTest {
    private fun live(id: String, t: Long, visible: Boolean = false, playing: Boolean = false) = LivePolicy.Live(id, t, visible, playing)

    @Test fun keepsUpToLimit() {
        assertEquals(emptyList<String>(), LivePolicy.toEvict(listOf(live("a", 1), live("b", 2), live("c", 3)), 3))
    }

    @Test fun evictsOldestFirst() {
        val out = LivePolicy.toEvict(listOf(live("a", 5), live("b", 1), live("c", 3), live("d", 9)), 2)
        assertEquals(listOf("b", "c"), out)
    }

    @Test fun neverEvictsVisibleOrPlaying() {
        val out = LivePolicy.toEvict(listOf(live("v", 1, visible = true), live("p", 2, playing = true), live("x", 3), live("y", 4)), 1)
        assertEquals(listOf("x", "y"), out)
    }

    @Test fun limitScalesWithMemory() {
        assertEquals(3, LivePolicy.limitFor(192)); assertEquals(4, LivePolicy.limitFor(256)); assertEquals(5, LivePolicy.limitFor(512))
    }

    @Test fun fiveHundredTabsStayBounded() {
        val tabs = (1..500).map { live("t$it", it.toLong(), visible = it == 250) }
        val evicted = LivePolicy.toEvict(tabs, 4)
        assertEquals(496, evicted.size)
        assertTrue("t250" !in evicted)
        assertTrue("t500" !in evicted && "t499" !in evicted && "t498" !in evicted)
    }
}

class TabCodecTest {
    @Test fun roundTrip() {
        val a = Tab("1", false, "https://example.org/", "Example", 42L)
        val b = Tab("2", false, null, null, 7L, desktop = true)
        val json = TabCodec.encode(listOf(a, b), "2")
        val back = TabCodec.decode(json, private = false)
        assertEquals("2", back.currentId)
        assertEquals(listOf("1", "2"), back.tabs.map { it.id })
        assertEquals("https://example.org/", back.tabs[0].url)
        assertEquals("Example", back.tabs[0].title)
        assertEquals(42L, back.tabs[0].lastActive)
        assertNull(back.tabs[1].url)
        assertTrue(back.tabs[1].desktop)
    }

    @Test fun privateFlagComesFromSpaceNotFile() {
        val json = TabCodec.encode(listOf(Tab("p", true, "https://a.test/")), null)
        assertTrue(TabCodec.decode(json, private = true).tabs.single().private)
    }

    @Test fun hostOf() {
        assertEquals("example.org", Tab.hostOf("https://www.example.org/path?q=1"))
        assertEquals("a.test:8080", Tab.hostOf("http://user@a.test:8080/"))
    }
}

class SuggestTest {
    private val entries = listOf(
        History.Entry("https://kestrel.video/watch?v=1", "Night drive", 14, 100),
        History.Entry("https://kestrel.video/", "Kestrel", 3, 50),
        History.Entry("https://kettle.example/", "Kettles", 20, 10),
        History.Entry("https://fieldnotes.blog/frost", "What survives a hard frost", 2, 200),
    )

    @Test fun completesMostVisitedHost() {
        assertEquals("kettle.example", Suggest.completeHost("ket", entries))
        assertEquals("kestrel.video", Suggest.completeHost("kes", entries))
        assertEquals("kestrel.video", Suggest.completeHost("https://www.kes", entries))
    }

    @Test fun noCompletionForSearchesOrPaths() {
        assertNull(Suggest.completeHost("kes trel", entries))
        assertNull(Suggest.completeHost("kestrel.video/", entries))
        assertNull(Suggest.completeHost("kestrel.video", entries))
    }

    @Test fun ranksUrlPrefixAboveTitle() {
        val r = Suggest.rank("frost", entries, 5)
        assertEquals("https://fieldnotes.blog/frost", r.first().url)
        assertEquals("https://kestrel.video/watch?v=1", Suggest.rank("kestrel", entries, 5).first().url)
    }
}

class UrlInputTest {
    private val ddg = "https://duckduckgo.com/?q=%s"
    @Test fun addresses() {
        assertEquals("https://example.org", UrlInput.toUrl("example.org", ddg))
        assertEquals("https://example.org/a?b=1", UrlInput.toUrl(" example.org/a?b=1 ", ddg))
        assertEquals("https://x.test", UrlInput.toUrl("https://x.test", ddg))
        assertEquals("http://localhost:8765/video.html", UrlInput.toUrl("localhost:8765/video.html", ddg))
        assertEquals("http://10.0.2.2:8000", UrlInput.toUrl("10.0.2.2:8000", ddg))
        assertEquals("about:config", UrlInput.toUrl("about:config", ddg))
    }

    @Test fun searches() {
        assertEquals("https://duckduckgo.com/?q=hard+frost", UrlInput.toUrl("hard frost", ddg))
        assertEquals("https://duckduckgo.com/?q=kotlin", UrlInput.toUrl("kotlin", ddg))
        assertEquals("https://duckduckgo.com/?q=what+is+1.5+in+cm", UrlInput.toUrl("what is 1.5 in cm", ddg))
    }

    // ---- stage 5 ----

    @Test fun downloadNamesFromContentDisposition() {
        val f = com.bengutteridge.psi.engine.Downloads.Companion
        assertEquals("report.pdf", f.fromDisposition("attachment; filename=\"report.pdf\""))
        assertEquals("plain.txt", f.fromDisposition("attachment; filename=plain.txt"))
        assertEquals("résumé 2026.pdf", f.fromDisposition("attachment; filename=\"fallback.pdf\"; filename*=UTF-8''r%C3%A9sum%C3%A9%202026.pdf"))
        assertNull(f.fromDisposition("inline"))
    }

    @Test fun translateTargetsFollowThePhonesLanguage() {
        val t = com.bengutteridge.psi.core.Translate
        assertEquals("EN-GB", t.defaultTarget(java.util.Locale.UK))
        assertEquals("EN-US", t.defaultTarget(java.util.Locale.US))
        assertEquals("DE", t.defaultTarget(java.util.Locale.GERMANY))
        assertEquals("PT-BR", t.defaultTarget(java.util.Locale.forLanguageTag("pt-BR")))
        assertEquals("ZH-HANS", t.defaultTarget(java.util.Locale.CHINA))
        assertEquals("EN-GB", t.defaultTarget(java.util.Locale.forLanguageTag("xx")))
        assertEquals("en", t.target("EN-US").gecko)
    }

    @Test fun deeplFreeKeysUseTheFreeHost() {
        val t = com.bengutteridge.psi.core.Translate
        assertEquals("https://api-free.deepl.com/v2/translate", t.endpoint("abc:fx"))
        assertEquals("https://api.deepl.com/v2/translate", t.endpoint("abc"))
    }

    @Test fun trackerSummaryListsBiggestFirst() {
        val k = com.bengutteridge.psi.engine.TrackerKinds
        assertEquals("analytics", k.of(4)); assertEquals("ads", k.of(2)); assertEquals("fingerprinting", k.of(128))
        assertEquals("9 analytics, 4 ads, 1 fingerprinting", k.summary(mapOf("ads" to 4, "fingerprinting" to 1, "analytics" to 9)))
    }

    // ---- stage 6 ----

    private fun qrFrame(text: String, size: Int = 480, invert: Boolean = false): ByteArray {
        val m = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, 240, 240)
        val y = ByteArray(size * size) { if (invert) 0 else 0xF0.toByte() }
        val off = (size - m.width) / 2
        for (r in 0 until m.height) for (c in 0 until m.width) if (m[c, r]) y[(off + r) * size + off + c] = if (invert) 0xF0.toByte() else 0x10
        return y
    }

    @Test fun readsAQrCodeFromACameraFrame() {
        assertEquals("https://example.org/qr?x=1", com.bengutteridge.psi.engine.QrDecode.decode(qrFrame("https://example.org/qr?x=1"), 480, 480))
    }

    @Test fun readsLightOnDarkCodes() {
        assertEquals("hello psi", com.bengutteridge.psi.engine.QrDecode.decode(qrFrame("hello psi", invert = true), 480, 480))
    }

    @Test fun noCodeGivesNothing() {
        assertNull(com.bengutteridge.psi.engine.QrDecode.decode(ByteArray(480 * 480) { 0x80.toByte() }, 480, 480))
    }
}
