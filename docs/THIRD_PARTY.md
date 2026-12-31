# 第三方组件

本项目采用 Apache-2.0。下列组件以依赖或规范参考方式使用。

## 运行时依赖

| 组件 | 版本 | 许可证 | 用途 |
|---|---|---|---|
| org.bitcoindevkit:bdk-jvm | 2.3.0 | Apache-2.0 OR MIT | JVM 端比特币引擎 |
| org.bitcoindevkit:bdk-android | 2.3.0 | Apache-2.0 OR MIT | Android 端比特币引擎 |
| com.gorunjinian:bcur-kotlin-jvm | 1.0.5 | MIT | JVM 端 BC-UR v2 |
| com.gorunjinian:bcur-kotlin-android | 1.0.5 | MIT | Android 端 BC-UR v2 |
| androidx.compose | BOM 2024.10.01 | Apache-2.0 | 冷端界面 |
| androidx.camera | 1.4.0 | Apache-2.0 | 二维码扫描 |
| com.google.mlkit:barcode-scanning | 17.3.0 | Google ML Kit 条款 | 条码识别 |
| com.google.zxing:core | 3.5.4 | Apache-2.0 | 二维码生成 |
| com.lambdapioneer.argon2kt:argon2kt | 1.6.0 | MIT | Argon2id 口令派生 |
| androidx.biometric:biometric | 1.1.0 | Apache-2.0 | 生物识别与设备密码认证 |
| androidx.fragment:fragment-ktx | 1.8.5 | Apache-2.0 | FragmentActivity 与认证宿主 |
| net.java.dev.jna:jna | 5.17.0 | Apache-2.0 OR LGPL-2.1 | BDK JVM 与 Android 本地库绑定 |
| org.bouncycastle:bcprov-jdk18on | 1.87 | MIT | secp256k1 / Ed25519 等密码学原语 |
| com.google.code.gson:gson | 2.11.0 | Apache-2.0 | JSON 序列化 |
| com.reown:android-core / walletkit | 1.4.8 | Apache-2.0 | WalletConnect v2 会话 |
| net.zetetic:sqlcipher-android | 4.6.1 | [SQLCipher Community Edition](https://www.zetetic.net/sqlcipher/license/) | WalletKit 本地会话存储 |
| androidx.core / activity / lifecycle / material3 | 见各模块构建脚本 | Apache-2.0 | Android 基础组件 |
| monero-project/monero (wallet2) | 0.18.3.4（Monerujo Android 分支） | BSD-3-Clause | Monero 离线签名、观察钱包同步与交易构造 |
| Boost | 1.70.0 | Boost Software License 1.0 | wallet2 依赖 |
| OpenSSL | 3.0.5 | Apache-2.0 | wallet2 依赖 |
| libsodium | 1.0.18 | ISC | wallet2 依赖 |
| libunbound | 1.16.1 | BSD-3-Clause | wallet2 依赖 |
| expat | 2.4.8 | MIT | libunbound 依赖 |
| libzmq | 4.3.2 | LGPL-3.0 with static linking exception | wallet2 依赖（静态链接） |
| libiconv | 1.16 | LGPL-2.1 | Boost.Locale 依赖（静态链接） |

## 测试依赖

| 组件 | 版本 | 许可证 | 用途 |
|---|---|---|---|
| JUnit Jupiter | 6.1.3 | EPL-2.0 | 单元测试框架 |
| org.json:json | 20250517 | 公有领域 | 观察端 JVM 测试的 JSON 实现 |

## 规范与设计参考

| 来源 | 许可证 | 参考内容 |
|---|---|---|
| Bitcoin BIP-32 / 39 / 67 / 84 / 174 / 370 / 380 | BIP 规范 | 密钥派生、助记词、多签排序、PSBT、描述符校验和 |
| trezor/python-mnemonic | MIT | BIP-0039 英文词表与助记词编码（core/backup/bip39 移植参考，Copyright (c) 2013-2016 Pavol Rusnak） |
| trezor/python-shamir-mnemonic | MIT | SLIP-0039 分片算法（core/backup/slip39 移植参考，Copyright (c) 2018 Andrew R. Kozlik） |
| monero-project/monero | BSD-3-Clause | Monero 英文词表（1626 词）与 25 词助记词算法（core/backup/monero） |
| m2049r/xmrwallet (Monerujo) | Apache-2.0 | Android wallet2 外部库构建配方（`native/monero/build.sh` 参考，未复制应用代码） |
| SLIP-0039 规范 | 规范 | Shamir 分片助记词、RS1024 校验和、group/member 阈值 |
| trustwallet/assets | MIT | 链与 EVM 网络图标 PNG（`ic_chain_*.png`、`ic_net_*.png`）；Ink 与 X Layer 取自 [DefiLlama icons](https://icons.llamao.fi)；商标归各自项目所有 |
| Bitcoin Core | MIT | BIP-380 校验和算法 |
| KeystoneHQ/ur-registry | Apache-2.0 | `crypto-psbt` UR 类型与 CBOR 结构 |
| OneKey Air-Gap 文档 | 文档 | UR 类型路由与二维码流程 |
| sparrowwallet/sparrow | Apache-2.0 | 多签 PSBT 与描述符工作流 |
| BlueWallet | MIT | Vault 多签交互 |
| AirVault / Lensly | Apache-2.0 | 无 INTERNET 权限约束 |
| MetroVault | GPL-3.0 | 冷端安全策略（未复制代码） |
| [argon2kt](https://github.com/lambdapioneer/argon2kt) | MIT | Argon2 参考实现的 Android JNI 封装（Argon2 参考实现为 CC0 / Apache-2.0） |
| [AndroidX Biometric](https://developer.android.com/jetpack/androidx/releases/biometric) | Apache-2.0 | 认证流程设计 |

## 许可证隔离

- 未复制 GPL-3.0 代码。
- 本项目新增代码以 Apache-2.0 发布。
- 依赖组件的许可证以各自仓库为准。
