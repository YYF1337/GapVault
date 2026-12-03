# 链图标规范

两端（`app-cold` / `app-watch`）的 `res/drawable-nodpi/ic_chain_*.png` 是同一套素材，必须逐字节一致。

## 素材要求

| 项 | 约定 |
|---|---|
| 尺寸 | 256×256，正方形 |
| 形状 | 画面内容为正圆徽标，四角透明（alpha = 0） |
| 边缘 | 圆盘贴边，不预留内边距；圆形裁剪时不能出现彩边或白边 |
| 底色 | 使用该链徽标的品牌色；`ChainIcon` 的 `chainBrandColor` 取同一颜色，避免圆形抗锯齿处露色 |
| 图形 | 徽标图形居中，占圆盘约 60%–70%；不使用横向字标 |

## 缺图标时

`ChainIcon` 在没有资源时画「品牌色圆盘 + 代币代号前两位」，不会出现空白或方图。
`Chain.HBAR` 目前走这条兜底路径；拿到官方素材后按上表补 `ic_chain_hbar.png` 并加入两端的
`chainIconRes` 映射即可。

## EVM 网络

`Chain` 把 EVM 视作单链，`NetworkCatalog` 里的各 EVM 网络（BNB、Polygon、Arbitrum、Base、
Avalanche、Hyperliquid…）共用链级图标。若要逐网络区分，需要各网络的官方素材，属设计资源补齐项。
