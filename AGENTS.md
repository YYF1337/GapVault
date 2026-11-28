# AGENTS.md

本文件面向在本仓库工作的编码代理与开发者。所有实现、文档、提交均以本文件与 `docs/requirements.md` 为准。

## 1. 项目标识

| 项 | 值 |
|---|---|
| 名称 | GapVault |
| 类型 | Android 气隙多签签名器 |
| 仓库路径 | `E:\Dev\GapVault` |
| 包名 | `org.gapvault` |
| 应用 ID | `org.gapvault.cold` |
| 许可证 | Apache-2.0 |
| 当前阶段 | BTC 原生多签可用；其余链与安全增强未实现 |

不要改名为 `ColdVault`。该名称与现有自托管钱包产品冲突。

## 2. 不可违反的约束

1. 冷端 APK 不得声明 `android.permission.INTERNET`。
2. 冷端不得执行链上查询、价格查询、收益计算。
3. 冷端不得实现质押、治理等业务逻辑，只做解析、核对、签名。
4. 不得在冷端引入网络库、分析 SDK、广告 SDK、推送 SDK。
5. 不得把私钥、助记词、种子写入 `String`、日志、剪贴板或文件明文。
6. 不得复制 GPL-3.0 代码。GPL 项目仅作设计参考。
7. 不得在未完整解码交易的情况下允许签名。
8. 不得修改 `app-cold:verifyNoInternetPermission` 使其失效。
9. 文档使用正式书面语，简洁明了，不附多余解释。
10. 未经审计，不得宣称可用于大额资金。

## 3. 当前状态

已实现：

- BTC 描述符多签：`wsh(sortedmulti)`、`sh(wsh(sortedmulti))`、`sh(sortedmulti)`。
- PSBT 签名、合并、finalize、提取原始交易。
- BC-UR v2 `crypto-psbt` 单帧与喷泉码动画二维码。
- Android 冷端：扫码、签名、二维码展示。
- 冷端无 `INTERNET` 权限，APK 权限仅 `CAMERA`。
- JVM 测试 5 项通过。

未实现：

- EVM、TRON 及其他链适配器。
- 自研观察端 App。
- 多套助记词索引与扫码自动匹配。
- 生物识别、设备密码、自定义密码三重认证。
- Android Keystore 加密与 Argon2id 派生。
- 私钥内存零化。
- 多签钱包创建向导与协调流程。
- Shamir 分片、可复现构建。
- 交易人类可读解码与高危调用拦截。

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
├── core/                      纯 Kotlin，多签与 UR 核心
│   └── src/
│       ├── main/kotlin/org/gapvault/core/
│       │   ├── btc/
│       │   │   ├── BtcNetwork.kt
│       │   │   ├── DescriptorChecksum.kt
│       │   │   ├── MultisigDescriptor.kt
│       │   │   └── BtcMultisigWallet.kt
│       │   └── ur/
│       │       └── PsbtUr.kt
│       └── test/kotlin/org/gapvault/core/
│           ├── btc/BtcMultisigWalletTest.kt
│           └── ur/PsbtUrTest.kt
├── app-cold/                  Android 冷端
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── kotlin/org/gapvault/cold/MainActivity.kt
│       └── res/values/themes.xml
├── docs/
│   ├── requirements.md        需求基线
│   ├── multisig.md            多签实现说明
│   ├── chain-adapters.md      全链适配器能力清单
│   └── design/                设计文档历史
└── .github/workflows/build.yml
```

## 5. 技术栈

| 组件 | 版本 / 说明 |
|---|---|
| Kotlin | 2.1.10 |
| Gradle | 8.11.1，使用 Wrapper |
| Android Gradle Plugin | 8.7.3 |
| JDK | 17 |
| compileSdk / targetSdk | 34 |
| minSdk | 24，由 `bdk-android` 决定 |
| UI | Jetpack Compose，Material3 |
| 扫码 | CameraX 1.4.0 + ML Kit Barcode Scanning 17.3.0 |
| 二维码生成 | ZXing core 3.5.3 |
| Bitcoin 引擎 | BDK 1.2.0（`bdk-jvm` / `bdk-android`） |
| UR 传输 | bcur-kotlin 1.0.5（`bcur-kotlin-jvm` / `bcur-kotlin-android`） |

## 6. 构建与测试

环境：

- `JAVA_HOME=F:/Android/jdks/jbr-17.0.14`
- Android SDK：`F:/Android/Sdk`
- `local.properties` 中 `sdk.dir=F:\Android\Sdk`，该文件不提交。

命令：

```bash
./gradlew :core:test
./gradlew :app-cold:assembleDebug :app-cold:verifyNoInternetPermission
```

产物：

```
app-cold/build/outputs/apk/debug/app-cold-debug.apk
```

CI：`.github/workflows/build.yml`，执行 core 测试、冷端构建、权限校验。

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
| `BtcMultisigWallet` | 封装 BDK 钱包，派生地址、签名、合并、finalize、提取交易 |
| `PsbtUr` | base64 PSBT 与 BC-UR 二维码帧互转 |
| `PsbtUrDecoder` | 逐帧接收，完成后返回 base64 PSBT |

## 8. 安全模型

气隙定义：冷端不存在任何可传输数据的网络或物理链路。

冷端要求：

- 不安装 SIM / eSIM。
- Wi-Fi、蓝牙、NFC、热点不可用。
- 不接 USB 数据线，不接以太网。
- 不登录账号，不开启开发者选项与 USB 调试。
- 唯一通道为摄像头扫码与屏幕显示二维码。

代码要求：

- manifest 不声明 `INTERNET`，并移除依赖库带入的网络权限。
- 构建期任务扫描合并清单，发现 `INTERNET` 即失败。
- 交易必须在冷端解析后展示；未知调用拒绝。
- 私钥仅以字节数组存在；签名完成后显式覆盖清零。
- 禁止截图、录屏、剪贴板复制敏感数据。
- 日志不得输出密钥、种子、签名原文。

不保证：

- 物理取证、拆机读取。
- 供应链投毒、预装恶意固件。
- 恶意二维码诱导签名。
- 屏幕或摄像头被系统级恶意软件劫持。
- 用户误操作。

## 9. 需求摘要

完整需求见 `docs/requirements.md`。

功能：

- 冷端保管私钥，观察端构造交易并广播。
- BTC 系原生多签，支持三种脚本类型。
- 多链按适配器扩展。
- 多套助记词，扫码自动匹配。
- 观察端双轨：复用主流钱包与自研 App。
- 链特有功能纳入适配器。
- TRON 不纳入主链路。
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
| P1 | TRON（仅适配器文档，主链路不纳入） |
| P1 | Cosmos、Solana、Substrate |
| P2 | Cardano、Sui、Aptos、XRP |
| P3 | TON、CKB、Filecoin、NEAR |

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
- 新增链适配器放入 `core/src/main/kotlin/org/gapvault/core/<chain>/`。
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
- 冷端尚未在真机完成端到端测试。
- 冷端当前仅展示 PSBT 前缀，尚未实现交易字段级解码。
- 冷端钱包使用内存 SQLite 连接，尚未持久化。
- 观察端依赖 Sparrow / BlueWallet，尚未自研。
- 未做第三方审计。

## 15. 后续顺序

1. 交易解码与核对界面：输入、输出、找零、金额、手续费。
2. 多套助记词索引与扫码自动匹配。
3. 三重认证、Keystore 加密、内存零化。
4. EVM 适配器：EIP-712、ERC-20/721/1155、合约调用。
5. 自研观察端。
6. TRON 适配器：权限多签、资源质押。
7. Cosmos、Solana、Substrate。
8. Cardano、Sui、Aptos、XRP。
9. TON、CKB、Filecoin、NEAR。

## 16. 代理操作清单

修改前：

1. 阅读 `docs/requirements.md` 与相关实现文档。
2. 确认改动是否触碰第 2 节约束。
3. 确认依赖许可证。

修改后：

1. 运行 `./gradlew :core:test`。
2. 运行 `./gradlew :app-cold:assembleDebug :app-cold:verifyNoInternetPermission`。
3. 检查 APK 权限是否仅 `CAMERA`。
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
org.gapvault.cold.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION
```
