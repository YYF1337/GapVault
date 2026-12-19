package org.gapvault.shared.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import java.util.UUID

/** 进程存活且系统允许访问剪贴板时，60 秒后只清理本次复制的内容。 */
object GvClipboard {
    private const val AUTO_CLEAR_MS = 60_000L
    private const val COPY_ID = "org.gapvault.copy_id"
    private val handler = Handler(Looper.getMainLooper())
    private var pendingClear: Runnable? = null

    fun copy(context: Context, text: String) {
        val manager = context.applicationContext.getSystemService(ClipboardManager::class.java) ?: return
        val id = UUID.randomUUID().toString()
        val clip = ClipData.newPlainText("GapVault", text)
        clip.description.extras = PersistableBundle().apply {
            putString(COPY_ID, id)
            // ClipDescription.EXTRA_IS_SENSITIVE 的兼容键，避免系统预览复制的内容。
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
        manager.setPrimaryClip(clip)
        pendingClear?.let { handler.removeCallbacks(it) }
        // 不在延迟任务中持有原文或 Activity。
        val clear = Runnable {
            pendingClear = null
            runCatching {
                if (manager.primaryClipDescription?.extras?.getString(COPY_ID) != id) return@runCatching
                if (Build.VERSION.SDK_INT >= 28) {
                    manager.clearPrimaryClip()
                } else {
                    manager.setPrimaryClip(ClipData.newPlainText("", ""))
                }
            }
        }
        pendingClear = clear
        handler.postDelayed(clear, AUTO_CLEAR_MS)
    }
}
