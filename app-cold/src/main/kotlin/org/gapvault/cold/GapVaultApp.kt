package org.gapvault.cold

import android.app.Application
import android.content.Context
import org.gapvault.cold.ui.LanguageMode
import java.util.Locale

/**
 * 应用级语言覆盖：读取本地化偏好后重建基础上下文，
 * 使 Application 与 Activity 两层都能按所选语言解析字符串资源。
 */
class GapVaultApp : Application() {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(applyLanguage(base))
    }

    companion object {

        /** 按偏好语言包装上下文；SYSTEM 时保持系统语言。 */
        fun applyLanguage(base: Context): Context {
            val prefs = base.getSharedPreferences("gapvault.settings", Context.MODE_PRIVATE)
            val mode = runCatching {
                LanguageMode.valueOf(prefs.getString("language_mode", LanguageMode.SYSTEM.name)!!)
            }.getOrDefault(LanguageMode.SYSTEM)
            val tag = mode.tag ?: return base
            val locale = Locale.forLanguageTag(tag)
            val config = base.resources.configuration
            config.setLocale(locale)
            return base.createConfigurationContext(config)
        }
    }
}
