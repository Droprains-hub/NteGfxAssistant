package com.yunxi.ntegfx.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import com.yunxi.ntegfx.ui.text.DisplayText as Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yunxi.ntegfx.BuildConfig
import com.yunxi.ntegfx.R
import com.yunxi.ntegfx.core.prefs.AccentColor
import com.yunxi.ntegfx.core.prefs.DarkMode
import com.yunxi.ntegfx.core.prefs.Language
import com.yunxi.ntegfx.core.prefs.ThemeStyle
import com.yunxi.ntegfx.ui.AppViewModel
import com.yunxi.ntegfx.ui.LocalStrings
import com.yunxi.ntegfx.ui.text.Kaomoji
import com.yunxi.ntegfx.ui.components.AdaptiveColumns
import com.yunxi.ntegfx.ui.components.AccentSwatch
import com.yunxi.ntegfx.ui.components.DividerThin
import com.yunxi.ntegfx.ui.components.NteCard
import com.yunxi.ntegfx.ui.components.NteSwitch
import com.yunxi.ntegfx.ui.components.PageTitle
import com.yunxi.ntegfx.ui.components.SectionHeader
import com.yunxi.ntegfx.ui.components.SettingRow
import com.yunxi.ntegfx.ui.config.OptionList
import com.yunxi.ntegfx.ui.config.ParamRow
import com.yunxi.ntegfx.ui.theme.LocalNteDimens
import com.yunxi.ntegfx.ui.theme.Stagger

@Composable
fun SettingsScreen(vm: AppViewModel) {
    val strings = LocalStrings.current
    val settings = vm.settings
    val dimens = LocalNteDimens.current

    var showLicenses by remember { mutableStateOf(false) }

    val scroll = rememberScrollState()

    val collapse by remember { derivedStateOf { (scroll.value / 340f).coerceIn(0f, 1f) } }

    var expanded by remember { mutableStateOf<SettingsField?>(null) }

    @Composable
    fun <T> Choice(
        field: SettingsField,
        title: String,
        current: T,
        options: List<Pair<T, String>>,
        swatch: ((T) -> Color)? = null,
        select: (T) -> Unit,
    ) {
        val selected = options.indexOfFirst { it.first == current }.coerceAtLeast(0)
        val open = expanded == field
        fun choose(index: Int) {
            expanded = null
            select(options[index].first)
        }
        ParamRow(
            title = title,
            value = options[selected].second,
            enabled = true,
            expanded = open,
            onToggle = { expanded = if (open) null else field },
            onHelp = null,
        ) {
            if (swatch == null) {
                OptionList(options.map { it.second }, selected, enabled = true, onSelect = ::choose)
            } else {
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    options.forEachIndexed { index, (value, label) ->
                        AccentSwatch(
                            color = swatch(value),
                            selected = index == selected,
                            label = label,
                            modifier = Modifier.weight(1f),
                            onClick = { choose(index) },
                        )
                    }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = dimens.pagePadding),
    ) {
        Spacer(Modifier.height(26.dp))
        PageTitle(strings.tabSettings, collapse = collapse)
        Spacer(Modifier.height(18.dp))
        AdaptiveColumns(
            leading = {
                Stagger(0) { SectionHeader(strings.appearance) }
                Stagger(0) {
                    NteCard(contentPadding = 0.dp, animateSize = false) {
                        Choice(
                            SettingsField.THEME, strings.themeStyle, settings.themeStyle,
                            listOf(ThemeStyle.MD3 to "MD3", ThemeStyle.AURORA to strings.themeAurora),
                        ) { vm.setThemeStyle(it) }
                        if (settings.themeStyle == ThemeStyle.AURORA) {
                            DividerThin(startInset = 16.dp)
                            Choice(
                                SettingsField.ACCENT, strings.accentColor,
                                if (settings.accentColor == AccentColor.PURPLE) AccentColor.DEFAULT else settings.accentColor,
                                listOf(
                                    AccentColor.DEFAULT to strings.accentDefault,
                                    AccentColor.BLUE to strings.accentBlue,
                                    AccentColor.GREEN to strings.accentGreen,
                                    AccentColor.ORANGE to strings.accentOrange,
                                ),
                                swatch = {
                                    when (it) {
                                        AccentColor.DEFAULT, AccentColor.PURPLE -> Color(0xFFA78BFA)
                                        AccentColor.BLUE -> Color(0xFF3B82F6)
                                        AccentColor.GREEN -> Color(0xFF22C55E)
                                        AccentColor.ORANGE -> Color(0xFFF97316)
                                    }
                                },
                            ) { vm.setAccentColor(it) }
                        }
                        DividerThin(startInset = 16.dp)
                        Choice(
                            SettingsField.DARK_MODE, strings.darkMode, settings.darkMode,
                            listOf(
                                DarkMode.SYSTEM to strings.followSystem,
                                DarkMode.LIGHT to strings.light,
                                DarkMode.DARK to strings.dark,
                            ),
                        ) { vm.setDarkMode(it) }
                        if (settings.themeStyle == ThemeStyle.MD3) {
                            DividerThin(startInset = 16.dp)
                            Row(
                                Modifier.padding(horizontal = 16.dp, vertical = dimens.rowVertical),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(strings.dynamicColor, style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        strings.dynamicColorHint,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                NteSwitch(
                                    checked = settings.dynamicColor,
                                    onCheckedChange = { vm.setDynamicColor(it) },
                                    enabled = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(dimens.cardGap))
                Stagger(1) {
                    NteCard(contentPadding = 0.dp, animateSize = false) {
                        Choice(
                            SettingsField.LANGUAGE, strings.language, settings.language,
                            listOf(
                                Language.SYSTEM to strings.followSystem,
                                Language.ZH to strings.simplifiedChinese,
                                Language.EN to strings.englishLabel,
                                Language.KAOMOJI to Kaomoji.NAME,
                            ),
                        ) { vm.setLanguage(it) }
                    }
                }
            },
            trailing = {
                Stagger(2) { SectionHeader(strings.about) }
                Stagger(2) {
                    NteCard(contentPadding = 0.dp) {
                        AboutHeader()
                        DividerThin(startInset = 16.dp)
                        SettingRow(
                            title = strings.licenses,
                            leading = Icons.Filled.Info,
                            chevron = true,
                            onClick = { showLicenses = true },
                        )
                    }
                }
            },
        )

        Spacer(Modifier.height(40.dp))
    }

    if (showLicenses) {
        LicensesDialog(onDismiss = { showLicenses = false })
    }
}

private enum class SettingsField { THEME, ACCENT, DARK_MODE, LANGUAGE }

@Composable
private fun AboutHeader() {
    val strings = LocalStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            painter = painterResource(R.drawable.app_icon_cat),
            contentDescription = null,
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(16.dp)),
        )
        Spacer(Modifier.width(14.dp))
        Column {
            Text(
                strings.appName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private data class LicenseEntry(val name: String, val license: String)

@Composable
private fun LicensesDialog(onDismiss: () -> Unit) {
    val strings = LocalStrings.current
    val items = listOf(
        LicenseEntry("Jetpack Compose", "Apache-2.0"),
        LicenseEntry("Wuthering Visuals", "Apache-2.0"),
        LicenseEntry("And64InlineHook", "MIT"),
        LicenseEntry("shadowhook", "MIT"),
        LicenseEntry("bcdec", "MIT"),
        LicenseEntry("AndroidX Core / Activity / Lifecycle", "Apache-2.0"),
        LicenseEntry("AndroidX DataStore", "Apache-2.0"),
        LicenseEntry("Kotlin Standard Library", "Apache-2.0"),
        LicenseEntry("KotlinX Coroutines", "Apache-2.0"),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.licenses) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items.forEach { item ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                    ) {
                        Text(item.name, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            item.license,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(strings.close) } },
    )
}
