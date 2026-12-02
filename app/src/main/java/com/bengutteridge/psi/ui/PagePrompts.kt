package com.bengutteridge.psi.ui

import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bengutteridge.psi.core.AppTheme
import com.bengutteridge.psi.core.LocalPsi
import com.bengutteridge.psi.core.Presets
import com.bengutteridge.psi.core.psiColors
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate.BasePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse
import org.mozilla.geckoview.GeckoSession.PromptDelegate.DateTimePrompt.Type as DT

/**
 * What a page asks through the browser: dropdown menus, alert/confirm/prompt boxes, sign-in boxes, date and
 * colour pickers, file uploads, "leave this page?" and pop-ups. Each shows as a Psi card in its own small
 * window, so it also appears above an extension's popup sheet (Bitwarden's settings are mostly dropdowns).
 */
class PagePrompts(private val b: Browser) : PromptDelegate {

    /** Gecko titles boxes "The page at https://example.com says:"; Psi shows "example.com says". */
    private fun title(t: String?, fallback: String): String {
        val m = t?.let { Regex("^The page at (.+) says:?$").find(it.trim()) } ?: return t?.takeIf { it.isNotBlank() } ?: fallback
        return m.groupValues[1].substringAfter("://").substringBefore('/').removePrefix("www.") + " says"
    }

    private fun dismissed(p: BasePrompt): GeckoResult<PromptResponse> = GeckoResult.fromValue(p.dismiss())

    /** Shows [content] in a Psi card; the prompt is answered once, by a button, Back, a tap outside, or the page. */
    private fun show(prompt: BasePrompt, content: @Composable (answer: (PromptResponse) -> Unit) -> Unit): GeckoResult<PromptResponse> {
        val act = b.activity as? ComponentActivity ?: return dismissed(prompt)
        val result = GeckoResult<PromptResponse>()
        val dialog = ComponentDialog(act)
        var done = false
        val answer: (PromptResponse) -> Unit = { r -> if (!done) { done = true; result.complete(r); dialog.dismiss() } }
        dialog.setOnCancelListener { answer(prompt.dismiss()) }
        prompt.setDelegate(object : PromptDelegate.PromptInstanceDelegate {
            override fun onPromptDismiss(p: BasePrompt) { answer(prompt.dismiss()) } // the page moved on
        })
        dialog.setContentView(ComposeView(act).apply {
            setContent { PromptTheme(b) { PromptCard { content(answer) } } }
        })
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(0))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.4f)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dialog.show()
        return result
    }

    override fun onAlertPrompt(session: GeckoSession, prompt: PromptDelegate.AlertPrompt) = show(prompt) { answer ->
        Heading(title(prompt.title, "This page says")); Message(prompt.message)
        Buttons(primary = "OK" to { answer(prompt.dismiss()) })
    }

    override fun onButtonPrompt(session: GeckoSession, prompt: PromptDelegate.ButtonPrompt) = show(prompt) { answer ->
        Heading(title(prompt.title, "This page asks")); Message(prompt.message)
        Buttons(primary = "OK" to { answer(prompt.confirm(PromptDelegate.ButtonPrompt.Type.POSITIVE)) },
            secondary = "Cancel" to { answer(prompt.confirm(PromptDelegate.ButtonPrompt.Type.NEGATIVE)) })
    }

    override fun onTextPrompt(session: GeckoSession, prompt: PromptDelegate.TextPrompt) = show(prompt) { answer ->
        var text by remember { mutableStateOf(prompt.defaultValue ?: "") }
        Heading(title(prompt.title, "This page asks")); Message(prompt.message)
        Field(text, { text = it }, "")
        Buttons(primary = "OK" to { answer(prompt.confirm(text)) }, secondary = "Cancel" to { answer(prompt.dismiss()) })
    }

    override fun onAuthPrompt(session: GeckoSession, prompt: PromptDelegate.AuthPrompt) = show(prompt) { answer ->
        val onlyPassword = prompt.authOptions.flags and PromptDelegate.AuthPrompt.AuthOptions.Flags.ONLY_PASSWORD != 0
        var user by remember { mutableStateOf(prompt.authOptions.username ?: "") }
        var pass by remember { mutableStateOf(prompt.authOptions.password ?: "") }
        Heading(prompt.title ?: "Sign in"); Message(prompt.message)
        if (!onlyPassword) Field(user, { user = it }, "User name")
        Field(pass, { pass = it }, "Password", password = true)
        Buttons(primary = "Sign in" to { answer(if (onlyPassword) prompt.confirm(pass) else prompt.confirm(user, pass)) },
            secondary = "Cancel" to { answer(prompt.dismiss()) })
    }

    override fun onChoicePrompt(session: GeckoSession, prompt: PromptDelegate.ChoicePrompt) = show(prompt) { answer ->
        val multiple = prompt.type == PromptDelegate.ChoicePrompt.Type.MULTIPLE
        val picked = remember { mutableStateOf(flatten(prompt.choices).filter { it.selected }.map { it.id }.toSet()) }
        prompt.title?.takeIf { it.isNotBlank() }?.let { Heading(it) }
        prompt.message?.takeIf { it.isNotBlank() }?.let { Message(it) }
        Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
            prompt.choices.forEach { ChoiceRow(it, multiple, picked.value) { c ->
                if (multiple) picked.value = if (c.id in picked.value) picked.value - c.id else picked.value + c.id
                else answer(prompt.confirm(c))
            } }
        }
        if (multiple) Buttons(primary = "Done" to { answer(prompt.confirm(picked.value.toTypedArray())) }, secondary = "Cancel" to { answer(prompt.dismiss()) })
    }

    private fun flatten(list: Array<PromptDelegate.ChoicePrompt.Choice>): List<PromptDelegate.ChoicePrompt.Choice> =
        list.flatMap { c -> if (c.items != null) flatten(c.items!!) else listOf(c) }

    override fun onColorPrompt(session: GeckoSession, prompt: PromptDelegate.ColorPrompt) = show(prompt) { answer ->
        val palette = (prompt.predefinedValues?.toList().orEmpty() + listOfNotNull(prompt.defaultValue) + listOf(
            "#000000", "#5f6368", "#ffffff", "#d93025", "#f29900", "#fbbc04", "#188038", "#1e8e3e",
            "#12b5cb", "#1a73e8", "#4a3aff", "#9334e6", "#e52592", "#a142f4", "#795548", "#9e9e9e")).distinct().take(24)
        Heading(prompt.title ?: "Pick a colour")
        palette.chunked(6).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                row.forEach { hex ->
                    val col = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color.Gray)
                    val current = hex.equals(prompt.defaultValue, ignoreCase = true)
                    Box(Modifier.size(38.dp).clip(CircleShape).background(col)
                        .border(if (current) 2.5.dp else 1.dp, if (current) LocalPsi.current.acc else LocalPsi.current.edge, CircleShape)
                        .clickable { answer(prompt.confirm(hex.lowercase())) })
                }
            }
        }
        Buttons(secondary = "Cancel" to { answer(prompt.dismiss()) })
    }

    override fun onDateTimePrompt(session: GeckoSession, prompt: PromptDelegate.DateTimePrompt): GeckoResult<PromptResponse> {
        val act = b.activity ?: return dismissed(prompt)
        val result = GeckoResult<PromptResponse>()
        var done = false
        fun answer(r: PromptResponse) { if (!done) { done = true; result.complete(r) } }
        val now = java.time.LocalDateTime.now()
        val v = prompt.defaultValue.orEmpty()
        val date = runCatching { when (prompt.type) {
            DT.MONTH -> java.time.YearMonth.parse(v).atDay(1)
            DT.DATETIME_LOCAL -> java.time.LocalDateTime.parse(v).toLocalDate()
            DT.WEEK -> java.time.LocalDate.parse(v.substring(0, 4) + "-01-04").with(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR, v.substringAfter("W").toLong())
            else -> java.time.LocalDate.parse(v)
        } }.getOrDefault(now.toLocalDate())
        val time = runCatching { if (prompt.type == DT.DATETIME_LOCAL) java.time.LocalDateTime.parse(v).toLocalTime() else java.time.LocalTime.parse(v) }
            .getOrDefault(now.toLocalTime())
        val theme = if (b.settings.theme == AppTheme.LIGHT) android.R.style.Theme_DeviceDefault_Light_Dialog_Alert else android.R.style.Theme_DeviceDefault_Dialog_Alert
        fun pickTime(then: (java.time.LocalTime) -> Unit) = android.app.TimePickerDialog(act, theme, { _, h, m -> then(java.time.LocalTime.of(h, m)) },
            time.hour, time.minute, android.text.format.DateFormat.is24HourFormat(act)).apply { setOnCancelListener { answer(prompt.dismiss()) } }.show()
        if (prompt.type == DT.TIME) { pickTime { t -> answer(prompt.confirm("%02d:%02d".format(t.hour, t.minute))) }; return result }
        android.app.DatePickerDialog(act, theme, { _, y, m, d ->
            val picked = java.time.LocalDate.of(y, m + 1, d)
            when (prompt.type) {
                DT.MONTH -> answer(prompt.confirm("%04d-%02d".format(y, m + 1)))
                DT.WEEK -> answer(prompt.confirm("%04d-W%02d".format(picked.get(java.time.temporal.IsoFields.WEEK_BASED_YEAR), picked.get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR))))
                DT.DATETIME_LOCAL -> pickTime { t -> answer(prompt.confirm("%sT%02d:%02d".format(picked, t.hour, t.minute))) }
                else -> answer(prompt.confirm(picked.toString()))
            }
        }, date.year, date.monthValue - 1, date.dayOfMonth).apply {
            fun millis(s: String?) = runCatching { java.time.LocalDate.parse(s!!.take(10)).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()
            millis(prompt.minValue)?.let { datePicker.minDate = it }
            millis(prompt.maxValue)?.let { datePicker.maxDate = it }
            setOnCancelListener { answer(prompt.dismiss()) }
        }.show()
        return result
    }

    override fun onFilePrompt(session: GeckoSession, prompt: PromptDelegate.FilePrompt): GeckoResult<PromptResponse> {
        val act = b.activity ?: return dismissed(prompt)
        val host = b.host ?: return dismissed(prompt)
        val result = GeckoResult<PromptResponse>()
        val mimes: Array<String> = prompt.mimeTypes?.filter { it.contains('/') }?.map { it.toString() }?.toTypedArray() ?: emptyArray()
        host.openDocuments(mimes, prompt.type == PromptDelegate.FilePrompt.Type.MULTIPLE) { uris ->
            result.complete(when {
                uris.isNullOrEmpty() -> prompt.dismiss()
                uris.size == 1 -> prompt.confirm(act, uris[0])
                else -> prompt.confirm(act, uris.toTypedArray())
            })
        }
        return result
    }

    override fun onBeforeUnloadPrompt(session: GeckoSession, prompt: PromptDelegate.BeforeUnloadPrompt) = show(prompt) { answer ->
        Heading("Leave this page?"); Message("Changes you made may not be saved.")
        Buttons(primary = "Leave" to { answer(prompt.confirm(AllowOrDeny.ALLOW)) }, secondary = "Stay" to { answer(prompt.confirm(AllowOrDeny.DENY)) })
    }

    override fun onRepostConfirmPrompt(session: GeckoSession, prompt: PromptDelegate.RepostConfirmPrompt) = show(prompt) { answer ->
        Heading("Send the form again?"); Message("This page needs the information you entered before. Sending it again repeats what it did, like a payment.")
        Buttons(primary = "Send again" to { answer(prompt.confirm(AllowOrDeny.ALLOW)) }, secondary = "Cancel" to { answer(prompt.confirm(AllowOrDeny.DENY)) })
    }

    override fun onPopupPrompt(session: GeckoSession, prompt: PromptDelegate.PopupPrompt) = show(prompt) { answer ->
        Heading("Open a pop-up?")
        Message("The page wants to open " + (prompt.targetUri?.substringAfter("://")?.substringBefore('/')?.takeIf { it.isNotBlank() }?.let { "a window on $it" } ?: "a new window") + " by itself.")
        Buttons(primary = "Open" to { answer(prompt.confirm(AllowOrDeny.ALLOW)) }, secondary = "Block" to { answer(prompt.confirm(AllowOrDeny.DENY)) })
    }

    override fun onSharePrompt(session: GeckoSession, prompt: PromptDelegate.SharePrompt): GeckoResult<PromptResponse> {
        val act = b.activity ?: return dismissed(prompt)
        val text = listOfNotNull(prompt.text?.takeIf { it.isNotBlank() }, prompt.uri?.takeIf { it.isNotBlank() }).joinToString("\n")
        if (text.isEmpty()) return dismissed(prompt)
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
            .putExtra(android.content.Intent.EXTRA_TEXT, text).apply { prompt.title?.let { putExtra(android.content.Intent.EXTRA_SUBJECT, it) } }
        return runCatching { act.startActivity(android.content.Intent.createChooser(send, null)); GeckoResult.fromValue(prompt.confirm(PromptDelegate.SharePrompt.Result.SUCCESS)) }
            .getOrElse { GeckoResult.fromValue(prompt.confirm(PromptDelegate.SharePrompt.Result.FAILURE)) }
    }
}

@Composable
private fun PromptTheme(b: Browser, content: @Composable () -> Unit) {
    val s = b.settings
    val dark = when (s.theme) { AppTheme.DARK -> true; AppTheme.LIGHT -> false; AppTheme.SYSTEM -> isSystemInDarkTheme() }
    val colors = psiColors(Presets[s.preset.coerceIn(0, Presets.lastIndex)], dark, private = b.store.inPrivate)
    DesignScale {
        CompositionLocalProvider(LocalPsi provides colors, LocalIndication provides remember(colors.fill2) { PsiIndication(colors.fill2) }) { content() }
    }
}

@Composable
private fun PromptCard(content: @Composable () -> Unit) {
    val c = LocalPsi.current
    Column(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 14.dp)
        .glass(c.glassSolid, c.edge, RoundedCornerShape(22.dp)).padding(horizontal = 16.dp, vertical = 14.dp)) { content() }
}

@Composable
private fun Heading(text: String) {
    PsiText(text, size = 14.5.sp, weight = FontWeight.SemiBold, maxLines = 2)
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun Message(text: String?) {
    if (text.isNullOrBlank()) return
    Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
        PsiText(text, size = 13.sp, color = LocalPsi.current.ink2, maxLines = Int.MAX_VALUE)
    }
    Spacer(Modifier.height(10.dp))
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, hint: String, password: Boolean = false) {
    val c = LocalPsi.current
    Box(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(12.dp)).background(c.fill).padding(horizontal = 12.dp, vertical = 11.dp)) {
        if (value.isEmpty() && hint.isNotEmpty()) PsiText(hint, size = 13.5.sp, color = c.ink3)
        BasicTextField(value, onChange, Modifier.fillMaxWidth(), singleLine = true,
            textStyle = TextStyle(color = c.ink, fontSize = 13.5.sp), cursorBrush = SolidColor(c.acc),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else KeyboardType.Text))
    }
}

@Composable
private fun Buttons(primary: Pair<String, () -> Unit>? = null, secondary: Pair<String, () -> Unit>? = null) {
    val c = LocalPsi.current
    Spacer(Modifier.height(4.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        secondary?.let { (label, act) ->
            Box(Modifier.clip(Pill).background(c.fill).clickable(onClick = act).padding(horizontal = 18.dp, vertical = 10.dp)) {
                PsiText(label, size = 13.sp, weight = FontWeight.SemiBold)
            }
        }
        if (primary != null && secondary != null) Spacer(Modifier.width(8.dp))
        primary?.let { (label, act) ->
            Box(Modifier.clip(Pill).background(c.acc).clickable(onClick = act).padding(horizontal = 18.dp, vertical = 10.dp)) {
                PsiText(label, size = 13.sp, weight = FontWeight.SemiBold, color = if (c.dark) Color(0xFF111114) else Color.White)
            }
        }
    }
}

@Composable
private fun ChoiceRow(c: PromptDelegate.ChoicePrompt.Choice, multiple: Boolean, picked: Set<String>, onPick: (PromptDelegate.ChoicePrompt.Choice) -> Unit) {
    val p = LocalPsi.current
    when {
        c.separator -> Box(Modifier.fillMaxWidth().padding(vertical = 5.dp).height(1.dp).background(p.edge))
        c.items != null -> {
            PsiText(c.label, size = 11.5.sp, color = p.ink3, weight = FontWeight.SemiBold, modifier = Modifier.padding(start = 10.dp, top = 10.dp, bottom = 4.dp))
            c.items!!.forEach { ChoiceRow(it, multiple, picked, onPick) }
        }
        else -> {
            val on = c.id in picked
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (on) p.sel else Color.Transparent)
                .clickable(enabled = !c.disabled) { onPick(c) }.padding(horizontal = 10.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically) {
                PsiText(c.label, size = 13.5.sp, color = if (c.disabled) p.ink3 else p.ink, weight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 2, modifier = Modifier.weight(1f))
                if (on) Icon(PsiIcons.Check, null, tint = p.acc, modifier = Modifier.size(16.dp))
            }
        }
    }
}
