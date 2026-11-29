package org.gapvault.shared.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper

/**
 * 剪贴板辅助：复制后 60 秒自动清除。
 *
 * 冷钱包复制的多是公开地址，但地址会关联交易图谱；签名信封等数据粘贴后也应及时消失。
 * 自动清除仅在进程存活期间有效——应用被系统回收后系统剪贴板仍在，此为 Android 平台限制，
 * 文档与 UI 提示已说明。
 */
object GvClipboard {

    private const val AUTO_CLEAR_MS = 60_000L

    private val handler = Handler(Looper.getMainLooper())
    private var pendingClear: Runnable? = null

    fun copy(context: Context, text: String) {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        manager.setPrimaryClip(ClipData.newPlainText("GapVault", text))
        pendingClear?.let { handler.removeCallbacks(it) }
        val clear = Runnable {
            // clearPrimaryClip 需要 API 28；更早版本无法程序化清除，只能覆盖。
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                runCatching { manager.clearPrimaryClip() }
            }
        }
        pendingClear = clear
        handler.postDelayed(clear, AUTO_CLEAR_MS)
    }
}
