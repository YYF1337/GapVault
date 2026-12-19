package org.gapvault.cold.vault

import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import android.content.Context
import org.gapvault.core.vault.SeedMaterial
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 手动 QA 辅助。只在专用空白设备上生成演示数据，默认跳过。
 *
 * ```
 * adb shell am instrument -e createDemoVault true \
 *   -e class org.gapvault.cold.vault.DemoVaultSetupInstrumentedTest \
 *   org.gapvault.cold.test/androidx.test.runner.AndroidJUnitRunner
 * ```
 */
class DemoVaultSetupInstrumentedTest {

    @Test
    fun createDemoVault() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("createDemoVault") == "true")
        val context = ApplicationProvider.getApplicationContext<Context>()
        VaultSession(context).use { session ->
            check(!session.hasVault) { "已有保险库，拒绝覆盖" }
            session.create("Gapvault2026x".toCharArray())
            SeedMaterial.generate(24).use { material ->
                session.importSeed("Seed 1", material.words().joinToString(" "))
            }
            check(session.hasVault) { "演示保险库创建失败" }
        }
    }
}
