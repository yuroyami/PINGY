package com.yuroyami.pingy.i18n

import kotlin.test.Test
import kotlin.test.assertEquals

class LanguageForTest {

    private fun assertPicks(language: String, vararg deviceTags: String) {
        for (tag in deviceTags) assertEquals(language, languageFor(tag), "for the device tag `$tag`")
    }

    @Test
    fun traditional_chinese_goes_by_script_first_and_region_second() {
        assertPicks("zh-Hant", "zh-TW", "zh-HK", "zh-MO", "zh-Hant", "zh-Hant-TW", "zh-Hant-CN", "zh_TW", "ZH-hant-tw", "zh-TW-u-nu-latn")
        assertPicks("zh", "zh", "zh-CN", "zh-SG", "zh-Hans", "zh-Hans-HK", "zh-Hans-TW", "zh-CN-u-nu-hant")
    }

    @Test
    fun a_region_does_not_hide_a_language() {
        assertPicks("pt", "pt", "pt-BR", "pt_PT")
        assertPicks("ar", "ar-EG", "ar-Arab-SA-u-nu-arab")
        assertPicks("he", "he-IL")
    }

    @Test
    fun an_unknown_language_reads_english() {
        assertPicks(DefaultLanguageTag, "sw-KE", "und", "", "x-private", "en-GB")
    }

    @Test
    fun every_translation_can_be_reached_by_its_own_tag() {
        for (tag in PingyLocales.keys) assertPicks(tag, tag)
    }
}
