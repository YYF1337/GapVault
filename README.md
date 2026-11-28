# GapVault

Android 气隙多签签名器。冷端离线保管私钥并签名，观察端联网构造交易与广播，两端仅通过二维码通信。

当前实现范围：**BTC 原生多签**。EVM、自研观察端、三重认证、内存零化属于后续阶段。

## 状态

| 模块 | 状态 |
|---|---|
| 描述符多签（P2WSH / P2SH-P2WSH / P2SH） | 已实现 |
| PSBT 签名、合并、finalize、提取交易 | 已实现，JVM 测试通过 |
| BC-UR v2 动画二维码（`crypto-psbt`） | 已实现，往返测试通过 |
| Android 冷端（Compose，无 INTERNET 权限） | 已构建，APK 权限仅 CAMERA |
| 自研观察端 App | 未实现；当前使用 Sparrow / BlueWallet 作为观察端 |
| 多套助记词管理、三重认证、内存零化 | 未实现 |
| EVM / Layer2 | 未实现 |

## 架构

```
GapVault/
├── core/       纯 Kotlin：描述符、PSBT、UR 传输
└── app-cold/   Android 冷端：扫码、核对、签名、展示二维码
```

依赖方向：

```
app-cold → core → BDK（平台制品）+ bcur-kotlin（平台制品）
```

冷端 `AndroidManifest.xml` 不声明 `android.permission.INTERNET`。

## 构建

环境要求：JDK 17、Android SDK 34。`minSdk` 为 24，由 `bdk-android` 决定。

```bash
./gradlew :core:test
./gradlew :app-cold:assembleDebug :app-cold:verifyNoInternetPermission
```

产物：`app-cold/build/outputs/apk/debug/app-cold-debug.apk`。

## 使用流程

```
观察端（Sparrow / BlueWallet）
  1. 导入多签描述符，创建只读钱包
  2. 构造交易，生成未签名 PSBT 二维码

冷端（app-cold）
  3. 扫码，解码 crypto-psbt
  4. 核对输入、输出、找零地址、金额、手续费
  5. 使用本机私钥签名，展示签名 PSBT 二维码

观察端
  6. 扫描签名二维码
  7. 合并其他签名，finalize，广播
```

## 文档

- `AGENTS.md`：项目全量信息、硬性约束、构建命令与代理操作清单。
- `docs/requirements.md`：需求基线，功能、安全、兼容性、交付要求与实现状态。
- `docs/design/`：设计文档历史，含链调研、范围、安全、多签方案。
- `docs/multisig.md`：描述符、PSBT 流程、代码入口与限制。
- `docs/chain-adapters.md`：全部计划支持链的原生多签、质押、治理、代币标准与参考项目清单。
- `.github/workflows/build.yml`：CI 执行 core 测试、冷端构建与权限校验。

## 集成与借鉴

本项目不重复实现底层密码学与二维码协议，按以下方式整合现有开源实现。

| 项目 | 许可证 | 用途 | 使用方式 |
|---|---|---|---|
| [bitcoindevkit/bdk](https://github.com/bitcoindevkit/bdk) | Apache-2.0 OR MIT | 描述符解析、地址派生、PSBT、钱包与签名引擎 | 依赖 `org.bitcoindevkit:bdk-jvm` / `bdk-android` |
| [gorunjinian/bcur-kotlin](https://github.com/gorunjinian/bcur-kotlin) | MIT | BC-UR v2 编解码、Bytewords、喷泉码 | 依赖 `com.gorunjinian:bcur-kotlin` |
| [KeystoneHQ/ur-registry](https://github.com/KeystoneHQ/ur-registry) | Apache-2.0 | `crypto-psbt` 等 UR 类型与 CBOR 结构定义 | 协议参考 |
| [OneKey Air-Gap 文档](https://developer.onekey.so/en/air-gap/) | 文档 | UR 类型路由、v1/v2 解码器差异 | 协议参考 |
| [sparrowwallet/sparrow](https://github.com/sparrowwallet/sparrow) | Apache-2.0 | 多签 PSBT 工作流、描述符交互、气隙签名流程 | 设计参考，未复制代码 |
| [BlueWallet](https://github.com/BlueWallet/BlueWallet) | MIT | Vault 多签的创建、备份与协调流程 | 设计参考，未复制代码 |
| [AirVault / Lensly](https://github.com/al-shukran/airvault) | Apache-2.0 | 无 INTERNET 权限的 manifest 约束与构建期校验思路 | 设计参考 |
| [MetroVault](https://github.com/gorunjinian/MetroVault) | GPL-3.0 | 冷端安全策略、暴力破解防护、多地址类型管理 | 设计参考，未复制代码 |
| [Bitcoin Core](https://github.com/bitcoin/bitcoin) | MIT | BIP-380 描述符校验和算法 | 算法参考，独立实现 |
| [BIP-67](https://github.com/bitcoin/bips/blob/master/bip-0067.mediawiki) / [BIP-174](https://github.com/bitcoin/bips/blob/master/bip-0174.mediawiki) / [BIP-370](https://github.com/bitcoin/bips/blob/master/bip-0370.mediawiki) | BIP | `sortedmulti`、PSBT v0/v2 | 规范依据 |

许可证隔离说明：

- 仅以依赖方式使用 Apache-2.0 / MIT 项目。
- GPL-3.0 项目（MetroVault、Polkadot Vault）仅参考设计，不复制代码。
- 本项目采用 Apache-2.0。

## 安全说明

- 未经第三方审计，勿用于大额资金。
- 仅在测试网或极小金额下验证。
- 冷端设备须恢复出厂、移除 SIM、关闭 Wi-Fi/蓝牙/NFC，并永久保持离线。
- 签名前必须在冷端屏幕核对收款地址、金额、找零地址与手续费。
- 助记词仅离线备份，禁止截图、拍照、云端存储。

## 许可证

Apache License 2.0，见 `LICENSE`。
