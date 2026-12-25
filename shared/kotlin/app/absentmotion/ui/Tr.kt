package app.absentmotion.ui

import androidx.compose.ui.text.intl.Locale

/** A screen text written in place, in the two languages the published APK carries. */
internal fun tr(en: String, es: String): String = if (Locale.current.language == "es") es else en
