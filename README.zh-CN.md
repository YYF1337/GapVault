[English](README.md) | [简体中文](README.zh-CN.md)

# GapVault

GapVault 是 Android 气隙多签签名器。冷端离线保管私钥并签名，观察端构造交易并广播，两端仅通过二维码交换数据。

**限制**：代码未经第三方安全审计。请勿用于大额资金。冷端设备必须永久离线（无 SIM，关闭 Wi-Fi、蓝牙、NFC）。

## 功能范围

- **冷端（`app-cold`）**：加密保险库（AES-256-GCM，Keystore 与 Argon2id 双路包装）、签名认证、交易逐字段核对、二维码签名。清单不声明 `INTERNET` 权限；构建任务 `verifyNoInternetPermission` 在清单出现该权限时使构建失败。
- **观察端（`app-watch`）**：只读钱包、PSBT 构造、签名合并、EVM / TRON / Solana 广播、WalletConnect v2 请求转发、余额 USDT 换算（CoinGecko，5 分钟缓存）。
- **共享核心（`shared/core`）**：纯 Kotlin 的描述符、PSBT、BC-UR、多链派生代码。`ChainAdapter` 与 `ChainRegistry` 注册各链适配器。
- **支持网络**：BTC（描述符多签，P2WSH / P2SH-P2WSH / P2SH）、EVM、TRON、Litecoin、Dogecoin、Bitcoin Cash、Zcash（透明地址）、Stellar、Solana、Cosmos、XRP、TON、NEAR、Sui、Aptos、Filecoin、CKB、Cardano、Substrate、Monero。
- **链特殊操作**：TRON 质押与资源代理、超级代表投票、权限变更（仅展示）；Cosmos 委托 / 解绑 / 转委托、领取奖励、治理投票与押金、IBC 跨链；Solana SPL 代币转账、ATA 创建、Stake 委托 / 停用 / 提取；XRP 信任线、NFT 报价、托管创建 / 执行 / 取消；TON Jetton 转账；EVM Permit2、治理投票、Safe 多签、ERC-4337、信标链存款。
- **双语界面**：英文（默认）与简体中文，设置内切换，重启后生效。
- **种子安全**：每套助记词可选 BIP-39 passphrase（第 25 词）、掷骰子自定义熵（与安全随机数混合）、备份验证测验；剪贴板复制 60 秒后自动清除。
- **Monero**：支持官方 24/25 词助记词导入；可导出官方 25 词备份，以及用于观察钱包的 view key；支持按账户/索引派生收款子地址。观察端可用该 view key 通过 monero-lws 查询余额与历史；真正转账仍需冷端签名。刻意不支持 BIP-39 直派生 Monero 地址——此类地址无法在官方钱包中恢复。

## 快速开始

环境要求：JDK 17、Android SDK 34。

```bash
./gradlew :shared:core:test
./gradlew :app-cold:assembleDebug :app-cold:verifyNoInternetPermission
./gradlew :app-watch:assembleDebug
./gradlew :app-cold:assembleRelease :app-watch:assembleRelease
```

预期输出 `BUILD SUCCESSFUL`；产物位于 `app-cold/build/outputs/apk/debug/app-cold-debug.apk` 与 `app-watch/build/outputs/apk/debug/app-watch-debug.apk`。
release 构建启用 R8 与资源收缩，签名配置见 [CONTRIBUTING.md](CONTRIBUTING.md)。

配置：`local.properties` 写入 `sdk.dir`。观察端从 `local.properties` 或环境变量读取 `WALLETCONNECT_PROJECT_ID`（留空则禁用 WalletConnect）。

## 使用流程

```text
冷端：创建保险库 → 创建或导入助记词 → 导出公钥二维码
观察端：扫码导入 → 构造未签名 PSBT → 展示二维码
冷端：扫码 → 核对输入、输出与手续费 → 认证 → 签名 → 展示签名二维码
观察端：扫码取回签名 → 合并 → finalize → 广播
```

冷端签名前必须完整解码交易；无法解码或含未知方法的请求直接拒绝，带风险项的交易需显式确认。dApp 流程使用 `GVD1` / `GVS1` 二维码信封协议。

## 文档

- [docs/requirements.md](docs/requirements.md)——需求基线
- [docs/multisig.md](docs/multisig.md)——描述符与 PSBT 实现
- [docs/chain-adapters.md](docs/chain-adapters.md)——各链能力矩阵
- [docs/progress.md](docs/progress.md)——进度与节点配置
- [docs/security-review.md](docs/security-review.md)——内部安全复审
- [SECURITY.md](SECURITY.md)——漏洞报告

## 开发

```bash
./gradlew :shared:core:test            # 核心单元测试
./gradlew :app-cold:testDebugUnitTest  # 冷端单元测试
./gradlew :app-watch:testDebugUnitTest # 观察端单元测试
./gradlew :app-cold:lintDebug          # Lint
```

CI 执行核心与单元测试、Android lint、双端 debug 与 release 构建、权限校验（`.github/workflows/build.yml`）。签名 instrumented 测试位于 `app-cold/src/androidTest/`，需连接设备或模拟器。

构建、测试与提交约定见 [CONTRIBUTING.md](CONTRIBUTING.md)。

## 安全模型

- 冷端运行于无 `INTERNET` 权限环境；摄像头与屏幕是唯一数据通道。
- 私钥以字节数组驻留，落盘使用 AES-256-GCM 加密（DEK 由 Keystore 与 Argon2id 口令分别包装），锁定时清零。
- 启动时执行本地只读设备检查（Root 迹象、调试器、Hook 框架、APK 签名基准）；签名基准不一致时禁用钱包功能。
- 不覆盖：物理取证、系统级恶意软件、屏幕与摄像头劫持、供应链攻击。详见 [docs/security-review.md](docs/security-review.md)。

## 状态与支持

预发布软件（版本 0.1.0），持续开发中。采用 Apache-2.0 许可证，见 [LICENSE](LICENSE)。第三方组件清单见 [THIRD_PARTY.md](THIRD_PARTY.md)。缺陷请通过 issue 反馈。
