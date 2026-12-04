# 链图标规范

链图标统一存放在 `shared/ui/src/main/res/drawable-nodpi/`，由 `shared/ui` 的 `chainIconRes` 与 `networkIconRes` 统一映射，冷端与观察端直接复用。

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
`Chain.HBAR` 目前走这条兜底路径；拿到官方素材后按上表补 `ic_chain_hbar.png` 并加入
`shared/ui` 的 `chainIconRes` 映射即可。

## EVM 网络

`Chain` 把 EVM 视作单链，但网络列表里的每条 EVM 网络有独立徽标：
`shared/ui/src/main/res/drawable-nodpi/ic_net_<chainId>.png`（如 `ic_net_56.png` 为 BNB Smart Chain），
由 `shared/ui` 的 `networkIconRes(network)` 按 `evmChainId` 查表，未配置时回落到
`ic_chain_evm`。新增 EVM 网络时补一张 PNG、一条映射，并在 `ChainIcon.kt` 的
`evmNetworkBrandColor` 里加上它的边缘主色。

素材来源：`trustwallet/assets`（MIT），Ink 与 X Layer 取自 DefiLlama icons；
商标归各自项目所有，仅用于识别。

## 网络选择器

观察端与冷端使用同一个 `NetworkCatalog`，选择器的按钮与下拉项布局一致：
圆形网络图标 + `Name (SYMBOL)`，右侧 `▾`。EVM 在选择器里按网络拆开；
每个网络通过 `NetworkDescriptor.rpcUrl` 查询余额、广播交易并构造
`eip155:<chainId>` 请求。设置里的 EVM JSON-RPC 是可选的全网覆盖，留空即按网络取默认值。
