package com.progeo.lang

import java.util.Locale

/** Android sets the default locale to the app's language (per-app language on Android 13+). */
internal actual fun systemLanguage(): String = Locale.getDefault().language
