# BTC 原生多签实现说明

## 描述符

本项目采用输出描述符表达多签结构，不使用智能合约。

```
wsh(sortedmulti(2,[fp/84'/0'/0']xpubA/0/*,[fp/84'/0'/0']xpubB/0/*,[fp/84'/0'/0']xpubC/0/*))
```

- `wsh`：P2WSH，原生隔离见证。
- `sh(wsh(...))`：P2SH-P2WSH，嵌套隔离见证。
- `sh(...)`：P2SH 多签。
- `sortedmulti`：按派生公钥字典序排序，保证各参与方生成的脚本一致（BIP-67）。
- 末尾附加 BIP-380 校验和。

找零描述符使用 `1/*` 分支，收款使用 `0/*`。

## 地址与脚本

`MultisigDescriptor` 生成收款与找零描述符；`BtcMultisigWallet` 通过 BDK 解析描述符并派生地址。冷端持有私钥时，私钥表达式替换对应公钥表达式，脚本与地址保持一致。

## PSBT 流程

1. 观察端导入描述符，建立只读钱包。
2. 观察端构造交易，生成未签名 PSBT。
3. 冷端扫描 `crypto-psbt` 二维码，解码 PSBT。
4. 冷端核对输入、输出、找零地址、金额、手续费与共同签名方指纹。
5. 冷端调用 `sign`，仅注入本机私钥对应的部分签名。
6. 观察端收集签名 PSBT，调用 `combine` 合并。
7. 签名达到阈值后调用 `finalize`，再调用 `extractTransaction` 得到可广播原始交易。

## 代码入口

| 功能 | 位置 |
|---|---|
| 描述符构建与校验和 | `core/src/main/kotlin/org/gapsigner/core/btc/MultisigDescriptor.kt` |
| BDK 钱包封装 | `core/src/main/kotlin/org/gapsigner/core/btc/BtcMultisigWallet.kt` |
| PSBT 二维码传输 | `core/src/main/kotlin/org/gapsigner/core/ur/PsbtUr.kt` |
| Android 冷端 | `app-cold/src/main/kotlin/org/gapsigner/cold/MainActivity.kt` |

## 验证

`core/src/test/kotlin/org/gapsigner/core/btc/BtcMultisigWalletTest.kt` 覆盖：

- 2-of-3 P2WSH 地址确定性与差异性。
- 含私钥与仅公钥派生地址一致。
- 两把私钥分别签名、合并、finalize、提取交易。

## 限制

- 当前仅实现单签份额注入，未实现多签钱包创建向导。
- 未实现多套助记词索引与扫码自动匹配。
- 未实现 EVM 侧多签；EVM 无原生多签，只能使用合约或 MPC。
- BDK Android 制品要求 minSdk 24。
