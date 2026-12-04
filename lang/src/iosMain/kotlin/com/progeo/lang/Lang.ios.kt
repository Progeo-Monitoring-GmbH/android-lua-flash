package com.progeo.lang

import platform.Foundation.NSLocale
import platform.Foundation.preferredLanguages

/** The app's first preferred language ("de-DE" → "de"): the app's own setting if there is one, else the phone's. */
internal actual fun systemLanguage(): String =
    (NSLocale.preferredLanguages.firstOrNull() as? String)?.substringBefore('-')?.substringBefore('_') ?: "en"
