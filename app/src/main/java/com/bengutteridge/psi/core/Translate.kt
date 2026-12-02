package com.bengutteridge.psi.core

import java.util.Locale

/** Translate targets: DeepL's codes, the matching on-device (Firefox) code, and a name. */
object Translate {
    data class Target(val deepl: String, val gecko: String, val name: String)

    val targets = listOf(
        Target("EN-GB", "en", "English (UK)"), Target("EN-US", "en", "English (US)"),
        Target("DE", "de", "German"), Target("FR", "fr", "French"), Target("ES", "es", "Spanish"),
        Target("IT", "it", "Italian"), Target("NL", "nl", "Dutch"), Target("PL", "pl", "Polish"),
        Target("PT-PT", "pt", "Portuguese"), Target("PT-BR", "pt", "Portuguese (Brazil)"),
        Target("SV", "sv", "Swedish"), Target("DA", "da", "Danish"), Target("FI", "fi", "Finnish"),
        Target("CS", "cs", "Czech"), Target("EL", "el", "Greek"), Target("TR", "tr", "Turkish"),
        Target("UK", "uk", "Ukrainian"), Target("RU", "ru", "Russian"), Target("JA", "ja", "Japanese"),
        Target("KO", "ko", "Korean"), Target("ZH-HANS", "zh", "Chinese (simplified)"),
    )

    fun target(code: String) = targets.firstOrNull { it.deepl == code } ?: targets[0]

    /** The phone's language as a DeepL target. */
    fun defaultTarget(l: Locale = Locale.getDefault()): String = when (l.language) {
        "en" -> if (l.country == "US") "EN-US" else "EN-GB"
        "pt" -> if (l.country == "BR") "PT-BR" else "PT-PT"
        "zh" -> "ZH-HANS"
        else -> targets.firstOrNull { it.gecko == l.language }?.deepl ?: "EN-GB"
    }

    /** DeepL free keys end in ":fx" and use their own host. */
    fun endpoint(key: String) = if (key.trim().endsWith(":fx")) "https://api-free.deepl.com/v2/translate" else "https://api.deepl.com/v2/translate"

    fun languageName(tag: String): String = Locale.forLanguageTag(tag).getDisplayLanguage(Locale.getDefault()).ifEmpty { tag }
}
