package com.example.ui.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.example.data.prefs.AppLanguage

val LocalAppLanguage = staticCompositionLocalOf { AppLanguage.BN }

@Composable
fun tr(bn: String, en: String): String {
    return if (LocalAppLanguage.current == AppLanguage.EN) en else bn
}

fun bilingual(language: AppLanguage, bn: String, en: String): String {
    return if (language == AppLanguage.EN) en else bn
}
