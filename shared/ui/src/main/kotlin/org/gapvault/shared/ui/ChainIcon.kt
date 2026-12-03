package org.gapvault.shared.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.gapvault.core.chain.Chain

/**
 * 链图标在界面上的统一形态：正圆、等径、贴边。
 *
 * 图标资源本身已规范化为「圆形徽标 + 圆形外透明」，这里再裁一次圆形是为了
 * 兜住资源替换或缩放带来的锯齿；缺少图标资源时用代币代号兜底，不出现空白方块。
 */
@Composable
fun ChainIcon(
    chain: Chain,
    iconRes: Int?,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp
) {
    val ring = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(chainBrandColor(chain))
            .border(1.dp, ring, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (iconRes != null && iconRes != 0) {
            Image(
                painter = painterResource(iconRes),
                contentDescription = chain.displayName,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            // 缺图标时用两位代号兜底：20dp 的圆里放得下四个字母会挤成一团。
            val brand = chainBrandColor(chain)
            Text(
                text = chain.symbol.take(2),
                color = if (brand.luminance() > 0.6f) Color.Black else Color.White,
                fontSize = (size.value * 0.40f).sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.sp,
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxSize().wrapContentSize(Alignment.Center)
            )
        }
    }
}

/**
 * 图标底色：取各链徽标的边缘主色，避免圆形裁剪时出现彩色描边。
 *
 * 取值与 `res/drawable-nodpi/ic_chain_*.png` 的圆盘颜色一一对应；新增链时
 * 同步补一行，缺省用中性灰。
 */
fun chainBrandColor(chain: Chain): Color = when (chain) {
    Chain.BTC -> Color(0xFFF89E32)
    Chain.LTC -> Color(0xFF385D9A)
    Chain.DOGE -> Color(0xFFB89E3C)
    Chain.BCH -> Color(0xFF4CCA47)
    Chain.ZEC -> Color(0xFFECB449)
    Chain.EVM -> Color(0xFFF2F4F7)
    Chain.TRON -> Color(0xFFE11222)
    Chain.COSMOS -> Color(0xFF2E3148)
    Chain.XRP -> Color(0xFF23292F)
    Chain.FILECOIN -> Color(0xFF0090FF)
    Chain.CKB -> Color(0xFF3ECC98)
    Chain.XLM -> Color(0xFFFFFFFF)
    Chain.SOLANA -> Color(0xFF000000)
    Chain.TON -> Color(0xFF30A1F5)
    Chain.NEAR -> Color(0xFF24272A)
    Chain.SUI -> Color(0xFF4DA2FF)
    Chain.APTOS -> Color(0xFF000000)
    Chain.CARDANO -> Color(0xFFFFFFFF)
    Chain.SUBSTRATE -> Color(0xFFE6007A)
    Chain.XMR -> Color(0xFFD66724)
    Chain.HBAR -> Color(0xFF22262A)
}
