# 安全复审报告

- 日期：2026-11-28
- 范围：多链账户派生、私钥导入/导出、EVM 与 TRON 交易链路、观察端节点配置
- 性质：内部自审，不替代第三方安全审计
- 结论：未发现可直接导致私钥外泄的实现缺陷；发现并修复 1 项高危展示与签名分离问题；仍有若干中风险残余项。

## 1. 复审对象

| 模块 | 文件 |
|---|---|
| 多链派生与地址编码 | `shared/core/.../chain/*` |
| 私钥格式解析 | `shared/core/.../chain/PrivateKeyFormats.kt` |
| TRON 原始交易校验 | `shared/core/.../tron/TronRawTransaction.kt` |
| dApp 签名载荷 | `shared/core/.../dapp/DappSignPayload.kt` |
| 导出协议 | `shared/core/.../watch/WatchExport.kt` |
| 冷端保险库 | `app-cold/.../vault/VaultStore.kt`、`VaultSession.kt` |
| 冷端签名与界面 | `app-cold/.../ColdViewModel.kt`、`ui/SignScreen.kt`、`ui/WalletHubScreen.kt` |
| 观察端交易链路 | `app-watch/.../WatchViewModel.kt`、`dapp/EvmRpc.kt`、`dapp/TronRpc.kt` |

## 2. 威胁模型

1. 恶意二维码：观察端或攻击者构造请求，诱导冷端签名。
2. 恶意观察端：展示内容与签名对象不一致，或伪造余额、nonce、手续费。
3. 供应链：恶意依赖或构建产物。
4. 设备丢失：离线设备被他人取得。
5. 内存取证：解锁期间读取进程内存。
6. 误操作：地址、金额、链选择错误。

不在范围：拆机读取、系统级恶意软件、屏幕或摄像头劫持、供应链投毒、物理胁迫。

## 3. 检查项与结论

| 编号 | 检查项 | 结论 | 说明 |
|---|---|---|---|
| A-01 | 冷端是否声明 `INTERNET` | 通过 | 构建期 `verifyNoInternetPermission` 扫描合并清单 |
| A-02 | 私钥是否进入日志、剪贴板、明文文件 | 通过 | 导入私钥仅在内存字节与加密载荷中出现；界面掩码输入 |
| A-03 | 私钥导入长度与曲线校验 | 通过 | 32/64 字节严格校验；64 字节校验公钥部分；secp256k1 校验曲线阶 |
| A-04 | 私钥锁定时清零 | 通过 | `KeyRecord.zeroize` 在锁定与删除时执行 |
| A-05 | 导出的载荷是否含私钥 | 通过 | `GVW1` 仅含公钥、地址、路径与名称 |
| A-06 | dApp 请求是否完整解码后才可签名 | 通过 | `DappDecoder.canSign` 与 `DappSignPayload.parse` 双重闸门 |
| A-07 | EVM 地址是否与签名密钥一致 | 通过 | 冷端比较请求 `from` 与本地派生地址 |
| A-08 | TRON 展示内容与签名字节是否一致 | 已修复 | 见 F-01 |
| A-09 | TRON 交易 ID 校验 | 通过 | 必须提供 `txID`，冷端校验 `SHA-256(raw_data_hex)` |
| A-10 | 观察端是否持有私钥 | 通过 | 观察端只保存公钥、地址与签名结果 |
| A-11 | 节点地址是否限制 HTTPS | 通过 | Esplora、EVM、TRON 均要求 `https://` |
| A-12 | 交易广播前是否完成签名校验 | 部分 | 依赖冷端签名结果；观察端不验证签名数学正确性 |
| A-13 | 依赖许可证 | 通过 | 未引入 GPL；BouncyCastle 为 MIT 风格 |

## 4. 发现

### F-01 高危（已修复）：TRON 展示数据与签名字节可能分离

- 现象：冷端签名对象为 `raw_data_hex`，但界面字段来自同一 JSON 中的 `raw_data`。恶意观察端可展示正常转账，同时提交另一份 `raw_data_hex`。
- 修复：新增 `TronRawTransaction` 最小 protobuf 解码器，只接受 `TransferContract` 与 `TriggerSmartContract`；逐字段比较 `owner_address`、`to_address`/`contract_address`、`amount`/`call_value`、`data`、`expiration`、`timestamp`、`fee_limit`、`ref_block_*`。出现未知字段、多合约或类型不支持时拒绝。
- 残余：只覆盖上述两类合约；TRC-10、质押、投票、权限变更等交易会被拒绝，不会盲签。

### F-02 中危：`GVW1` 导出二维码无来源认证

- 现象：观察端扫码导入的地址与公钥没有冷端签名，攻击者可替换二维码。
- 影响：观察端可能展示攻击者地址，冷端签名时会因地址不匹配拒绝 EVM/TRON 请求；BTC PSBT 最终仍需冷端核对输出。
- 建议：导入后与冷端屏幕逐字核对地址；后续为导出载荷增加冷端签名或短指纹。

### F-03 中危：观察端节点可伪造余额、nonce 与手续费

- 现象：EVM/TRON 余额、nonce、gas、手续费均由观察端节点提供。
- 影响：可能导致交易失败、费用异常或 nonce 冲突；冷端仅核对交易字段与地址，不判断业务合理性。
- 建议：使用可信 RPC；大额交易前在独立渠道核对余额与费用。

### F-04 中危：TON 合约地址未计算

- 现象：TON 仅展示 Ed25519 公钥，未计算 V4R2 StateInit 地址。
- 影响：无法直接收款或核对地址；不会导致错误签名，因为 TON 签名未接入。
- 建议：实现 Cell/BOC 与 StateInit 哈希后再开放 TON 地址与签名。

### F-05 低危：导入私钥不要求二次认证

- 现象：保险库已解锁时可直接导入私钥。
- 影响：已解锁会话可增加密钥；不会导出私钥。
- 建议：后续将导入私钥纳入敏感操作二次认证。

### F-06 低危：TRON 资源与带宽未估算

- 现象：观察端不计算能量、带宽与燃烧费用。
- 影响：TRC-20 转账可能因资源不足失败或燃烧 TRX。
- 建议：广播前展示 `fee_limit`，并在观察端提示资源状态。

### F-07 中危（已修复）：PSBT `non_witness_utxo` 未校验前序交易 ID

- 现象：`PsbtDecoder` 接受 PSBT 自带的 `non_witness_utxo`，不校验其 txid 与输入引用的 prevout 一致。
- 影响：恶意观察端可伪造前序交易；legacy P2SH 输入的 sighash 不提交金额，展示金额与手续费可被操纵。
- 修复：解码层解析未签名交易的每个 prevout txid，与 `non_witness_utxo` 的双重 SHA-256 交易 ID 逐字节比对，不一致直接拒绝；同时拒绝 PSBT 键重复。

### F-08 低危（已修复）：保险库写入存在丢库窗口

- 现象：`VaultStore.write` 先删除目标文件再重命名，两步之间崩溃丢失保险库。
- 修复：优先直接重命名（Android rename(2) 原子替换），失败才回退先删后移。

### F-09 流程（已修复）：冷端单测未进 CI

- 修复：CI 增补 `:app-cold:testDebugUnitTest`。

## 5. 残余风险

1. 未做第三方审计。
2. 冷端未在真机完成 EVM/TRON 端到端测试。
3. 观察端未验证签名结果的数学正确性，只依赖冷端流程。
4. WalletConnect 未做实机联调。
5. TON、Solana、Cosmos、XRP、NEAR、Sui、Aptos、Filecoin、CKB 未接入签名，只有地址。
6. Cardano 企业地址不含质押部分；Substrate 使用 Ed25519 SS58 前缀 42，均非通用钱包默认地址。
7. 可复现构建未实现，无法完全排除构建链篡改。

## 6. 验证

```bash
./gradlew :shared:core:test
./gradlew :app-cold:assembleDebug :app-cold:verifyNoInternetPermission
./gradlew :app-watch:assembleDebug :app-watch:testDebugUnitTest
```

新增测试：

- `ChainAccountTest`：SLIP-0010 官方向量、EVM 已知地址、各链地址格式、私钥导入与非法输入。
- `TronRawTransactionTest`：TRON protobuf 解析、字段一致性与不一致拒绝。
- `WatchExportTest`：链账户与独立账户往返、旧格式兼容。

## 7. 结论

本轮修复了 TRON 展示与签名分离的高危问题，私钥导入路径具备格式校验、加密保存与清零。观察端节点与导出二维码仍存在信任假设。
