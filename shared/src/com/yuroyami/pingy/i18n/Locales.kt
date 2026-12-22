package com.yuroyami.pingy.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf

/** The language for a device whose own language has no translation. */
const val DefaultLanguageTag: String = "en"

/**
 * Every translation, by language tag. [languageFor] picks one of these tags for a device.
 *
 * A new language needs one file and one entry here.
 */
val PingyLocales: Map<String, Strings> = mapOf(
    "en" to EnStrings,
    "ar" to ArStrings,
    "de" to DeStrings,
    "es" to EsStrings,
    "fa" to FaStrings,
    "fr" to FrStrings,
    "he" to HeStrings,
    "hi" to HiStrings,
    "id" to IdStrings,
    "it" to ItStrings,
    "ja" to JaStrings,
    "ko" to KoStrings,
    "nl" to NlStrings,
    "pl" to PlStrings,
    "pt" to PtStrings,
    "ru" to RuStrings,
    "tr" to TrStrings,
    "uk" to UkStrings,
    "vi" to ViStrings,
    "zh" to ZhHansStrings,
    "zh-Hant" to ZhHantStrings,
)

/** Regions that write Chinese with traditional characters. */
private val TraditionalChineseRegions = setOf("TW", "HK", "MO")

/**
 * The key of [PingyLocales] for a device language tag, such as `pt-BR` or `zh-Hant-TW`.
 *
 * Only Chinese has two translations. The script in the tag decides, then the region.
 */
fun languageFor(deviceTag: String): String {
    // A one-letter part starts the extensions, such as the digits in `zh-TW-u-nu-latn`.
    val parts = deviceTag.split('-', '_').takeWhile { it.length > 1 }
    if (parts.isEmpty()) return DefaultLanguageTag
    val language = parts.first().lowercase()
    if (language == "zh") {
        val script = parts.find { it.length == 4 }?.lowercase()
        val traditional = script == "hant" ||
            script == null && parts.any { it.uppercase() in TraditionalChineseRegions }
        return if (traditional) "zh-Hant" else "zh"
    }
    return if (language in PingyLocales) language else DefaultLanguageTag
}

/** Languages written right to left. Drives the mirrored-layout assertions in tests. */
val RtlLanguageTags: Set<String> = setOf("ar", "fa", "he")

/**
 * The active string set.
 *
 * `staticCompositionLocalOf` rather than `compositionLocalOf`: the value changes
 * only when the device language changes, so there is no reason to pay for
 * fine-grained invalidation on every read.
 */
val LocalStrings: ProvidableCompositionLocal<Strings> =
    staticCompositionLocalOf { EnStrings }

/** Shorthand for `LocalStrings.current` at call sites. */
val strings: Strings
    @Composable get() = LocalStrings.current
