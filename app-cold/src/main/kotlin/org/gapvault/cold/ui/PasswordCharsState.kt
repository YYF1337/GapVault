package org.gapvault.cold.ui

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import org.gapvault.cold.R

/**
 * 口令输入状态。
 *
 * 以可清零字符数组驻留，替代 String 常驻状态；提交、失败与关闭时显式擦除。
 * 输入回调产生的中间 String 由 Compose 框架持有，无法抹除，属平台限制。
 */
internal class PasswordCharsState {
    // 必须是 Compose 可观察状态：明文不落 String，但变更要触发重组，
    // 否则输入框不刷新、确认匹配与按钮可用性都会停留在旧值。
    private var chars by mutableStateOf(CharArray(0))

    val length: Int
        get() = chars.size

    /** 输入框显示文本；瞬时转换，不驻留。 */
    fun text(): String = chars.concatToString()

    /** 同步输入内容，替换前擦除旧数组。 */
    fun update(text: String) {
        chars.fill('\u0000')
        chars = text.toCharArray()
    }
    /** 提交给业务层的副本；由调用方在用完后清零。 */
    fun copy(): CharArray = chars.copyOf()

    /** 与另一状态逐字符比较，用于口令确认。 */
    fun matches(other: PasswordCharsState): Boolean = chars.contentEquals(other.chars)

    /** 显式擦除。 */
    fun wipe() {
        chars.fill('\u0000')
        chars = CharArray(0)
    }
}

/** 创建随组合销毁的口令状态。 */
@Composable
internal fun rememberPasswordCharsState(): PasswordCharsState = remember { PasswordCharsState() }

/** 密码输入框；状态载体为 [PasswordCharsState]。 */
@Composable
internal fun PasswordCharsField(
    state: PasswordCharsState,
    label: String,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    visible: Boolean = false,
    onToggleVisibility: (() -> Unit)? = null,
    onTextChanged: () -> Unit = {}
) {
    val hint = supportingText
    val toggle = onToggleVisibility
    OutlinedTextField(
        value = state.text(),
        onValueChange = { text ->
            state.update(text)
            onTextChanged()
        },
        label = { Text(label) },
        supportingText = if (hint != null) {
            { Text(hint) }
        } else {
            null
        },
        visualTransformation = if (visible) {
            VisualTransformation.None
        } else {
            PasswordVisualTransformation()
        },
        trailingIcon = if (toggle != null) {
            {
                IconButton(onClick = toggle) {
                    Icon(
                        if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = stringResource(R.string.walletsc_toggle_visibility)
                    )
                }
            }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        singleLine = true,
        modifier = modifier
    )
}
