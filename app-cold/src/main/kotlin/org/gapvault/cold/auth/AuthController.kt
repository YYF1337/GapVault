package org.gapvault.cold.auth

import android.os.Build
import android.os.SystemClock
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import org.gapvault.cold.R

/**
 * 一次成功生物识别/设备凭据认证的短期凭证。
 *
 * 构造器私有，仅由 [AuthController] 在系统认证成功后签发；
 * 解锁保险库与敏感操作授权都必须携带该凭证。
 */
class BiometricProof private constructor(private val issuedAt: Long) {

    private var consumed = false

    fun isFresh(now: Long = SystemClock.elapsedRealtime()): Boolean =
        !consumed && now - issuedAt in 0..TTL_MILLIS

    fun consume(now: Long = SystemClock.elapsedRealtime()) {
        require(isFresh(now)) { "生物识别认证已过期" }
        consumed = true
    }

    companion object {
        private const val TTL_MILLIS = 30_000L

        internal fun verified(
            clock: () -> Long = { SystemClock.elapsedRealtime() }
        ): BiometricProof = BiometricProof(clock())
    }
}

/**
 * 生物识别与设备密码认证。
 *
 * Android 11 及以上同时允许生物识别与设备凭据；
 * 更低版本仅使用生物识别，设备密码由自定义密码承担。
 */
class AuthController(private val activity: FragmentActivity) {

    fun isAvailable(): Boolean =
        BiometricManager.from(activity).canAuthenticate(authenticators()) ==
            BiometricManager.BIOMETRIC_SUCCESS

    fun authenticate(
        title: String,
        subtitle: String,
        onSuccess: (BiometricProof) -> Unit,
        onFailure: (String) -> Unit
    ) {
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onSuccess(BiometricProof.verified())
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                onFailure(errString.toString())
            }
        }
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback)
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setConfirmationRequired(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            info.setAllowedAuthenticators(authenticators())
        } else {
            info.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
            info.setNegativeButtonText(activity.getString(R.string.sess_use_custom_password))
        }
        prompt.authenticate(info.build())
    }

    private fun authenticators(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        }
}
