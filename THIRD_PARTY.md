# 第三方组件

本项目采用 Apache-2.0。下列组件以依赖或规范参考方式使用。

## 运行时依赖

| 组件 | 版本 | 许可证 | 用途 |
|---|---|---|---|
| org.bitcoindevkit:bdk-jvm | 1.2.0 | Apache-2.0 OR MIT | JVM 端比特币引擎 |
| org.bitcoindevkit:bdk-android | 1.2.0 | Apache-2.0 OR MIT | Android 端比特币引擎 |
| com.gorunjinian:bcur-kotlin-jvm | 1.0.5 | MIT | JVM 端 BC-UR v2 |
| com.gorunjinian:bcur-kotlin-android | 1.0.5 | MIT | Android 端 BC-UR v2 |
| androidx.compose | BOM 2024.10.01 | Apache-2.0 | 冷端界面 |
| androidx.camera | 1.4.0 | Apache-2.0 | 二维码扫描 |
| com.google.mlkit:barcode-scanning | 17.3.0 | Google ML Kit 条款 | 条码识别 |
| com.google.zxing:core | 3.5.3 | Apache-2.0 | 二维码生成 |
| net.java.dev.jna:jna | 5.14.0 | Apache-2.0 OR LGPL-2.1 | BDK JVM 本地库绑定 |

## 规范与设计参考

| 来源 | 许可证 | 参考内容 |
|---|---|---|
| Bitcoin BIP-32 / 39 / 67 / 84 / 174 / 370 / 380 | BIP 规范 | 密钥派生、助记词、多签排序、PSBT、描述符校验和 |
| Bitcoin Core | MIT | BIP-380 校验和算法 |
| KeystoneHQ/ur-registry | Apache-2.0 | `crypto-psbt` UR 类型与 CBOR 结构 |
| OneKey Air-Gap 文档 | 文档 | UR 类型路由与二维码流程 |
| sparrowwallet/sparrow | Apache-2.0 | 多签 PSBT 与描述符工作流 |
| BlueWallet | MIT | Vault 多签交互 |
| AirVault / Lensly | Apache-2.0 | 无 INTERNET 权限约束 |
| MetroVault | GPL-3.0 | 冷端安全策略（未复制代码） |

## 许可证隔离

- 未复制 GPL-3.0 代码。
- 本项目新增代码以 Apache-2.0 发布。
- 依赖组件的许可证以各自仓库为准。
