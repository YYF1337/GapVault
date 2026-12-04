# AGENTS.md

本文件面向在本仓库工作的编码代理与开发者。所有实现、文档、提交均以本文件与 `docs/requirements.md` 为准。

## 1. 项目标识

| 项 | 值 |
|---|---|
| 名称 | GapVault |
| 类型 | Android 冷钱包 |
| 仓库路径 | `E:\Dev\GapVault` |
| 包名 | `org.gapvault` |
| 应用 ID | `org.gapvault.cold` |
| 许可证 | Apache-2.0 |
| 当前阶段 | 多链冷钱包可用；BTC 多签与单签、EVM、TRON、Solana、Cosmos、XRP、TON、LTC、DOGE、BCH、ZEC、Monero 已完成签名与广播 |

不要改名为 `ColdVault`。该名称与现有自托管钱包产品冲突。

## 2. 不可违反的约束

1. 冷端 APK 不得声明 `android.permission.INTERNET`。
2. 冷端不得执行链上查询、价格查询、收益计算。
3. 冷端不得实现质押、治理等业务逻辑，只做解析、核对、签名。
4. 不得在冷端引入网络库、分析 SDK、广告 SDK、推送 SDK。
5. 不得把私钥、助记词、种子写入 `String`、日志、剪贴板或文件明文。
6. 不得复制 GPL-3.0 代码。GPL 项目仅作设计参考。
7. 不得在交易结构未通过完整性校验、无法确认签名账户或请求未经验证时允许签名；未知操作须完整展示原始数据并经显式风险确认。
8. 不得修改 `app-cold:verifyNoInternetPermission` 使其失效。
9. 文档使用正式书面语，简洁明了，不附多余解释。

## 3. 当前状态

已实现：

- BTC 描述符多签：`wsh(sortedmulti)`、`sh(wsh(sortedmulti))`、`sh(sortedmulti)`。
- BTC 单签：BIP44/49/84/86 派生、冷端创建与 PSBT 签名、观察端导入单签描述符、构造与广播。
- UTXO 原生转账：Litecoin（P2PKH/P2WPKH）、Dogecoin（P2PKH）、Bitcoin Cash（P2PKH + forkid）、Zcash（透明 t1，v5 + ZIP-244）；观察端查询 UTXO、构造与广播。
- PSBT 签名、合并、finalize、提取原始交易。
- 冷端交易字段级核对：输入、输出、找零、金额、手续费、费率估算；异常项红字提示并需 10 秒确认，交易仍须完整解码。
- 长字段输入框内置扫码按钮，扫描结果替换或追加到字段；名称、阈值等短字段不显示扫码。
- 冷端签名记录：加密保存最近 200 条签名摘要，可在“记录”页查看；记录按 `networkKey` 隔离并包含钱包、地址、类型、收款地址与状态。
- BC-UR v2 `crypto-psbt` 单帧与喷泉码动画二维码。
- Android 冷端：扫码、核对、确认签名、二维码展示。
- 多套助记词：生成 12/24 词、导入、命名、删除；助记词以字节驻留并加密保存。
- 种子创建时可选普通 BIP-39 备份或 SLIP-39 分片备份；分片份数 2–16、阈值 2–份数可自定义；SLIP-39 支持 group/member 阈值，官方向量 45 条验证。导入接受不少于阈值的分片；分片不编码成员总数，总份数可在导入时填写，未填写记为未知。
- BIP-39 英文熵与助记词互转，作为 SLIP-39 主秘密来源；24 条 Trezor 官方向量验证。
- 签名验证方式可在设置中勾选自定义密码与生物识别/设备密码，修改需口令复核；全部勾选方式通过后才解密私钥。
- 只读数据框（地址、公钥、描述符、交易 ID）提供二维码展示；链切换使用 trustwallet/assets 图标；内容最大宽度 760dp，横竖屏与平板适配。
- 显示助记词、SLIP-39 分片与含公钥的描述符二维码前，弹出隐私确认警告。
- 钱包创建时选定地址类型与 BIP48 派生路径，界面仅提供主网；地址页按“助记词 → 链 → 地址”分组，每个地址独立按钮显示二维码；地址可单独命名，标签加密保存在保险库。
- 冷端保险库：随机 DEK、AES-256-GCM、Keystore 包装、Argon2id 口令包装。
- 三重认证：生物识别、设备密码（Android 11 及以上）、自定义密码；敏感操作二次认证。
- 敏感操作双因素：导出助记词/私钥、显示备份、删除钱包/种子/私钥/地址、销毁保险库要求自定义密码 + 生物识别/设备密码；授权令牌绑定操作、一次性、短时效，并在业务层校验。
- 扫码按 BIP32 指纹自动匹配钱包，缺失时按输入脚本回退。
- 多签钱包创建向导：网络、脚本类型、阈值、本机种子、其他共同签名方公钥。
- 锁定、进入后台与进程结束时清零种子字节与 DEK。
- 冷端 APK 无 `INTERNET` 权限，权限为 `CAMERA`、`USE_BIOMETRIC`、`USE_FINGERPRINT`。
- 按链分页：链页含概览、地址、签名、记录四个功能页；BTC 已接入，其余链按钮置灰标注“未接入”。
- 冷端无操作自动锁定秒数可配置，切换后台立即锁定。
- 冷端可多选钱包导出公钥二维码；观察端扫码导入，只需填写名称。
- WalletConnect Project ID 可在观察端设置页填写并持久化，无需重新构建；保存后重启应用生效。dApp 扫码支持 WalletConnect、GVD1 与 UR 文本，并可粘贴输入。
- 观察端注册 `wc:`、`tc:`、`tonconnect:` 深链，浏览器与外部应用可直接拉起；TON Connect 2.0 实现 `tc://` 与钱包通用链接解析、manifest 展示、X25519 + NaCl box 会话、ConnectEvent、bridge 请求队列与冷端签名回传。
- 观察端支持手动添加观察地址：使用与冷端一致的 40 网络目录并显示链图标，覆盖全部已接入链；BTC 地址建立只读钱包并可构造 PSBT（`non_witness_utxo`，冷端按输入脚本匹配签名），其余链写入链账户并可构造交易。
- 自研观察端：持久化只读钱包、Esplora 同步、构造 PSBT、合并签名、广播。
- 观察端按需派生单个收款地址，可手动切换下一个地址。
- dApp 请求层：WalletConnect v2、TON Connect、TronLink、Keeper 解析；EVM 交易、Personal Sign、EIP-712 展示；ERC-20/721/1155 调用解码与高危调用拦截。
- 观察端 dApp 页：单一扫码按钮统一识别 WalletConnect、TON Connect、GVD1、GVT1 与 GVS1；签名信息与风险展示、`GVD1` 转发冷端二维码、`GVS1` 取回签名、20 条本地队列。
- EVM 冷端签名：BIP32/BIP39、EIP-155、EIP-1559、Personal Sign、EIP-712。
- 冷端底部导航为“钱包 / 签名 / 设置”，dApp 页已删除；签名页是唯一签名入口，统一识别 PSBT 与链上请求。
- 签名页按请求中的签名账户自动匹配钱包与派生地址，不提供手动选择；无匹配或多匹配时禁止签名。
- 钱包中心按“网络 → 钱包 → 地址”三级管理；钱包与地址均可编辑名称、备注并加密持久化。
- 网络目录：40 个热门网络，EVM 兼容网络按 chainId 区分；网络列表支持长按拖动排序、顺序持久化与恢复默认。
- 助记词级网络显示/隐藏：隐藏仅影响钱包中心展示，不影响派生、导出与签名。
- 冷端全局消息统一为 AlertDialog。
- 助记词钱包可在当前网络继续派生地址，索引单独持久化且删除后不复用；私钥钱包仅展示唯一地址。
- 钱包详情页支持导出助记词或私钥、编辑信息与二次确认删除。
- 未知交易使用独立风险页展示原始交易数据，支持展开与复制；必须勾选风险确认后才能继续签名。
- TRON 请求解析与展示；`raw_data_hex` 未完整解码前禁止签名。
- 冷端地址页只展示单个收款地址，按需换新；找零地址仅在交易核对时标注。
- 多链账户：EVM、TRON、Cosmos、XRP、Solana、TON、NEAR、Sui、Aptos、Filecoin、CKB、Litecoin、Dogecoin、Bitcoin Cash（CashAddr）、Zcash（透明 t1）、Stellar 种子派生；Cardano、Substrate 仅私钥导入；Monero 仅接受官方 25 词助记词，其他格式与词数一律拒绝；详情页可导出官方 25 词备份（官方钱包可直接恢复）。BIP-39 不做 Monero 直派生：该地址与官方钱包不互通，属恢复陷阱。
- 钱包中心：助记词与导入私钥独立管理，按链派生新地址并加密保存名称、备注、索引与创建时间；元数据随保险库 v10 载荷持久化。
- 链适配器层：`ChainAdapter` 接口 + `ChainRegistry` 为扩展点，当前内置 LTC、DOGE、BCH、ZEC、XLM；冷端主派生路径仍为 `ChainAccountDeriver`，新链接入需同步两处。
- 私钥导入：hex、WIF、Base58、Solana 64 字节与 JSON 数组；加密保存、锁定清零、导出仅含地址。
- `GVW1` 支持钱包链账户列表与独立导入账户行，兼容旧格式。
- EVM 完整钱包：余额、nonce、EIP-1559、原生与 ERC-20/721/1155 转账、冷端签名、广播、本地记录。
- TRON：TronGrid 构造 TRX/TRC-20，冷端校验 `raw_data_hex` 与 `txID` 后签名，观察端广播；质押/解押、提取到期解押、取消解押、资源代理、投票、领取投票奖励；按 txID 读取链上交易，`getsignweight` 权重判定，多签签名合并与 `GVT1` 二维码传递；拉取当前地址待打包交易；投票按官方公式计算 APY 并列出前十超级代表（TronScan 名称，失败回退 url 域名）；代理金额按 TRX 输入，回收按链上代理记录一键发起。
- TronLink 实时会话：WalletConnect v2 `tron:0x2b6653dc` 命名空间，支持 `tron_signTransaction`（兼容 v1/v2 参数形态）与 `tron_signMessage`（TIP-191）；冷端按 TRON 账户匹配后签名，观察端合并签名或广播并回传。
- Monero：官方 wallet2（Monerujo Android 分支 v0.18.3.4）离线签名。冷端按 `GVM1` 请求中的地址匹配 XMR 私钥，展示输入、环大小、手续费、收款与找零，签名后输出 `GVM2` 原始交易；观察端用 wallet2 观察钱包从 monerod 同步、构造未签名 RingCT 交易集并广播。原生库由 GitHub Actions 构建，产物不入库。
- Solana、Cosmos、XRP：冷端离线解码并签署原生转账，观察端查询余额、构造请求、广播。
- TON：V4R2 地址、StateInit、Cell/BOC 编解码与外部消息签名；首次转账附带 StateInit；Jetton 与 TEP-62 NFT 转移。
- 观察端链切换、链账户页、EVM JSON-RPC 与 TronGrid 配置；应用名 `GapVault View`。
- JVM 测试覆盖核心、UR、钱包导出、多链派生、私钥格式、TRON 原始交易、观察端配置、dApp 解码与 EVM 签名向量。
- 冷端多链特殊功能解码与签名：TRON 10 类合约（转账、合约调用、Stake 2.0 质押/解质/提取/取消、资源代理与回收、SR 投票、权限变更仅展示不可签）、Cosmos 7 类消息（转账、委托/解绑/转委托、领取奖励、治理投票/押金、IBC 跨链）、Solana（System 转账、SPL Token transfer/transferChecked、ATA 幂等创建、Stake 委托/停用/提取、Versioned v0 且拒绝地址查找表）、XRP（Payment、TrustSet、NFTokenAcceptOffer、Escrow 创建/执行/取消）、TON Jetton 与 NFT 转移、EVM 13 类调用（含 Permit2、治理委托/投票、Safe 多签、ERC-4337、ETH2 存款）。
- 观察端余额 USDT 换算：CoinGecko 价格缓存（5 分钟），BTC 与各链余额显示折算值。
- 冷端钱包页顶端网络选择与钱包 chips 与观察端布局一致；多签与单签创建入口仅 BTC 网络显示。
- 观察端手动添加地址的多签入口仅 BTC 网络显示。
- 发布工程：release 变体启用 R8 与资源收缩、独立签名密钥（本地不入库）、INTERNET 权限校验覆盖 debug 与 release、CI 增加 lint/release 构建/wrapper 校验。
- 观察端链操作增强：Cosmos 验证人 / 治理提案 / 委托列表链上查询下拉；TON Jetton 持仓列表与 NFT 自动拉取卡片；EVM 代币自动发现（最近 2000 块 Transfer 日志 + symbol/decimals 补查）；代币级 USDT 换算与链余额刷新按钮；各链节点预设备选；网络异常带排查建议；高级操作面板默认收起。
- Solana：ATA 地址离线派生（PDA，on-curve 校验）与目标 ATA 不存在时自动前置幂等创建指令（双指令交易，冷端按白名单核对）。
- 工程：lint 关闭不可靠的未使用资源/单复数检查，双端补充数据提取规则（禁云备份与设备迁移）。

未实现：

- NEAR、Sui、Aptos 的转账构造与冷端签名。
- Filecoin、CKB、Cardano、Substrate、Hedera 的余额查询与转账。
- Monero 多签与硬件钱包；观察钱包全量同步耗时较长。
- 可复现构建。

## 4. 目录结构

```
GapVault/
├── AGENTS.md                  本文件
├── README.md                  项目说明与集成来源
├── LICENSE                    Apache-2.0
├── THIRD_PARTY.md             第三方组件与许可证
├── settings.gradle.kts
├── build.gradle.kts
├── gradle.properties
├── gradlew / gradlew.bat
├── gradle/wrapper/
├── shared/
│   ├── core/                  纯 Kotlin：多签、PSBT、UR、种子派生、钱包导出
│   │   └── src/
│   │       ├── main/kotlin/org/gapvault/core/
│   │       │   ├── btc/       BtcNetwork, DescriptorChecksum, MultisigDescriptor,
│   │       │   │              BtcMultisigWallet, PsbtDecoder, PsbtReview(…)
│   │       │   ├── chain/     Chain, ChainAccount, ChainAccountDeriver, PrivateKeyFormats,
│   │       │   │              Base58, Bech32, Slip10, Hashes, ChainAddresses
│   │       │   ├── tron/      TronRawTransaction
│   │       │   ├── solana/    SolanaTransaction（legacy Message、System 转账、Ed25519）
│   │       │   ├── cosmos/    CosmosTransaction（protobuf、MsgSend、TxRaw）
│   │       │   ├── xrp/       XrpTransaction（Payment 序列化与签名）
│   │       │   ├── ton/       TonCell（Cell/BOC）、TonWallet（V4R2）、
│   │       │   │              connect/（TonConnectLink, NaclBox）
│   │       │   ├── dapp/      DappRequest, DappDecoder, DappSignPayload, DappEnvelope
│   │       │   ├── ur/        PsbtUr, TextUr, SignQr（统一签名二维码解码）
│   │       │   ├── evm/       Keccak, Rlp, Bip32, Eip712, EvmKey, Secp256k1
│   │       │   ├── backup/    bip39/, slip39/
│   │       │   ├── ur/        PsbtUr.kt, TextUr.kt
│   │       │   ├── util/      Base64Codec.kt
│   │       │   ├── vault/     BtcDerivation, SeedMaterial, WalletMatcher, WalletProfile
│   │       │   └── watch/     WatchExport.kt
│   │       └── test/kotlin/org/gapvault/core/
│   │           ├── btc/, ur/, vault/, watch/, backup/
│   └── ui/                    共享 Compose 设计系统与二维码组件
│       └── src/main/kotlin/org/gapvault/shared/ui/
│           ├── Theme.kt
│           ├── DesignSystem.kt
│           └── QrKit.kt
├── app-cold/                  Android 冷端
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── kotlin/org/gapvault/cold/
│       │   ├── MainActivity.kt
│       │   ├── ColdViewModel.kt
│       │   ├── auth/AuthController.kt
│       │   ├── ui/            WalletHub, Sign, SeedDetail, Records, Settings, AuthGate, AppSettings
│       │   └── vault/         VaultCrypto, VaultStore, VaultSession
│       └── res/values/themes.xml, res/drawable/ic_launcher.xml
├── native/monero/            Monero wallet2 构建脚本、JNI 桥与产物目录（产物不入库）
├── app-view/                 Android 观察端 GapVault View
│   └── src/main/kotlin/org/gapvault/view/
│       ├── MainActivity.kt
│       ├── WatchViewModel.kt
│       ├── ui/                WatchScreens.kt, DappScreen.kt, PsbtScanDialog.kt
│       ├── dapp/              WalletConnectManager.kt, TonConnectManager.kt, EvmRpc.kt, TronRpc.kt,
│       │                      SolanaRpc.kt, CosmosRpc.kt, XrpRpc.kt, TonRpc.kt, RpcHttp.kt
│       └── watch/             WatchStore.kt, WatchWallet.kt
├── docs/
│   ├── requirements.md        需求基线
│   ├── progress.md            开发状态、节点配置
│   ├── security-review.md     安全设计与威胁模型
│   ├── multisig.md            BTC 多签与 PSBT 实现
│   ├── chain-adapters.md      全链适配器能力清单
│   ├── chain-icons.md         链图标规范
│   ├── chain-priorities.md    链优先级
│   ├── dapp-interop-2026-12-04.md  dApp 联调记录
│   └── ux-backlog.md          UI 待办
└── .github/workflows/build.yml
```

## 5. 技术栈

| 组件 | 版本 / 说明 |
|---|---|
| Kotlin | 2.4.21 |
| Gradle | 9.9.3，使用 Wrapper |
| Android Gradle Plugin | 9.5.3，内置 Kotlin |
| JDK | 17 |
| compileSdk / targetSdk | 34 |
| minSdk | 24，由 `bdk-android` 决定 |
| UI | Jetpack Compose，Material3 |
| 扫码 | CameraX 1.4.0 + ML Kit Barcode Scanning 17.3.0 |
| 二维码生成 | ZXing core 3.5.3 |
| Bitcoin 引擎 | BDK 1.2.0（`bdk-jvm` / `bdk-android`） |
| UR 传输 | bcur-kotlin 1.0.5（`bcur-kotlin-jvm` / `bcur-kotlin-android`） |
| JSON 解析 | Gson 2.11.0，Apache-2.0 |
| EVM 密码学 | BouncyCastle bcprov-jdk18on 1.78.1，MIT 风格 |
| 认证 | AndroidX Biometric 1.1.0，Fragment 1.8.5 |
| 口令派生 | Argon2Kt 1.6.0（Argon2id，arm64-v8a / armeabi-v7a / x86_64） |
| Monero 钱包 | 官方 wallet2 0.18.3.4（Monerujo Android 分支，BSD-3-Clause） |
| Monero 原生构建 | NDK r17c、CMake 3.14.6、Boost 1.70、OpenSSL 3.0.5、libsodium 1.0.18、libunbound 1.16.1、expat 2.4.8、libzmq 4.3.2、libiconv 1.16 |

## 6. 构建与测试

环境：

- `JAVA_HOME=F:/Android/jdks/jbr-17.0.14`
- Android SDK：`F:/Android/Sdk`
- `local.properties` 中 `sdk.dir=F:\Android\Sdk`，该文件不提交。

命令：

```bash
./gradlew :shared:core:test
./gradlew :app-cold:assembleDebug :app-cold:verifyNoInternetPermission
./gradlew :app-view:assembleDebug :app-view:testDebugUnitTest
```

产物：

```
app-cold/build/outputs/apk/debug/app-cold-debug.apk
app-view/build/outputs/apk/debug/app-view-debug.apk
```

CI：`.github/workflows/build.yml`，执行共享核心测试、观察端测试与构建、冷端构建、权限校验。

Monero 原生库由独立工作流构建（Linux，约 15 分钟）：

```bash
gh workflow run monero-native.yml --ref <branch>
```

产物包含 `libgapvault_monero.so` 与 `libc++_shared.so`，位于 `native/monero/out/<abi>/`；该目录已加入 `.gitignore`。
`build.yml` 会自动下载最近一次成功产物；缺少产物时两端仍可编译，Monero 入口显示原生库不可用。

## 7. 架构与数据流

```
观察端（联网）
  1. 导入描述符，建立只读钱包
  2. 构造交易，生成未签名 PSBT 二维码
        │  crypto-psbt
        ▼
冷端（离线）
  3. 扫码，UR 解码
  4. 解析 PSBT，核对输入、输出、找零、金额、手续费
  5. 使用本机私钥注入部分签名
  6. 展示签名 PSBT 二维码
        │  crypto-psbt
        ▼
观察端
  7. 合并签名，finalize，广播
```

核心对象：

| 对象 | 职责 |
|---|---|
| `MultisigDescriptor` | 生成收款与找零描述符，附加 BIP-380 校验和 |
| `BtcMultisigWallet` | 封装 BDK 钱包，派生地址、核对、签名、合并、finalize、提取交易 |
| `PsbtDecoder` | 解析 PSBT v0 二进制，提取未签名交易与输入前序输出 |
| `PsbtReviewBuilder` | 计算输入、输出、找零、金额、手续费与风险项 |
| `PsbtUr` | base64 PSBT 与 BC-UR 二维码帧互转 |
| `PsbtUrDecoder` | 逐帧接收，完成后返回 base64 PSBT |
| `TextUr` / `TextUrDecoder` | 通用文本 BC-UR 多帧传输，用于钱包导出 |
| `WatchExport` | 冷端多钱包公钥、链账户与独立账户导出载荷编解码 |
| `ChainAccountDeriver` | 助记词与导入私钥的多链地址派生 |
| `PrivateKeyFormats` | hex、WIF、Base58、Solana 64 字节与 JSON 数组解析 |
| `TronRawTransaction` | TRON `raw_data_hex` 最小 protobuf 解码与展示一致性校验 |
| `SolanaTransaction` | legacy Message 构造、严格核对、Ed25519 签名 |
| `CosmosTransaction` | TxBody/AuthInfo/TxRaw protobuf 编解码与签名 |
| `XrpTransaction` | Payment 规范序列化、SHA-512Half 与 DER 签名 |
| `TonCell` / `TonWalletV4R2` | Cell/BOC 编解码、V4R2 StateInit、地址与外部消息签名 |
| `SeedMaterial` | 助记词生成、导入、BIP48 派生、指纹与零化 |
| `WalletProfile` | 多签钱包配置：网络、脚本、阈值、公钥、本机种子 |
| `WalletMatcher` | 按 PSBT 指纹匹配钱包，缺失时按输入脚本回退 |

## 8. 安全模型

冷端与观察端的数据通道只有摄像头扫码与屏幕二维码。

代码要求：

- manifest 不声明 `INTERNET`，并移除依赖库带入的网络权限。
- 构建期任务扫描合并清单，发现 `INTERNET` 即失败。
- 交易必须在冷端解析后展示；未知操作进入独立风险页并需显式确认，格式无效或账户不唯一时拒绝。
- 私钥仅以字节数组存在；签名完成后显式覆盖清零。
- 种子以 UTF-8 字节驻留，锁定时清零；写入文件前使用 AES-256-GCM 加密。
- DEK 由 Android Keystore 密钥与 Argon2id 口令密钥分别包装，锁定时擦除。
- 禁止截图、录屏、剪贴板复制敏感数据；Activity 启用 `FLAG_SECURE`。
- 日志不得输出密钥、种子、签名原文。

## 9. 需求摘要

完整需求见 `docs/requirements.md`。

功能：

- 冷端保管私钥，观察端构造交易并广播。
- BTC 系原生多签，支持三种脚本类型。
- 多链按适配器扩展。
- 多套助记词，扫码自动匹配。
- 观察端双轨：复用主流钱包与自研 App。
- 链特有功能纳入适配器。
- EVM 不做多签。

安全：

- 三重认证：生物识别、设备密码、自定义密码。
- Keystore + AES-256-GCM；自定义密码 Argon2id。
- 私钥内存零化。
- 防盲签、地址核验、高危调用拒绝。

兼容：

- minSdk 24。
- 无指纹设备可用设备密码或自定义密码。
- BTC 系币种参数化。
- arm64-v8a 与 armeabi-v7a。

交付：

- 整合开源项目，不重写底层密码学。
- README 列明借鉴项目与部分。
- 简短功能性注释。
- Apache-2.0，不复制 GPL。
- 业余开发节奏。

## 10. 链范围

| 优先级 | 链 |
|---|---|
| P0 | BTC 系 |
| P0 | EVM 与 Layer2 |
| P1 | TRON、Cosmos、Solana |
| P2 | Cardano、Sui、Aptos、XRP |
| P3 | TON、CKB、Filecoin、NEAR、Monero |

链适配器规则：

- 冷端只解码、核对、签名，不查询链上状态。
- 观察端提供全部业务参数。
- 无法完整解码的调用拒绝。
- 多签、质押、治理需展示完整参数与风险。
- 权限变更、无限授权、陌生合约列为高危。
- 每条链需要独立测试向量。

详细能力见 `docs/chain-adapters.md`。

## 11. 代码规范

- Kotlin 官方风格。
- 注释只写功能性说明，不写教学式解释。
- 新增链适配器放入 `shared/core/src/main/kotlin/org/gapvault/core/<chain>/`。
- 平台相关依赖使用 `compileOnly`，由 `app-cold` 提供具体制品。
- 新增第三方依赖前，先确认许可证与体积。
- 不得在 `core` 中引入 Android API。
- 不得在 `app-cold` 中绕过 `core` 直接实现密码学。
- 所有新功能必须附带测试。
- 提交前必须通过 `:core:test` 与 `:app-cold:verifyNoInternetPermission`。

## 12. 文档规范

- 使用中文正式书面语。
- 结论先行，条目化，避免冗长解释。
- 需求变更先更新 `docs/requirements.md`，再改实现。
- 架构或链能力变更同步 `docs/multisig.md`、`docs/chain-adapters.md`。
- 新增开源借鉴项同步 `README.md` 与 `THIRD_PARTY.md`。

## 13. 开源整合与许可

运行依赖：

- BDK：Apache-2.0 OR MIT。
- bcur-kotlin：MIT。
- Compose、CameraX、ZXing：Apache-2.0。
- ML Kit：Google ML Kit 条款。
- JNA：Apache-2.0 OR LGPL-2.1。

设计参考：

- Keystone UR Registry、OneKey Air-Gap 文档。
- Sparrow、BlueWallet、Nunchuk、Electrum。
- AirVault、MetroVault、Polkadot Vault。
- Bitcoin Core BIP-380 算法。

许可隔离：

- 不复制 GPL-3.0 代码。
- 本项目新增代码以 Apache-2.0 发布。
- 依赖许可证以各自仓库为准。

## 14. 已知限制

- `bdk-android` 要求 minSdk 24。
- ML Kit 会向合并清单注入网络权限，已在 manifest 中移除。
- 冷端钱包使用内存 SQLite 连接，钱包对象按需创建并关闭。
- 观察端已自研，仍可通过 Esplora 兼容现有节点。
- BDK 的助记词与私钥表达式接口要求瞬时字符串，无法保证字符串可清零；字节缓冲区与 DEK 会显式清零。
- Keystore 密钥未绑定生物识别或设备凭据，解锁认证为应用层闸门。
- 官方 wallet2 静态库包含 HTTP 客户端代码；冷端不初始化任何连接，APK 仍无 `INTERNET` 权限，权限校验保持不变。
- Monero 观察钱包依赖 monerod 同步，首次同步耗时由恢复高度决定；wallet2 临时密钥文件使用随机口令加密并在关闭时删除。

## 15. 后续顺序

1. NEAR、Sui、Aptos 的转账构造与冷端签名。
2. Filecoin、CKB、Cardano、Substrate 的余额查询与转账。
3. Monero 原生交易签名。
4. 可复现构建。

## 16. 代理操作清单

修改前：

1. 阅读 `docs/requirements.md` 与相关实现文档。
2. 确认改动是否触碰第 2 节约束。
3. 确认依赖许可证。

修改后：

1. 运行 `./gradlew :shared:core:test`。
2. 运行 `./gradlew :app-cold:assembleDebug :app-cold:verifyNoInternetPermission`。
3. 检查 APK 权限是否仅 `CAMERA`、`USE_BIOMETRIC`、`USE_FINGERPRINT`。
4. 更新需求状态与相关文档。
5. 提交信息使用英文祈使句，说明变更目的。

APK 权限检查：

```bash
"F:/Android/Sdk/build-tools/34.0.0/aapt.exe" dump permissions \
  app-cold/build/outputs/apk/debug/app-cold-debug.apk
```

期望输出仅包含：

```
android.permission.CAMERA
android.permission.USE_BIOMETRIC
android.permission.USE_FINGERPRINT
org.gapvault.cold.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION
```
