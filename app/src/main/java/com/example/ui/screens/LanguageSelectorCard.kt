package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.prefs.AppLanguage
import com.example.ui.components.ObsidianCard
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.CyanPulseDim
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.MonoTextStyles
import com.example.ui.theme.ObsidianOutline
import com.example.ui.theme.ObsidianSurfaceHigh

@Composable
fun LanguageSelectorCard(
    currentLanguage: AppLanguage,
    onSelectLanguage: (AppLanguage) -> Unit,
    modifier: Modifier = Modifier
) {
    val isEnglish = currentLanguage == AppLanguage.EN
    val subText = if (isEnglish) {
        "Language set to English (UI labels & metrics in English)."
    } else {
        "ভাষা বাংলায় সেট করা হয়েছে (UI লেবেল ও পরিসংখ্যান বাংলায়)।"
    }

    ObsidianCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("language_selector_card"),
        borderColor = CyanPulse.copy(alpha = 0.45f)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isEnglish) "App Language (ভাষা)" else "অ্যাপের ভাষা (Language)",
                    style = MaterialTheme.typography.titleSmall,
                    color = InkPrimary
                )
                Text(
                    text = currentLanguage.label,
                    style = MonoTextStyles.microMetric,
                    color = CyanPulse
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppLanguage.entries.forEach { lang ->
                    val isSelected = lang == currentLanguage
                    val bg = if (isSelected) CyanPulseDim else ObsidianSurfaceHigh
                    val fg = if (isSelected) CyanPulse else InkSecondary
                    val border = if (isSelected) CyanPulse else ObsidianOutline

                    Surface(
                        onClick = { onSelectLanguage(lang) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("language_${lang.code}_button"),
                        shape = RoundedCornerShape(10.dp),
                        color = bg,
                        border = BorderStroke(1.dp, border)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = lang.label,
                                style = MonoTextStyles.compactMetric.copy(
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = fg,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
            Text(
                text = subText,
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary
            )
        }
    }
}
