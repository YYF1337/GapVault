# GapVault 生产标准整改报告

审计日期：2026-11-29
审计范围：`E:\Dev\GapVault` 全仓库（148 个 Kotlin 文件、core 模块 228 个单元测试、双端 Android 应用）
审计方法：安全关键路径逐文件审查、UI 流程走查、构建与 CI 配置核查、全量测试与构建实测

## 1. 总体结论

**结论：核心安全设计达到可审计水平，但工程就绪度未达发布标准。**

| 维度 | 评级 | 说明 |
|---|---|---|
| 密码学与密钥管理 | A- | 双路 DEK 包装、AES-256-GCM、Argon2id、内存清零完整；Keystore 未绑定用户认证（已知限制） |
| 交易解码与防盲签 | A | 全部链白名单解码、展示一致性校验、未知操作拒绝或风险确认；多链扩展未降低安全基线 |
| 气隙约束执行 | A | 无 INTERNET 权限、构建期校验、CI 落地；release 构建缺校验（本次新发现） |
| 工程就绪度 | C | 无 release 签名、无 R8 规则、CI 缺 lint/覆盖率、文档滞后、47 个改动未提交 |
| 用户体验 | B- | 主流程完整（扫码-核对-认证-签名）；存在排序不一致、文案硬编码、状态丢失等问题 |

**阻断发布的 P0 项 2 个**：工作树全部改动未提交、无 release 签名配置。**两项已于 2026-11-29 完成整改**（见第 7 节）。

## 2. 安全问题清单

### S-1 [P0] 多轮功能改动全部未提交
- 证据：`git status` 显示 47 个变动文件；git 历史仅 7 个提交，`core/ → shared/core/` 重构、多链扩展、UI 三批改动均在工作树。
- 影响：一次误操作（`git checkout .`、IDE 回滚、磁盘故障即可能丢失数周工作量；无法回溯问题引入点。
- 整改：立即按功能分批提交（建议：重构迁移 → 多链解码 → UI/余额 → 文档），此后每个功能点单独提交。

### S-2 [P0] 无 release 签名与变体配置
- 证据：`app-cold/build.gradle.kts`、`app-watch/build.gradle.kts` 均无 `signingConfigs`、无 `buildTypes.release` 定制；`versionCode = 1` 固定。
- 影响：无法产出可分发 APK；冷端的"APK 签名基准"安全特性（`DeviceSecurity`）在正式分发前无法落地；版本无法升级。
- 整改：配置 release signingConfig（密钥库不入库）、versionCode/versionName 策略、`assembleRelease` 纳入发布流程。

### S-3 [P1] INTERNET 权限校验只覆盖 debug 变体
- 证据：`app-cold/build.gradle.kts:49` `dependsOn("processDebugMainManifest")`，仅扫描 `merged_manifests` 的 debug 产物。
- 影响：若将来构建 release 且依赖变更引入 INTERNET 权限，关卡不会拦截，气隙核心约束失效。
- 整改：校验任务同时依赖 `processReleaseMainManifest`（或遍历全部变体），CI 增加 release 构建 + 权限校验。

### S-4 [P1] 保险库写入的降级路径可丢数据
- 证据：`VaultStore.kt:166-177`，rename 失败时先 `target.delete()` 再 `renameTo`，二次失败即抛出异常但旧保险库已被删除。
- 影响：极端存储故障下用户全部密钥丢失（非安全泄露，属可用性风险，但后果不可逆）。
- 整改：降级路径改为"旧文件改名为 .bak → 新文件 rename → 成功后删 .bak"，失败可回滚。

### S-5 [P1] TON Jetton 钱包地址无法离线验证归属
- 证据：`DappSignPayload.parseTonJetton` 接受观察端提供的 `jettonWallet` 地址，冷端仅校验地址格式与 workchain；`TonWallet.signJettonTransfer` 直接向该地址发送。
- 影响：观察端被攻破时可指定攻击者的 Jetton 合约地址，代币转入其控制的合约。属信任模型内风险（观察端是交易构造方），但应在威胁模型中明示。
- 整改：文档补充信任边界；展示页已显示完整地址（缓解手段），可再加"请核对与常用 Jetton 钱包一致"提示。

### S-6 [P2] XRP TrustSet 无信任额度风险提示
- 证据：`XrpTransaction.review` 校验 `limitValue >= 0`，但 `DappDecoder` 无对应风险标记；信任额度即发行方可动用的上限。
- 整改：展示"发行方可转走最多 X 单位"提示；异常大额度加 `HIGH_VALUE` 类标记。

### S-7 [P2] TRON 权限变更页风险措辞失真
- 证据：`DappDecoder.decodeTron` 对 `AccountPermissionUpdateContract` 已完整展示权限结构，仍标 `UNDECODED_CALL` + `recognition=UNKNOWN`，界面显示"未知交易"。
- 影响：误导用户（实际已解码），降低风险标签可信度；签名层仍正确拒绝（`TronRawTransaction` 白名单不含 46）。
- 整改：新增 `PERMISSION_CHANGE` 风险枚举并调整文案为"权限变更，不支持签名"。

### S-8 [P2] Solana 纯 ATA 创建交易被拒
- 证据：`SolanaTransaction.review` 要求 `main.size == 1`（非 ATA 指令恰好一条），纯"创建关联代币账户"交易（空投前建户场景）无法签名；`ata_create` 展示分支为死代码。
- 整改：允许 `main` 为空且仅一条 ATA 创建时 `kind = "ata_create"`，展示层补全。

### S-9 [P2] 供应链完整性缺项
- 证据：CI workflow 中 `actions/checkout@v4` 等使用 tag 而非 SHA；`gradle/wrapper/gradle-wrapper.jar` 无 checksum 登记；`settings.gradle.kts` 引入 `jitpack.io`。
- 整改：actions pin SHA；启用 Gradle wrapper validation；评估移除 jitpack。

### S-10 [P2] Argon2 参数上限可触发解锁 OOM
- 证据：`VaultCrypto.Argon2Params` 允许 `memoryKib <= 1 shl 20`（1 GiB）。
- 影响：恶意替换的保险库文件可让解锁时申请 1 GiB 内存导致崩溃（攻击者需已控制设备文件，风险低）。
- 整改：上限降至 256 MiB。

## 3. 用户体验问题清单

### U-1 [P1][已修复 2026-11-29] 冷端网络下拉排序与列表页不一致
- 证据：`WalletHubScreen.kt` 新增 `NetworkSelectorDropdown` 使用 `NetworkCatalog.all`（固定顺序），而网络列表页用 `NetworkCatalog.ordered(orderedKeys)`（用户自定义排序）。
- 影响：用户拖动排序后，下拉框顺序与列表不一致。
- 整改：下拉传入同一 `networks` 列表。**本次已修复**：`NetworkSelectorDropdown` 改为接收调用方排序后的网络列表。

### U-2 [P1] 钱包 chips 的边界处理粗糙
- 证据：`WalletListScreen` 中 `walletMetadata(vm, ref)?.first ?: ref.id`（元数据缺失时显示原始 UUID）；`selectedRef` 以 `remember(network, walletRefs)` 重置，创建/删除钱包后选中项跳回第一个。
- 整改：过滤无效 ref；选中项按 id 保持（`LaunchedEffect` 校正而非整体重置）。

### U-3 [P1][已修复 2026-11-29] USDT 换算文案未国际化
- 证据：`WatchScreens.kt:309`、`1859` 硬编码 `"≈ $usdt USDT"`，未进入 `strings.xml` / `values-zh-rCN`。
- 整改：抽为 `watch_usdt_estimate` 字符串资源。**本次已修复**：英文与中文资源已添加，两处调用改为 `stringResource`。

### U-4 [P2] 观察端交易构造状态不持久化
- 证据：`awaitingEvmTx`/`awaitingCosmos` 等为 ViewModel 内存状态；`WatchStore` 只持久化钱包、账户、地址索引。
- 影响：构造交易后切后台被系统回收，返回需重新扫码构造。
- 整改：草稿（待广播交易）加密/普通持久化，或至少提示用户"离开将丢失"。

### U-5 [P2] 风险文案与实际阈值不符
- 证据：`DappRisk.HIGH_VALUE` 的 detail 固定为"原生币金额超过 1"，实际阈值为各链 1 单位（1 ETH/1 SOL/10^9 lamports 等），且 EVM 用 10^18 wei 判断。
- 整改：detail 改为"金额超过常见小额阈值"，或按链生成具体阈值文案。

### U-6 [P2] 冷端错误信息直接暴露协议细节
- 证据：如"TRON 原始数据含未知字段 5"、"PSBT 键重复"直接展示给用户。
- 影响：核对失败时用户无法理解，只看到技术噪声；安全审计恰恰需要这些细节。
- 整改：错误对话框"一句话结论 + 可展开的技术详情"两段式。

### U-7 [P3] 无障碍不完整
- 证据：下拉按钮 `Text("▾")` 无 `contentDescription`；部分图标按钮缺描述。
- 整改：统一补 contentDescription。

## 4. 工程与生产就绪度清单

### E-1 [P1] CI 缺关键关卡
- 证据：`.github/workflows/build.yml` 只跑测试 + debug 构建 + 权限校验。
- 缺：`lintDebug`、release 构建、依赖漏洞扫描、覆盖率报告。
- 整改：增加 `:app-cold:lintDebug`、`assembleRelease`（需 S-2 先完成）、`dependencyCheck`。

### E-2 [P1] 无 R8/ProGuard 规则
- 证据：仓库无 `.pro` 文件；BDK（JNI）、BouncyCastle、bcur 均有反射/JNI 绑定。
- 影响：release 开启 minify 后大概率运行时崩溃。
- 整改：新增 proguard 规则（keep BDK/bcur/bouncycastle 类），并在 CI 跑 minified release 冒烟测试。

### E-3 [P1] SDK 版本落后于生产要求
- 证据：`compileSdk = 34`、`targetSdk = 34`；2026 年应用商店要求 35+。
- 整改：升级 compileSdk/targetSdk 35，同步验证 CameraX/Compose 兼容性。

### E-4 [P1] 文档与实现脱节
- 证据：`AGENTS.md` 第 3 节"当前状态"未包含本轮 TRON/Cosmos/Solana/XRP/TON/EVM 特殊功能、USDT 换算、网络选择重构；`README.md` 链支持矩阵未更新。
- 整改：按 `docs/requirements.md → AGENTS.md → README.md` 顺序同步；`docs/chain-adapters.md` 的"当前实现"表补新能力。

### E-5 [P2] 无覆盖率统计与 instrumented CI
- 证据：core 228 个 `@Test` 无 jacoco；`app-cold/src/androidTest` 与 `app-watch/src/androidTest` 不在 CI 中运行。
- 整改：接入 jacoco（core 目标行覆盖 ≥ 70%），instrumented 测试列入夜间任务。

### E-6 [P2] 依赖版本落后
- 证据：`androidx.biometric:1.1.0`（1.2.x 修复 Android 14/15 设备凭据兼容）、CameraX 1.4.0（1.5.x 已发布）、Compose BOM 2024.10.01。
- 整改：逐项升级并回归（biometric 优先，涉及设备密码降级路径）。

### E-7 [P3] 版本管理规范缺失
- 证据：versionName 0.1.0、versionCode 1，无 CHANGELOG、无 tag。
- 整改：语义化版本 + 每版本 CHANGELOG + git tag。

## 5. 已验证的安全基线（整改时不得回退）

1. 冷端 manifest 无 INTERNET/ACCESS_NETWORK_STATE，构建关卡有效（实测通过）。
2. PSBT 解码层 `non_witness_utxo` 与 prevout txid 交叉校验、witness/non-witness 一致性校验。
3. 找零识别基于描述符派生窗口（200 索引），不依赖链上数据。
4. 保险库：随机 DEK 双路包装、AES-256-GCM、Argon2id(64MiB/3it)、锁定/后台/进程清零、原子写 + fsync。
5. dApp 防盲签：未识别调用拒绝或显式风险确认；TRON 签名层白名单（10 类合约），权限变更不可签。
6. 各链签名前账户匹配：`matchDappAccount` 唯一匹配 + SHA-256 防篡改摘要 + 签名层地址二次校验。
7. Solana 指令级签名者位置校验（owner/authority 必须为 feePayer）；ALT 查找表拒绝。
8. `AuthGrant` 绑定操作、一次性、2 分钟 TTL、`elapsedRealtime` 防回拨。
9. 敏感操作双因素、FLAG_SECURE、`allowBackup=false`、`noBackupFilesDir`。
10. 128 位 GCM 认证标签、密钥用后清零、口令 CharArray 全链路（UI 状态类已改造）。

## 6. 整改路线

| 批次 | 内容 | 目标 |
|---|---|---|
| 第 1 批（发布阻断） | S-1 提交全部改动；S-2 release 签名与版本策略；S-3 权限校验覆盖 release；E-1 CI 关卡补齐 | 可产出受签名、受校验的 release APK |
| 第 2 批（发布前必须） | S-4 保险库写入回滚；E-2 R8 规则；E-3 SDK 35；U-1/U-2/U-3 UI 一致性；E-4 文档同步 | 安装不崩、权限不松、界面不误导 |
| 第 3 批（迭代） | S-5 威胁模型补文档；S-6/S-7/S-8/S-10 语义与边界；U-4 草稿持久化；U-5/U-6 文案；E-5/E-6/E-7 | 进入 1.0 候选 |

## 7. 审计说明

- 本报告基于 2026-11-29 工作树快照；前两轮审计已确认并修复的问题（口令 String 驻留、TRON 展示层 signable）不在本清单重复。
- 全量构建实测通过：core/app-cold/app-watch 单元测试、双端 debug APK、`verifyNoInternetPermission`。
- 未覆盖：真机端到端、性能与耗电、第三方安全审计（项目仍属预发布状态）。

## 7. 整改执行记录（2026-11-29）

本报告发布后已执行第 1、2 批代码整改，明细如下。

| 编号 | 状态 | 落地内容 |
|---|---|---|
| S-1 | 已执行 | 按批次提交全部工作树改动（见 git 历史） |
| S-2 | 已修复 | 双端新增 `signingConfigs.release`（`keystore.properties` 驱动，材料已 gitignore）、`buildTypes.release`（R8 + 资源收缩）、versionCode 采用 `major*10000+minor*100+patch`（0.1.0 → 100） |
| S-3 | 已修复 | `verifyNoInternetPermission` 依赖 `processDebugMainManifest` + `processReleaseMainManifest`，实测通过 |
| S-4 | 已修复 | 保险库写入改为「旧文件改名为 .bak → 新文件 rename → 成功后删 .bak」，失败自动还原 |
| S-5 | 部分完成 | 展示层已显示完整 Jetton 钱包地址；威胁模型文档条目待补 |
| S-6 | 已修复 | XRP 通用交易链路接通 `DappSignPayload`（TrustSet/NFT/Escrow），展示层增加「信任线允许发行方划转」提示与大额标记 |
| S-7 | 已修复 | 新增 `DappRisk.PERMISSION_CHANGE`，TRON 权限变更改用该标签并明确「不支持签名」 |
| S-8 | 已修复 | Solana 允许纯 ATA 创建交易（`kind = ata_create`），原死代码路径生效 |
| S-9 | 部分完成 | CI 已启用 Gradle wrapper validation；actions SHA pin 与 jitpack 评估待后续 |
| S-10 | 已修复 | Argon2 内存上限降至 256 MiB（`MAX_MEMORY_KIB`） |
| U-1 | 已修复 | 冷端网络下拉改用调用方排序后的网络列表 |
| U-2 | 已修复 | 钱包选中项以 (kind, id) 保持，列表变化时校正而非重置；元数据缺失的条目不再渲染 |
| U-3 | 已修复 | USDT 文案抽为 `watch_usdt_estimate` 双语资源 |
| U-5 | 已修复 | `HIGH_VALUE` 描述改为「金额超过常见小额阈值」 |
| E-1 | 已修复 | CI 增加 lint、release 变体构建（验证 R8）、wrapper validation、APK 产物上传 |
| E-2 | 已修复 | 双端新增 `proguard-rules.pro`（BDK/bcur/BouncyCastle/JNA/Argon2Kt/WalletConnect keep 规则），release 开启 minify + shrinkResources |
| E-3 | 阻塞 | 本机 SDK 缺 `platforms;android-35`；升级需先安装平台后回归 CameraX/Compose |
| E-4 | 已修复 | `AGENTS.md` 当前状态与未实现清单、`README.md` 链能力与 USDT 说明已同步 |

遗留（下一轮）：S-5 威胁模型文档、S-9 actions SHA pin、E-3 SDK 35、U-4 草稿持久化、U-6 错误两段式、E-5 覆盖率、E-6 依赖升级、E-7 CHANGELOG。
