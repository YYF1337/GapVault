# 开发进度与待办

本文记录当前实现范围、配置要求、未完成项与验收状态。需求基线见 `docs/requirements.md`，链能力见 `docs/chain-adapters.md`，安全复审见 `docs/security-review.md`。

## 1. 当前模块

| 模块 | 包名 | 联网 | 说明 |
|---|---|---|---|
| `:shared:core` | `org.gapvault.core` | 否 | 纯 Kotlin：BTC、UR、助记词、多链地址派生、私钥解析、EVM/TRON 签名、dApp 解码 |
| `:shared:ui` | `org.gapvault.shared.ui` | 否 | Compose 共享组件、扫码、二维码 |
| `:app-cold` | `org.gapvault.cold` | 否 | 冷端；无 `INTERNET` 权限 |
| `:app-watch` | `org.gapvault.view` | 是 | 观察端，应用名 `GapVault View` |

## 2. 链能力

| 链 | 种子地址 | 私钥导入 | 导出到观察端 | 余额 | 转账 | 冷端签名 | 状态 |
|---|---|---|---|---|---|---|---|
| BTC 多签 | 是 | 单钥地址（P2WPKH/P2PKH） | 是 | 是 | 是 | 是 | 可用 |
| Litecoin | 是 | hex / WIF | 是 | 是 | P2PKH/P2WPKH | 是 | 可用 |
| Dogecoin | 是 | hex / WIF | 是 | 是 | P2PKH | 是 | 可用 |
| Bitcoin Cash | 是 | hex / WIF | 是 | 是 | P2PKH | 是 | 可用 |
| Zcash | 是 | hex / WIF | 是 | 是 | 透明 t1 | 是 | v5/ZIP-244；UA 解析并可付款到透明接收者；纯屏蔽拒绝 |
| EVM | 是 | hex / WIF | 是 | 是 | 原生、ERC-20/721/1155 | 是 | 可用 |
| TRON | 是 | hex / WIF | 是 | TRX、TRC-20 | TRX、TRC-20 | 是 | 可用 |
| Cosmos | 是 | hex / WIF | 是 | uatom | uatom | 是 | 可用（MsgSend） |
| XRP | 是 | hex / WIF | 是 | XRP | XRP | 是 | 可用（Payment） |
| Solana | 是 | 32/64 字节 hex、Base58、JSON 数组 | 是 | SOL | SOL | 是 | 可用（System 转账） |
| TON | 是 | 32/64 字节 hex / Base58 | 是 | TON | TON | 是 | 可用（V4R2） |
| NEAR | 是 | 32/64 字节 | 是 | 是 | 否 | 否 | 余额只读；未入金账户显示 0 |
| Sui | 是 | 32/64 字节 | 是 | 是 | 否 | 否 | 余额只读 |
| Aptos | 是 | 32/64 字节 | 是 | 是 | 否 | 否 | 余额只读；未入金账户显示 0 |
| Filecoin | 是 | hex / WIF | 是 | 否 | 否 | 否 | f1 地址与只读 |
| CKB | 是 | hex / WIF | 是 | 否 | 否 | 否 | bech32m 地址与只读 |
| Cardano | 否 | 32/64 字节种子 | 是 | 否 | 否 | 否 | 企业地址；非 CIP-1852 |
| Substrate | 否 | 32/64 字节种子 | 是 | 否 | 否 | 否 | Ed25519 SS58（前缀 42） |
| Monero | 否 | 官方 25 词（其他格式拒绝） | 是 | 是（view-only LWS） | 否 | 否 | 地址严格校验；view key 导出；子地址派生与收款二维码；公共 LWS 余额与历史 |
| Waves/Keeper | 否 | 否 | 否 | 否 | 否 | 否 | 仅扫码展示 |

说明：

- BTC 私钥导入只生成单钥地址，不进入多签签名流程。
- TON 已按 V4R2 StateInit 计算并展示 `UQ` 用户友好地址；首次转账附带 StateInit。
- Solana、Cosmos、XRP、TON 已接入余额查询、原生转账构造、冷端签名与广播；TON 另支持 Jetton 与 TEP-62 NFT 转移，NFT 列表自动从 tonapi.io 拉取。
- LTC、DOGE、BCH、ZEC 已接入 UTXO 查询、输入选择、找零、冷端签名与广播；ZEC 仅支持透明 t1 地址。

## 3. 已完成

- BTC 多签：`wsh(sortedmulti)`、`sh(wsh(sortedmulti))`、`sh(sortedmulti)`。
- PSBT 签名、合并、finalize、提取原始交易。
- 冷端交易核对：输入、输出、找零、金额、手续费、费率；异常项红字与 10 秒确认。
- 多套助记词；BIP-39、SLIP-39 备份；地址类型与 BIP48 路径创建时选择。
- 冷端保险库：AES-256-GCM、Keystore、Argon2id；三重认证。
- 多链账户模型：EVM、TRON、Cosmos、XRP、Solana、TON、NEAR、Sui、Aptos、Filecoin、CKB 种子派生。
- 私钥导入：按链解析 hex、WIF、Base58、Solana 64 字节与 JSON 数组；加密保存、锁定清零、导出仅含地址。
- `GVW1` 载荷升级：钱包附带链账户列表与公钥，支持独立导入账户行；兼容旧 5/6 字段与旧 3 字段链账户。
- 冷端钱包中心按“网络 → 钱包 → 地址”三级管理；助记词、私钥与 BTC 多签钱包统一展示名称、备注与地址数量。
- 助记词钱包可继续派生当前网络地址，索引状态单独持久化且删除后不复用；私钥钱包仅展示唯一地址。
- 钱包与地址名称、备注加密保存；钱包详情支持导出助记词/私钥与二次确认删除。
- EVM：余额、nonce、EIP-1559 手续费、原生转账、ERC-20/721/1155 构造、冷端签名、观察端广播、本地记录。
- TRON：TronGrid 余额、TRX/TRC-20 构造、`raw_data_hex` + `txID` 冷端签名、观察端广播、本地记录；质押/解押、提取到期解押、取消解押、资源代理、投票、领取投票奖励；按 txID 读取链上交易，`getsignweight` 权重判定，多签签名合并与 `GVT1` 二维码传递。
- UTXO 原生转账：LTC/DOGE/BCH 使用传统或 BIP143 签名；ZEC 使用 v5 交易与 ZIP-244 摘要（NU7 分支 ID），主网真实交易向量验证 txid 与签名。
- 观察端链切换与链账户页；EVM JSON-RPC 与 TronGrid 地址可配置。
- WalletConnect Project ID 支持在观察端设置页填写并持久化，重启后初始化；dApp 扫码改为全屏并支持粘贴 WalletConnect/UR 文本；手动添加地址弹窗内置多签观察钱包入口；链切换改为图标下拉。
- 观察端注册 `wc:`、`tc:`、`tonconnect:` 深链，浏览器与外部应用可直接拉起配对或连接。
- 观察端支持手动添加观察地址：网络选择使用与冷端一致的 40 网络目录并显示图标；BTC 地址钱包可构造 PSBT 交易，其余链写入链账户并可构造交易。
- EVM 离线签名：EIP-155、EIP-1559、EIP-712、personal_sign；冷端统一签名页。
- 冷端签名页统一解析 `crypto-psbt`、`bytes` UR 与 `GVD1`，自动匹配钱包与派生地址，不提供手动选择。
- 未解码调用进入“未知交易”风险页：展示 Calldata 或原始交易数据，支持展开、复制与勾选确认；未确认禁止签名。
- 签名前校验请求摘要，确认后请求变化将重新拒绝签名。
- WalletConnect：连接、会话提案、请求解码、待签队列、冷端转发、结果回传、EVM 广播。
- TON Connect 2.0：`tc://` 与钱包通用链接解析、manifest 展示、X25519 + NaCl box 会话、ConnectEvent、bridge 请求队列、冷端签名后回传并广播；单条无附带数据的原生转账可签，其余方法拒绝。
- dApp 风险分级：未知调用可在原始数据确认后签名；未知方法、盲签、测试网与格式错误禁止签名；无限授权、全部授权、合约创建、大额继续提示。
- 冷端无操作自动锁定；切后台立即锁定。
- 仅主网；无测试网入口；找零地址不单独展示。
- 生产级 UI：统一品牌主题与共享组件库（顶栏、悬浮底栏、分段控件、胶囊选择、卡片、主视觉卡、金额与键值行）；两端口径一致，观察端链选择带图标。
- 2026-11-28 全量修复：Monero 仅接受官方 25 词；修正 Ed25519 压缩编码与标量短字节补零；PSBT txid 剥离见证并交叉校验 UTXO；TRON fee_limit 强制展示与字段 5/6 拒绝；GVW1 兼容 5 字段；personal_sign 按位置解析；Argon2 参数边界；Monero 备份词二次认证；SLIP-39 分片改为字节驻留。

## 4. 未完成

### P1

1. NEAR、Sui、Aptos 的转账与冷端签名（余额查询已接入）。
2. Filecoin、CKB 的余额与转账；Cardano CIP-1852 与交易签名；Substrate sr25519 与 SS58 配置。
3. Monero 原生交易签名。
4. TRON TronLink 实时会话（当前仅扫码导入与转发）。

### P2

1. 其余链的官方测试向量补充。
2. 每条链手续费估算与失败重试。
3. 观察端交易历史从链上节点读取，而非仅本地广播记录。
4. 可复现构建。

## 5. WalletConnect 配置

Project ID 不写入仓库，也不写死在源码。

本地 `local.properties`：

```properties
WALLETCONNECT_PROJECT_ID=你的项目ID
```

或环境变量：

```bash
WALLETCONNECT_PROJECT_ID=你的项目ID ./gradlew :app-watch:assembleDebug
```

未配置时观察端显示“未配置 WalletConnect Project ID”，不发起连接。`local.properties` 已在 `.gitignore` 中。

## 6. 观察端节点配置

| 项 | 默认值 | 说明 |
|---|---|---|
| Esplora | `https://blockstream.info/api` | BTC 同步与广播 |
| EVM JSON-RPC | `https://ethereum-rpc.publicnode.com` | EVM 主网余额、手续费与广播 |
| TRON API | `https://api.trongrid.io` | TRON 账户、构造与广播 |
| Solana RPC | `https://solana-rpc.publicnode.com` | Solana 余额、区块哈希与广播 |
| Cosmos REST | `https://cosmos-rest.publicnode.com` | Cosmos 余额、账户与广播 |
| XRP RPC | `https://xrpl.ws` | XRP 账户、手续费与提交 |
| TON API | `https://toncenter.com/api/v2` | TON 钱包状态与 BOC 广播；NFT 列表使用 `https://tonapi.io` |
| NEAR RPC | `https://rpc.mainnet.near.org` | NEAR 余额（view_account） |
| Sui GraphQL | `https://graphql.mainnet.sui.io/graphql` | Sui 余额（公共全节点已弃用 JSON-RPC） |
| Aptos REST | `https://fullnode.mainnet.aptoslabs.com/v1` | Aptos 余额（CoinStore 资源） |

节点地址仅允许 `https://`，可在设置页修改并持久化。

## 7. 安全边界

- 冷端不得声明 `INTERNET`。
- 冷端只解码、核对、签名；不查询链上状态。
- 无法完整解码的请求禁止签名；TRON 必须提供并校验 `txID`。
- 私钥、助记词、种子不进入日志、剪贴板、明文文件。
- 导入私钥以字节驻留，随载荷加密，锁定时清零。
- 观察端可联网，但不持有私钥。

## 8. 构建与验收

```bash
./gradlew :shared:core:test
./gradlew :app-cold:assembleDebug :app-cold:verifyNoInternetPermission
./gradlew :app-watch:assembleDebug :app-watch:testDebugUnitTest
```

冷端 APK 权限应仅为：

```text
android.permission.CAMERA
android.permission.USE_BIOMETRIC
android.permission.USE_FINGERPRINT
org.gapvault.cold.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION
```

## 9. 最近状态

- 多链账户、私钥导入、EVM/TRON 交易闭环、观察端链页已接入。
- 私钥导入覆盖 secp256k1 与 Ed25519 常见格式，包括 Solana 64 字节 Base58 与 JSON 数组。
- TON V4R2、Solana、Cosmos、XRP 的原生转账离线签名、余额查询与广播已实现。
- 真机 23090RA98C 已通过四链冷端签名与四节点 RPC 仪器测试。
- 真机已验证三级钱包管理、地址添加与元数据编辑、重启持久化、私钥钱包单地址；9 项仪器测试覆盖自动匹配、索引不复用与未知交易确认闸门。
- 冷端相机扫码与双机二维码传输需要两台设备。
- WalletConnect 与 TON Connect 已完成真机联调，覆盖 EVM `personal_sign` 与 TON `sendTransaction`。
- TRON 观察端已支持待打包池交易拉取、按 APY 排序的前十超级代表与 TronScan 名称、TRX 代理金额、按链上代理记录一键回收；dApp 页合并为单一扫码入口。
- 观察端网络层启用 gzip、连接复用与 429 退避；TRON 待签交易改为账户接口一次取回并与待打包池求交；EVM/TRON 代币余额、代理明细与 Esplora 查询并行化。
- 2026-12-04：链图标统一为圆形徽标并补齐全部链与 20 条 EVM 网络（`docs/chain-icons.md`）；观察端选择器从链改为网络，EVM 各网络独立 RPC/符号/代币/chainId；钱包选择改为卡片并移除冷端钱包页重复网络下拉；BTC 种子派生（BIP84）；主页新增一键导出二维码（Viewer 措辞统一）；多签创建向导极简化；CI 修复（移除 setup-android、gradlew 可执行位）。
- 2026-12-04（第二轮）：观察端主页改网络卡片三级导航（卡片 → 选钱包/地址 → 详情操作页），BTC 独立地址获得与钱包同构的标签详情页（Esplora 单地址余额/收款/活动），EVM 家族按具体网络显示名称与图标；冷端导出/派生成功不再弹 Notice，钱包列表改单钱包大卡（卡内含选择地址/钱包详情），非 BTC 网络补「添加钱包」入口；两端系统返回逐级回退不再退出（嵌套页 BackHandler + Tab 级回首页）。观察端真机走查通过；冷端走查待库密码。
- 2026-12-04（第三轮）：修复种子改名丢失 BIP-39 passphrase、删除种子未校验单签钱包、保险库备份无法恢复、dApp 签名 passphrase 未贯通、PSBT 匹配阻塞主线程；默认 60 秒无操作锁定；passphrase 输入改为可清零字符数组；CI 发布 release 构建产物；观察端合并签名要求存在未签名基线。
