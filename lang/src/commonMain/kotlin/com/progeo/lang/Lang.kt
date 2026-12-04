package com.progeo.lang

import kotlin.concurrent.Volatile

/**
 * The app's languages: **German** when the phone - or the app alone (Android 13+: system settings,
 * "App language"; iOS: Settings → app → Language) - is set to German, **English** otherwise.
 *
 * Every user-facing text is written as `tr("English", "Deutsch")` right where it is used, in every
 * module (the plain Kotlin modules :core and :teltonika have no Android resources). The language is
 * read on each call, so a text built after a language change is in the new language.
 */
object Lang {
    /** Fixes the language (tests); null follows the system. */
    @Volatile
    var override: String? = null

    /** "de" or "en". */
    val code: String
        get() = override ?: if (systemLanguage() == GERMAN) GERMAN else ENGLISH

    val german: Boolean get() = code == GERMAN

    const val GERMAN = "de"
    const val ENGLISH = "en"
}

/** [en] or [de], in the current language ([Lang]). */
fun tr(en: String, de: String): String = if (Lang.german) de else en

/** "1 profile" / "2 profiles" - [one] and [other] get the count in front ("%d" is not needed). */
fun trCount(count: Int, oneEn: String, otherEn: String, oneDe: String, otherDe: String): String =
    "$count " + if (count == 1) tr(oneEn, oneDe) else tr(otherEn, otherDe)

/** The language code ("de", "en", …) of the app's locale. */
internal expect fun systemLanguage(): String

