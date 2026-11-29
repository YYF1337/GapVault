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
4. 冷端解析 PSBT 并展示输入、输出、找零、金额、手续费与费率估算；缺少前序输出、输入不属本钱包、非 SIGHASH_ALL 或负手续费时红字提示，并经 10 秒确认后可签名。
5. 用户确认后调用 `sign`，仅注入本机私钥对应的部分签名。
6. 观察端收集签名 PSBT，调用 `combine` 合并。
7. 签名达到阈值后调用 `finalize`，再调用 `extractTransaction` 得到可广播原始交易。

## 冷端保险库与认证

冷端以单一加密文件保存种子与钱包配置，文件位于 `noBackupFilesDir`。

- 随机生成 256 位 DEK，载荷使用 AES-256-GCM 加密。
- DEK 分别由 Android Keystore 密钥与 Argon2id 口令密钥包装；解锁任一路径均可取得 DEK。
- 自定义密码经 Argon2id（t=3、m=64 MiB、p=1）派生 32 字节密钥。
- 解锁后种子以字节数组驻留；锁定、进入后台或进程退出时清零种子字节与 DEK。
- 查看助记词、签名与销毁保险库前需要二次认证；Android 11 及以上可用生物识别或设备密码，其余情况使用自定义密码。
- Activity 启用 `FLAG_SECURE`，禁止截图与录屏。
- 扫码后按 `PSBT_IN_BIP32_DERIVATION` 主指纹匹配钱包；PSBT 缺少派生信息时按输入脚本归属回退匹配。

## 代码入口

| 功能 | 位置 |
|---|---|
| 描述符构建与校验和 | `core/src/main/kotlin/org/gapvault/core/btc/MultisigDescriptor.kt` |
| BDK 钱包封装 | `core/src/main/kotlin/org/gapvault/core/btc/BtcMultisigWallet.kt` |
| PSBT 二进制解析 | `core/src/main/kotlin/org/gapvault/core/btc/PsbtDecoder.kt` |
| 核对模型 | `core/src/main/kotlin/org/gapvault/core/btc/PsbtReview.kt` |
| 核对逻辑 | `core/src/main/kotlin/org/gapvault/core/btc/PsbtReviewBuilder.kt` |
| PSBT 二维码传输 | `core/src/main/kotlin/org/gapvault/core/ur/PsbtUr.kt` |
| 助记词派生与零化 | `core/src/main/kotlin/org/gapvault/core/vault/SeedMaterial.kt` |
| 钱包配置与匹配 | `core/src/main/kotlin/org/gapvault/core/vault/{WalletProfile,WalletMatcher}.kt` |
| 保险库加密与存储 | `app-cold/src/main/kotlin/org/gapvault/cold/vault/{VaultCrypto,VaultStore,VaultSession}.kt` |
| 认证 | `app-cold/src/main/kotlin/org/gapvault/cold/auth/AuthController.kt` |
| Android 冷端界面 | `app-cold/src/main/kotlin/org/gapvault/cold/{MainActivity,ColdViewModel}.kt` |

## 验证

`core/src/test/kotlin/org/gapvault/core/btc/BtcMultisigWalletTest.kt` 覆盖：

- 2-of-3 P2WSH 地址确定性与差异性。
- 含私钥与仅公钥派生地址一致。
- 两把私钥分别签名、合并、finalize、提取交易。
- PSBT 核对：输入合计、输出金额、找零识别、手续费与费率。
- 缺少前序输出时标记风险并需确认签名。
- 非本钱包输入标记风险并需确认签名。

`core/src/test/kotlin/org/gapvault/core/vault/SeedMaterialTest.kt` 覆盖：

- BIP48 主网与测试网派生路径、主指纹。
- 公钥与私钥表达式格式。
- 非法助记词校验和拒绝。
- 钱包配置描述符生成。
- PSBT 指纹匹配与输入脚本回退匹配。

## 限制

- 当前仅实现单签份额注入。
- 多套助记词索引与扫码自动匹配已实现，按主指纹匹配。
- 未实现 EVM 侧多签；EVM 无原生多签，只能使用合约或 MPC。
- 找零识别基于描述符派生窗口 0–199，超出窗口的地址按外部输出处理。
- 费率按脚本类型估算 vsize，实际值以最终交易为准。
- PSBT v2 暂不支持，遇到即拒绝签名。
- BDK Android 制品要求 minSdk 24。
- BDK 接口要求瞬时字符串，无法保证助记词与私钥表达式字符串清零；持久化仅使用字节与密文。
