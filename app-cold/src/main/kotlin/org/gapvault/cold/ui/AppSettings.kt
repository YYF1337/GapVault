package org.gapvault.cold.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.gapvault.cold.R

/** 外观模式；不包含任何敏感信息。 */
internal enum class ThemeMode(val labelRes: Int) {
    SYSTEM(R.string.settings_theme_system),
    LIGHT(R.string.settings_theme_light),
    DARK(R.string.settings_theme_dark)
}

/** 界面语言；SYSTEM 跟随系统语言，缺英文时回落英文。语言名不翻译，ENGLISH/CHINESE 保持字面。 */
internal enum class LanguageMode(val tag: String?, val label: String?, val labelRes: Int?) {
    SYSTEM(null, null, R.string.settings_language_system),
    ENGLISH("en", "English", null),
    CHINESE("zh-CN", "简体中文", null)
}

/** 非敏感界面偏好，明文保存；保险库数据不经过此处。 */
internal object AppSettings {

    private const val PREFS = "gapvault.settings"
    private const val KEY_THEME = "theme_mode"
    private const val KEY_AUTO_LOCK = "auto_lock_seconds"
    private const val KEY_LANGUAGE = "language_mode"

    private var prefs: SharedPreferences? = null

    var themeMode by mutableStateOf(ThemeMode.SYSTEM)
        private set

    /** 无操作自动锁定秒数；0 表示关闭。 */
    var autoLockSeconds by mutableStateOf(0)
        private set

    var languageMode by mutableStateOf(LanguageMode.SYSTEM)
        private set

    /** 锁定策略变化后的通知，用于立即重排计时。 */
    var onAutoLockChanged: ((Int) -> Unit)? = null

    fun init(context: Context) {
        val store = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = store
        themeMode = runCatching {
            ThemeMode.valueOf(store.getString(KEY_THEME, ThemeMode.SYSTEM.name)!!)
        }.getOrDefault(ThemeMode.SYSTEM)
        autoLockSeconds = store.getInt(KEY_AUTO_LOCK, 0).coerceIn(0, 3600)
        languageMode = runCatching {
            LanguageMode.valueOf(store.getString(KEY_LANGUAGE, LanguageMode.SYSTEM.name)!!)
        }.getOrDefault(LanguageMode.SYSTEM)
    }

    fun updateTheme(mode: ThemeMode) {
        themeMode = mode
        prefs?.edit()?.putString(KEY_THEME, mode.name)?.apply()
    }

    fun updateAutoLock(seconds: Int) {
        val normalized = seconds.coerceIn(0, 3600)
        autoLockSeconds = normalized
        prefs?.edit()?.putInt(KEY_AUTO_LOCK, normalized)?.apply()
        onAutoLockChanged?.invoke(normalized)
    }

    fun updateLanguage(mode: LanguageMode) {
        languageMode = mode
        prefs?.edit()?.putString(KEY_LANGUAGE, mode.name)?.apply()
    }
}
