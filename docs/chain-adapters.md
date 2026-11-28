# 链特有功能扩展说明

## 结论

可以支持，但链特有功能不应进入签名核心。冷端只负责“解析、核对、签名”，业务逻辑与链上查询由观察端和链适配器承担。

## 能力归属

| 功能 | 实现位置 | 冷端职责 |
|---|---|---|
| TRON 原生多签 | TRON 适配器 + 权限模型 | 解析 owner/active permission、阈值、权重，核对后签自己份额 |
| TRON 能量/带宽质押 | TRON 适配器（`FreezeBalanceV2`、`DelegateResource`） | 解码合约类型与参数，展示资源类型、数量、接收方，签名 |
| EVM 合约质押（Lido、Rocket Pool、EigenLayer、BSC 等） | EVM 适配器 + ABI 解码 | 解码 method、参数、授权额度、spender，展示后签名 |
| ETH 信标链存款 | 需要 BLS12-381 签名 | 当前不支持，需单独管理验证者密钥 |

## TRON 原生多签

TRON 多签属于账户权限模型，不是脚本多签。

- 账户包含 `owner` 与多个 `active` 权限。
- 每个权限包含阈值 `threshold` 与加权公钥列表。
- 交易为 protobuf 结构，`txID = sha256(raw_data)`，多个签名追加在 `signature` 列表。
- 权限变更交易 `AccountPermissionUpdate` 属高危操作。

离线签名的可行路径：

1. 观察端构造未签名 TRON 交易，编码为二维码。
2. 冷端解析 `raw_data.contract`，识别合约类型与参数。
3. 冷端核对权限 ID、阈值、操作内容、手续费上限、过期时间、memo。
4. 冷端签名并返回签名二维码。
5. 观察端收集足够签名后广播。

需要新增 TRON 适配器与独立 UR 类型，不能复用 `crypto-psbt`。OneKey 已定义 `tron-sign-request` / `tron-signature`，可作为协议参考。

## TRON 能量与质押

以下均为协议层交易类型，不是智能合约：

- `FreezeBalanceV2`：冻结 TRX 获取能量或带宽。
- `UnfreezeBalanceV2`：解冻。
- `DelegateResource`：将资源代理给其他地址。
- `UnDelegateResource`：取消代理。
- `WithdrawExpireUnfreeze`：提取到期解冻资金。

冷端需要展示：资源类型、冻结数量、接收地址、锁定期、手续费上限。能量与带宽估算由观察端完成，冷端只核对上限。

## EVM 质押分类

| 类型 | 机制 | 冷端要求 |
|---|---|---|
| 流动性质押（Lido 等） | ERC-20 `approve` + 合约 `submit`/`deposit` | ABI 解码，展示 spender、授权额度、最小接收量 |
| 再质押（EigenLayer 等） | 合约调用 + 策略授权 | ABI 解码，展示 operator、策略、金额 |
| 交易所/托管质押 | 平台内部记账 | 不属于自托管冷签范围 |
| ETH 信标链存款 | 存款合约 + BLS12-381 签名 | 需 BLS 密钥管理与签名，当前不支持 |

ETH 信标链存款参数为 48 字节验证者公钥、32 字节提款凭证、96 字节 BLS 签名。BLS 与 secp256k1 不同，不能由现有 ECDSA 签名路径完成。

## 适配器接口

```kotlin
interface ChainAdapter {
    fun decode(request: UrPacket): TxIntent
    fun sign(intent: TxIntent, key: PrivateKey): UrPacket
}

data class TxIntent(
    val chain: String,
    val type: TxType,
    val from: String,
    val to: String?,
    val amount: String?,
    val method: String?,
    val params: Map<String, String>,
    val feeLimit: String?,
    val permissions: List<PermissionInfo>?,
    val riskFlags: Set<RiskFlag>
)
```

约束：

- 冷端不查询链上状态。
- 所有业务参数由观察端提供，冷端只做一致性与上限校验。
- 无法完整解码的合约调用默认拒绝，不允许盲签。
- 权限变更、无限授权、陌生 spender 列为高危，需二次确认或直接拒绝。

## 实施优先级

1. EVM 适配器与 ABI 解码，覆盖合约质押、授权、撤销授权。
2. TRON 能量与资源质押。
3. TRON 原生多签。
4. ETH 信标链存款（BLS）。

前两项可复用现有 UR 框架；TRON 需新增 protobuf 解析与独立 UR 类型；BLS 需新增密码学模块。
