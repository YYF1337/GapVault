package org.gapvault.cold.security

import org.gapvault.cold.R

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Debug
import java.io.File
import java.security.MessageDigest

/**
 * 设备与应用运行环境安全检查。
 *
 * 范围：Root 迹象、调试环境、Hook/注入迹象、APK 签名基准一致性。
 * 检测结果仅为风险提示，不构成绝对防御；检测失败标记为 UNKNOWN，
 * 不将失败显示为安全。气隙冷端无网络权限，不包含联网检查项。
 * 文案随 [Context] 当前语言解析，标题由界面按检查 ID 渲染。
 */
enum class CheckResult { PASS, WARN, FAIL, UNKNOWN }

enum class RiskLevel { LOW, MEDIUM, HIGH, CRITICAL, UNKNOWN }

enum class SecurityCheckId {
    ROOT_INDICATORS,
    DEBUGGER,
    HOOK_FRAMEWORKS,
    APK_SIGNATURE,
    SYSTEM_INTEGRITY
}

data class SecurityCheck(
    val id: SecurityCheckId,
    val result: CheckResult,
    /** 已按当前语言解析后的展示文本。 */
    val detail: String
)

data class DeviceSecurityReport(
    val checks: List<SecurityCheck>,
    val level: RiskLevel
)

/** APK 签名基准：记录安装包证书的 SHA-256 指纹。 */
object SignatureBaseline {

    private const val PREF = "gapvault_security"
    private const val KEY_BASELINE = "apk_signature_sha256"

    /** 当前安装包签名证书的 SHA-256 指纹；获取失败返回 null。 */
    fun currentFingerprint(context: Context): String? = runCatching {
        val pm = context.packageManager
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                .signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures
        }
        signatures?.firstOrNull()?.toByteArray()?.let { bytes ->
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
                "%02x".format(it)
            }
        }
    }.getOrNull()

    /** 首次运行记录基准指纹；此后每次启动比对。 */
    fun baseline(context: Context): String? {
        val prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val stored = prefs.getString(KEY_BASELINE, null)
        if (stored == null) {
            currentFingerprint(context)?.let {
                prefs.edit().putString(KEY_BASELINE, it).apply()
                return it
            }
            return null
        }
        return stored
    }

    /** 清除基准（仅在用户明确确认安装包已更换时调用）。 */
    fun reset(context: Context) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().clear().apply()
    }
}

/**
 * 执行全部设备安全检查。所有检查均为本地只读操作，不联网、不上传数据。
 */
object DeviceSecurity {

    private val rootPaths = listOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/system/sd/xbin/su",
        "/vendor/bin/su",
        "/su/bin/su",
        "/data/local/xbin/su",
        "/data/local/bin/su",
        "/system/app/Superuser.apk",
        "/data/adb/magisk",
        "/sbin/magisk",
        "/data/local/tmp/magisk"
    )

    private val hookPaths = listOf(
        "/system/framework/XposedBridge.jar",
        "/system/bin/.ext/.su",
        "/data/adb/modules",
        "/data/local/tmp/re.frida.server",
        "/data/local/tmp/frida-server"
    )

    private val hookPackages = listOf(
        "de.robv.android.xposed.installer",
        "com.saurik.substrate",
        "io.github.lsposed.manager",
        "org.lsposed.manager"
    )

    fun runChecks(context: Context): DeviceSecurityReport {
        val checks = listOf(
            rootCheck(context),
            debuggerCheck(context),
            hookCheck(context),
            signatureCheck(context),
            systemIntegrityCheck(context)
        )
        return DeviceSecurityReport(checks, aggregate(checks))
    }

    /** 敏感操作前的快速检查：只返回整体风险等级。 */
    fun quickRisk(context: Context): RiskLevel = aggregate(runChecks(context).checks)

    private fun rootCheck(context: Context): SecurityCheck {
        val found = rootPaths.filter { File(it).exists() }
        val testKeys = Build.TAGS?.endsWith("test-keys") == true
        return when {
            found.isNotEmpty() -> SecurityCheck(
                SecurityCheckId.ROOT_INDICATORS,
                CheckResult.FAIL,
                context.getString(R.string.security_root_fail, found.joinToString("、"))
            )
            testKeys -> SecurityCheck(
                SecurityCheckId.ROOT_INDICATORS,
                CheckResult.WARN,
                context.getString(R.string.security_root_warn)
            )
            else -> SecurityCheck(
                SecurityCheckId.ROOT_INDICATORS,
                CheckResult.PASS,
                context.getString(R.string.security_root_pass)
            )
        }
    }

    private fun debuggerCheck(context: Context): SecurityCheck {
        val debuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val attached = Debug.isDebuggerConnected()
        val tracer = readTracerPid()
        return when {
            attached || (tracer != null && tracer > 0) -> SecurityCheck(
                SecurityCheckId.DEBUGGER,
                CheckResult.FAIL,
                context.getString(R.string.security_debug_fail)
            )
            debuggable -> SecurityCheck(
                SecurityCheckId.DEBUGGER,
                CheckResult.WARN,
                context.getString(R.string.security_debug_warn)
            )
            else -> SecurityCheck(
                SecurityCheckId.DEBUGGER,
                CheckResult.PASS,
                context.getString(R.string.security_debug_pass)
            )
        }
    }

    private fun hookCheck(context: Context): SecurityCheck {
        val files = hookPaths.filter { File(it).exists() }
        val pm = context.packageManager
        val packages = hookPackages.filter { pkg ->
            runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess
        }
        val mapsHits = runCatching {
            File("/proc/self/maps").readLines().count { line ->
                line.contains("frida", ignoreCase = true) ||
                    line.contains("xposed", ignoreCase = true) ||
                    line.contains("substrate", ignoreCase = true)
            }
        }.getOrNull()
        return when {
            files.isNotEmpty() || packages.isNotEmpty() -> {
                val detail = buildString {
                    if (files.isNotEmpty()) append(files.joinToString("、"))
                    if (packages.isNotEmpty()) {
                        append(if (files.isNotEmpty()) "；" else "")
                        append(packages.joinToString("、"))
                    }
                }
                SecurityCheck(
                    SecurityCheckId.HOOK_FRAMEWORKS,
                    CheckResult.FAIL,
                    context.getString(R.string.security_hook_fail, detail)
                )
            }
            mapsHits != null && mapsHits > 0 -> SecurityCheck(
                SecurityCheckId.HOOK_FRAMEWORKS,
                CheckResult.WARN,
                context.getString(R.string.security_hook_warn, mapsHits)
            )
            mapsHits == null -> SecurityCheck(
                SecurityCheckId.HOOK_FRAMEWORKS,
                CheckResult.UNKNOWN,
                context.getString(R.string.security_hook_unknown)
            )
            else -> SecurityCheck(
                SecurityCheckId.HOOK_FRAMEWORKS,
                CheckResult.PASS,
                context.getString(R.string.security_hook_pass)
            )
        }
    }

    private fun signatureCheck(context: Context): SecurityCheck {
        val baseline = SignatureBaseline.baseline(context)
        val current = SignatureBaseline.currentFingerprint(context)
        return when {
            current == null -> SecurityCheck(
                SecurityCheckId.APK_SIGNATURE,
                CheckResult.UNKNOWN,
                context.getString(R.string.security_signature_unknown)
            )
            baseline == null -> SecurityCheck(
                SecurityCheckId.APK_SIGNATURE,
                CheckResult.PASS,
                context.getString(R.string.security_signature_pass_first, current.take(16))
            )
            baseline == current -> SecurityCheck(
                SecurityCheckId.APK_SIGNATURE,
                CheckResult.PASS,
                context.getString(R.string.security_signature_pass_match)
            )
            else -> SecurityCheck(
                SecurityCheckId.APK_SIGNATURE,
                CheckResult.FAIL,
                context.getString(R.string.security_signature_fail, baseline.take(16), current.take(16))
            )
        }
    }

    private fun systemIntegrityCheck(context: Context): SecurityCheck {
        val debugBuild = Build.FINGERPRINT?.contains("debug", ignoreCase = true) == true
        return if (debugBuild) {
            SecurityCheck(
                SecurityCheckId.SYSTEM_INTEGRITY,
                CheckResult.WARN,
                context.getString(R.string.security_system_warn)
            )
        } else {
            SecurityCheck(
                SecurityCheckId.SYSTEM_INTEGRITY,
                CheckResult.UNKNOWN,
                context.getString(R.string.security_system_unknown)
            )
        }
    }

    private fun aggregate(checks: List<SecurityCheck>): RiskLevel {
        if (checks.any { it.result == CheckResult.FAIL && it.id == SecurityCheckId.APK_SIGNATURE }) {
            return RiskLevel.CRITICAL
        }
        val failCount = checks.count { it.result == CheckResult.FAIL }
        val warnCount = checks.count { it.result == CheckResult.WARN }
        return when {
            failCount >= 1 -> RiskLevel.HIGH
            warnCount >= 2 -> RiskLevel.MEDIUM
            warnCount == 1 -> RiskLevel.MEDIUM
            checks.all { it.result == CheckResult.PASS } -> RiskLevel.LOW
            else -> RiskLevel.LOW
        }
    }

    private fun readTracerPid(): Int? = runCatching {
        File("/proc/self/status").useLines { lines ->
            lines.firstOrNull { it.startsWith("TracerPid:") }
                ?.substringAfter(':')?.trim()?.toIntOrNull()
        }
    }.getOrNull()
}
