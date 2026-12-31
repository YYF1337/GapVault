[English](../README.md) | 简体中文

# GapVault

GapVault 是轻量 Android 冷钱包，旨在支持不同网络的生态，兼容各网络的独特功能，例如 TRON 多签与质押。私钥保存在离线设备，交易由联网设备构造和广播，两端通过二维码交换数据。

冷端不声明 `INTERNET` 权限，观察端不接触私钥。两端各为一个单 Activity 应用，不含账户体系、推送、统计与内置节点。

## 支持的链

| 网络 | 冷端签名 | 观察端 | 链特有操作 |
|---|---|---|---|
| Bitcoin | 多签 PSBT、单签 PSBT | Esplora 余额、UTXO、费率 | 描述符多签（P2WSH、P2SH-P2WSH、P2SH）、BIP44/49/84/86 单签、找零识别 |
| EVM（20 个网络） | EIP-155、EIP-1559、EIP-712、personal_sign | JSON-RPC 余额、nonce、代币 | ERC-20/721/1155、Permit2、治理委托与投票、Safe `execTransaction`、ERC-4337、信标链存款 |
| TRON | TRX、TRC-20、质押、资源代理、SR 投票、多签 | TronGrid 余额、待签交易、权重 | 质押与解押、到期提取、资源代理与回收、超级代表 APY、多签合并 |
| Solana | System 转账、SPL Token、Stake | RPC 余额 | ATA 离线派生与幂等创建、Stake 委托/停用/提取、Versioned v0 |
| Cosmos | MsgSend | REST 余额、验证人、提案、委托 | 委托、解绑、转委托、领取奖励、治理投票与押金、IBC 转账 |
| XRP | Payment、TrustSet、NFTokenAcceptOffer、Escrow | RPC 余额、手续费 | NFT 报价、托管创建/执行/取消 |
| TON | V4R2 外部消息、Jetton 转账、TEP-62 NFT 转移 | Toncenter 余额、Jetton 持仓、自动拉取 NFT 列表（含 Telegram 用户名与礼物） | StateInit、seqno、BOC 编解码、NFT 转移卡片 |
| Litecoin、Dogecoin、Bitcoin Cash、Zcash | UTXO 原生转账 | Esplora 余额、UTXO | BCH CashAddr、ZEC v5 与 ZIP-244、透明地址与统一地址解析 |
| Stellar、NEAR、Sui、Aptos、Filecoin、Hedera | 无 | 主网原生币余额 | 只读查询，Hedera 使用导入的账户 ID |
| CKB、Cardano、Substrate | 无 | 地址 | 地址派生与导入 |
| Monero | wallet2 离线签名 | monero-lws 余额与历史、wallet2 观察钱包同步及未签名交易构造 | 官方 25 词导入、25 词与 view key 导出、子地址派生、GVM1/GVM2 二维码交换与广播 |

EVM 网络：Ethereum、BNB Smart Chain、Polygon、Arbitrum One、Optimism、Base、Avalanche C-Chain、zkSync Era、Linea、Scroll、Blast、Mantle、opBNB、Cronos、Ethereum Classic、Monad、Plasma、Ink、X Layer、Hyperliquid。

从 0.1.0 升级后，使用 Filecoin 和 CKB 收款前请在冷端重新核对地址。冷端已改用标准 f1 和 RFC 0021 完整地址。旧观察记录如不含公钥，请从更新后的冷端重新导入。余额未同步表示节点尚未确认数值。自定义 EVM 节点必须与所选网络一致。

## 组成

| 模块 | 说明 |
|---|---|
| `app-cold` | 冷端。加密保险库、认证、钱包管理、交易核对与签名。权限仅 `CAMERA`、`USE_BIOMETRIC`、`USE_FINGERPRINT`。 |
| `app-view` | 观察端 `GapVault View`。只读钱包、节点查询、交易构造、签名合并、广播、WalletConnect v2 与 TON Connect。 |
| `shared/core` | 纯 Kotlin。描述符、PSBT、BC-UR、BIP39/SLIP39、多链派生与交易序列化。 |
| `shared/ui` | Compose 主题、设计组件、扫码与二维码。 |

## 快速开始

构建环境需要 JDK 17、Android SDK 35 和 Build Tools 36.0.0。

```bash
./gradlew :shared:core:test
./gradlew :app-cold:assembleDebug :app-cold:verifyNoInternetPermission
./gradlew :app-view:assembleDebug
```

产物：

```text
app-cold/build/outputs/apk/debug/app-cold-debug.apk
app-view/build/outputs/apk/debug/app-view-debug.apk
```

在 `local.properties` 写入 `sdk.dir`。首次在观察端设置 WalletConnect Project ID 后立即生效，切换项目时需重启应用。也可在 `local.properties` 或构建环境中配置 `WALLETCONNECT_PROJECT_ID`。升级到 WalletKit 后，已有会话可能需要重新配对。

本地构建可不包含 Monero wallet2。如需对应功能，请先在 Linux 上用 `bash native/monero/build.sh <abi>` 构建目标 ARM 设备的原生库，再打包 APK。详见[发布检查](CONTRIBUTING.md#github-releases)。

## 使用流程

```text
冷端：创建保险库 → 创建或导入助记词 → 导出公钥二维码
观察端：扫码导入 → 构造未签名 PSBT → 展示二维码
冷端：扫码 → 核对输入、输出、找零与手续费 → 认证 → 签名 → 展示签名二维码
观察端：扫码取回签名 → 合并 → finalize → 广播
```

dApp 请求使用 `GVD1`、`GVS1` 信封。冷端完整解码交易后展示字段；无法解码、方法未知或账户不唯一的请求拒绝签名。

## 安全设计

- 冷端 APK 不声明 `INTERNET` 权限。`verifyNoInternetPermission` 检查 debug 与 release 合并清单，发现联网或读取网络状态权限时构建失败。
- 保险库使用随机 256 位 DEK 与 AES-256-GCM。DEK 由 Android Keystore 密钥和 Argon2id 口令密钥分别包装。
- 助记词、私钥和 DEK 以字节数组驻留，锁定、切后台和进程退出时清零。
- 签名前完整解码 PSBT 或链上请求，核对收款地址、金额、找零与手续费。风险项需显式确认，未知请求进入独立风险页。
- Activity 启用 `FLAG_SECURE`。复制 60 秒后，若系统仍允许访问且剪贴板内容未被替换，应用会尝试清除本次复制的内容。
- 敏感操作需要自定义密码与生物识别或设备密码。没有可用第二因素时，需要显式确认风险。授权令牌绑定操作、一次性使用、有效期 2 分钟。

## 文档

| 文件 | 内容 |
|---|---|
| [SECURITY.md](SECURITY.md) | 漏洞报告 |
| [CHANGELOG.md](CHANGELOG.md) | 版本记录 |

## 开发

```bash
./gradlew :shared:core:test
./gradlew :app-cold:testDebugUnitTest
./gradlew :app-view:testDebugUnitTest
./gradlew :app-cold:lintDebug :app-view:lintDebug
```

CI 执行核心测试、两端单测、Android lint、debug 与 release 构建、权限校验和 Gradle Wrapper 校验，配置见 `.github/workflows/build.yml`。CI 还会编译两端设备测试。请在没有现存保险库的专用设备或模拟器上运行。

未配置密钥库的 Release 构建会生成未签名 APK。签名、发布、测试与提交约定见 [CONTRIBUTING.md](CONTRIBUTING.md)。

## 状态

版本 0.1.0。采用 Apache-2.0 许可证，见 [LICENSE](../LICENSE)。第三方组件见 [THIRD_PARTY.md](THIRD_PARTY.md)。缺陷通过 issue 反馈。

## 捐赠

| 网络 | 地址 |
|---|---|
| Bitcoin（Native SegWit） | `bc1qnfymjzxnac3c9d9rpam9gnfemtdr7k2nclcvuz` |
| Bitcoin（Taproot） | `bc1pwljhwsjuaqz3zkjdae6cx7dglwct3d7nqlq8acxsc490g6shffqqaeh3kf` |
| Ethereum | `0xd2519a2d9C4B01A9CD7e0931Dfba5ca7469110EA` |
| TRON | `TV9GfAgQkAJs38WMLkdpfeDPjSfAyzoeuU` |
| Solana | `4EGJwQ1XkwpQQifUFY5QYTYSx2ybDagpMNSXVcxfJ88c` |
| TON | `UQDm8wrXxPmO9u8GjUhM4on0BTQGZ43JM-eAj08s4W1jUk7I` |

请仅在对应网络转入资产。
