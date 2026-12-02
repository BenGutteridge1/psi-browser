package com.bengutteridge.psi.ui

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color as AColor
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.bengutteridge.psi.core.BarMetrics
import com.bengutteridge.psi.core.LocalPsi
import com.bengutteridge.psi.tabs.Tab

private data class Suggestion(val icon: ImageVector, val title: String, val sub: String?, val action: () -> Unit, val top: Boolean = false)

/**
 * Typing an address. The bar rises with the keyboard; suggestions float in their own card above it.
 * Suggestions come from this phone (history, bookmarks, open tabs). Nothing typed is sent anywhere
 * until you press Go, unless you turned on search suggestions (normal tabs only)
 * until you press Go. In private tabs the keyboard is asked not to learn what you type.
 */
@Composable
fun AddressEntry(b: Browser, @Suppress("UNUSED_PARAMETER") barM: BarMetrics) {
    // Follows the size setting like the rest of Psi (only the toolbar keeps fixed sizes).
    val m = com.bengutteridge.psi.core.scaledBarMetrics(b.settings.barSize)
    val c = LocalPsi.current
    val private = b.addressPrivate
    val startText = remember { b.addressPrefill?.also { b.addressPrefill = null } ?: b.current?.takeIf { it.private == private }?.url.orEmpty() }
    var text by remember { mutableStateOf(startText) }
    var showBookmarks by remember { mutableStateOf(false) }
    var completion by remember { mutableStateOf<String?>(null) }
    // Read when you press Go: the private chip can change after the field was created.
    val go: (String) -> Unit = { b.navigate(it, b.addressPrivate) }
    var engineSuggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    val suggestOn = b.settings.searchSuggestions && !private
    androidx.compose.runtime.LaunchedEffect(text, suggestOn) {
        val q = text.trim()
        if (!suggestOn || q.isEmpty() || q == startText || q.contains("://")) { engineSuggestions = emptyList(); return@LaunchedEffect }
        b.suggest.fetch(b.settings.searchEngine, q) { engineSuggestions = it }
    }

    val rows = buildList {
        val q = text.trim()
        if (showBookmarks) {
            b.history.bookmarks.take(8).forEach { e -> add(Suggestion(PsiIcons.Bookmark, e.title ?: e.url, Tab.hostOf(e.url), { go(e.url) })) }
        } else if (q.isNotEmpty() && q != startText) {
            completion?.let { host -> add(Suggestion(PsiIcons.Globe, host, "Top hit", { go(host) }, top = true)) }
            b.store.list(private).filter { !it.isNewTab && it.id != b.current?.id &&
                (it.displayTitle.contains(q, true) || it.url.orEmpty().contains(q, true)) }.take(2)
                .forEach { t -> add(Suggestion(PsiIcons.Tabs, t.displayTitle, "Switch to open tab", { b.overlay = Overlay.NONE; b.show(t) })) }
            if (!private) b.history.search(q, 4).filter { Tab.hostOf(it.url) != completion || it.url.length > (completion?.length ?: 0) + 12 }
                .forEach { e -> add(Suggestion(PsiIcons.History, e.title ?: Tab.hostOf(e.url), e.url.substringAfter("://"), { go(e.url) })) }
            add(Suggestion(PsiIcons.Search, q, null, { go(q) }))
            engineSuggestions.take(3).forEach { s -> add(Suggestion(PsiIcons.Search, s, null, { go(s) })) }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
        .pointerInput(Unit) { detectTapGestures { b.closeOverlay() } }) {
        // The bar always stays above the keyboard; the suggestions get whatever space is left and scroll.
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight().imePadding()
            .windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(WindowInsets.navigationBars)
            .padding(top = 12.dp, bottom = BarLift), verticalArrangement = Arrangement.Bottom) {
            run {
                Column(Modifier.weight(1f, fill = false).sheetMotion().padding(horizontal = 12.dp).fillMaxWidth()
                    .glass(c.glassSolid, c.edge, RoundedCornerShape(24.dp)).padding(6.dp).testTag("suggestions")) {
                  Column(Modifier.weight(1f, fill = false).verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                    rows.forEach { r ->
                        Row(Modifier.fillMaxWidth().background(if (r.top) c.fill else Color.Transparent, RoundedCornerShape(16.dp))
                            .clickable { r.action() }.padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(r.icon, null, tint = c.ink2, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                PsiText(r.title, size = 13.sp)
                                r.sub?.let { PsiText(it, size = 11.sp, color = c.ink2) }
                            }
                            if (r.top) PsiText("open", size = 11.sp, color = c.acc)
                        }
                    }
                  }
                    // Chips: paste and go, bookmarks, open in private
                    Row(Modifier.fillMaxWidth().padding(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val ctx = androidx.compose.ui.platform.LocalContext.current
                        Chip(PsiIcons.Clipboard, "Paste and go") {
                            val clip = (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
                            clip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.takeIf { it.isNotBlank() }?.let(go)
                        }
                        Chip(PsiIcons.Bookmark, "Bookmarks", on = showBookmarks) { showBookmarks = !showBookmarks }
                        Chip(PsiIcons.Scan, "Scan") { b.startScan() }
                        Spacer(Modifier.weight(1f))
                        Chip(PsiIcons.Mask, "Open in private tab", on = private) { b.addressPrivate = !private }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.padding(horizontal = m.side).fillMaxWidth().height(m.height)
                .glass(if (private) com.bengutteridge.psi.core.privateColors.glassSolid else c.glass, c.edge, RoundedCornerShape(50))
                .padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).height(m.address).background(c.fill, RoundedCornerShape(50)).padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart) {
                    UrlField(startText, private, c.ink.toArgb(), c.acc.copy(alpha = 0.45f).toArgb(), m.text,
                        // No completion from history while the private chip is on.
                        complete = { if (b.addressPrivate) null.also { completion = null } else b.history.complete(it).also { h -> completion = h } },
                        onText = { text = it; if (it.isEmpty()) completion = null },
                        onGo = { go(it) })
                }
                PsiIconButton(PsiIcons.Close, "Cancel", m.button, m.icon) { b.overlay = Overlay.NONE }
            }
        }
    }
}

@Composable
private fun Chip(icon: ImageVector, label: String, on: Boolean = false, onClick: () -> Unit) {
    val c = LocalPsi.current
    PsiIconButton(icon, label, 34.dp, 17.dp, background = if (on) c.acc.copy(alpha = 0.3f) else c.fill, onClick = onClick)
}

/**
 * The address field. A suggested completion shows as a highlighted "ghost" after what you typed; the
 * text itself is never rewritten under the keyboard (that fought the keyboard's word-building and lost
 * letters and deletes). Go accepts the suggestion; typing on or deleting just carries on.
 */
@Composable
private fun UrlField(start: String, private: Boolean, ink: Int, highlight: Int, size: Float,
                     complete: (String) -> String?, onText: (String) -> Unit, onGo: (String) -> Unit) {
    val goNow by androidx.compose.runtime.rememberUpdatedState(onGo)
    // Android's text box sizes text by Android's density; use Psi's design units like everything else.
    val textPx = with(androidx.compose.ui.platform.LocalDensity.current) { (size + 1f).sp.toPx() }
    val completeNow by androidx.compose.runtime.rememberUpdatedState(complete)
    AndroidView(
        modifier = Modifier.fillMaxWidth().testTag("urlField"),
        factory = { ctx ->
            val frame = android.widget.FrameLayout(ctx)
            val field = EditText(ctx)
            val ghost = android.widget.TextView(ctx)
            fun fit(t: android.widget.TextView) {
                t.background = null; t.setPadding(0, 0, 0, 0); t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, textPx); t.isSingleLine = true
                t.includeFontPadding = false; t.gravity = android.view.Gravity.CENTER_VERTICAL
            }
            fit(field); fit(ghost)
            ghost.setTextColor(ink); ghost.setBackgroundColor(highlight); ghost.visibility = android.view.View.INVISIBLE
            ghost.isClickable = false; ghost.importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
            field.apply {
                setTextColor(ink); setHintTextColor(AColor.argb(140, AColor.red(ink), AColor.green(ink), AColor.blue(ink)))
                highlightColor = highlight
                hint = "Search or address"
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                imeOptions = EditorInfo.IME_ACTION_GO or (if (private) EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING else 0)
                setText(start); selectAll()
            }
            var suffix = ""
            var lastTyped = start
            fun placeGhost() {
                val layout = field.layout
                val atEnd = field.selectionStart == field.text.length && field.selectionEnd == field.text.length
                if (suffix.isEmpty() || layout == null || !atEnd) { ghost.visibility = android.view.View.INVISIBLE; return }
                ghost.text = suffix
                ghost.translationX = field.paddingLeft + layout.getPrimaryHorizontal(field.text.length) - field.scrollX
                ghost.visibility = android.view.View.VISIBLE
            }
            field.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable) {
                    val typed = s.toString()
                    onText(typed)
                    // Only suggest while you're adding to the end; deleting clears the suggestion.
                    val growing = typed.length > lastTyped.length && typed.startsWith(lastTyped)
                    lastTyped = typed
                    val host = if (growing) completeNow(typed) else null.also { completeNow("") }
                    val bare = typed.removePrefix("https://").removePrefix("http://").removePrefix("www.")
                    suffix = if (host != null && bare.isNotEmpty() && host.startsWith(bare, ignoreCase = true)) host.substring(bare.length) else ""
                    field.post { placeGhost() }
                }
            })
            field.viewTreeObserver.addOnScrollChangedListener { placeGhost() }
            field.setOnEditorActionListener { _, id, ev ->
                if (id == EditorInfo.IME_ACTION_GO || ev?.keyCode == KeyEvent.KEYCODE_ENTER) {
                    goNow(field.text.toString() + if (ghost.visibility == android.view.View.VISIBLE) suffix else ""); true
                } else false
            }
            val lp = android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.CENTER_VERTICAL)
            frame.addView(field, lp)
            frame.addView(ghost, android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.CENTER_VERTICAL or android.view.Gravity.START))
            field.post {
                field.requestFocus()
                (ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
            }
            frame
        },
    )
}
