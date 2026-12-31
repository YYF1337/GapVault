package org.gapvault.view.dapp

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/** WalletKit 的配置绑定进程。仅在首次设置时启动，实际换项目需要重启。 */
internal class WalletConnectStartup {
    enum class Action { DISABLED, START, REUSE, RESTART }

    private var activeProject: String? = null
    private val ready = CompletableDeferred<Boolean>()

    fun configure(projectId: String): Action {
        if (activeProject != null) {
            return if (activeProject == projectId) Action.REUSE else Action.RESTART
        }
        if (projectId.isBlank()) return Action.DISABLED
        activeProject = projectId
        return Action.START
    }

    fun finish(success: Boolean) {
        ready.complete(success)
    }

    /** 浏览器深链可能先于 SDK 完成初始化。超时或取消后不再发起配对。 */
    suspend fun awaitReady(timeoutMs: Long = 10_000): Boolean =
        activeProject != null && withTimeoutOrNull(timeoutMs) { ready.await() } == true
}
