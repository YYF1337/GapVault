package org.gapvault.cold.vault

import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import android.content.Context
import org.gapvault.core.chain.Chain
import org.gapvault.core.vault.SeedMaterial
import org.gapvault.cold.auth.AuthGrant
import org.gapvault.cold.auth.SensitiveAction
import org.junit.Test

/**
 * 手动 QA 辅助：在真机上重建一个演示保险库（密码 + 24 词种子 + BTC 首地址）。
 *
 * 与其它仪器化测试相同，受 wipeAllowed 防呆约束：
 * 真机上已有保险库时必须显式传 `-e wipeAllowed=true`，否则拒绝执行。
 *
 * 运行：
 * ```
 * adb shell am instrument -e wipeAllowed=true \
 *   -e class org.gapvault.cold.vault.DemoVaultSetupInstrumentedTest \
 *   org.gapvault.cold.test/androidx.test.runner.AndroidJUnitRunner
 * ```
 */
class DemoVaultSetupInstrumentedTest {

    @Test
    fun createDemoVault() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val session = VaultSession(context)
        val wipeAllowed = InstrumentationRegistry.getArguments()
            .getString("wipeAllowed") == "true"
        check(wipeAllowed || !session.hasVault) {
            "真机上存在真实保险库；本测试会清空数据。" +
                "请先确认种子已备份，并以 -e wipeAllowed=true 显式允许。"
        }
        runCatching { session.wipe(AuthGrant.issue(SensitiveAction.WIPE_VAULT)) }
        session.create("Gapvault2026x".toCharArray())
        val seedId = try {
            val material = SeedMaterial.generate(24)
            try {
                val text = material.words().joinToString(" ")
                val record = session.importSeed("Seed 1", text)
                // 直接派生 BTC 首地址，保证 Bitcoin 网络页立即有内容可看
                runCatching { session.addSeedAccount(record.id, Chain.BTC) }
                record.id
            } finally {
                material.close()
            }
        } finally {
            session.close()
        }
        check(session.hasVault) { "演示保险库创建失败" }
    }
}
