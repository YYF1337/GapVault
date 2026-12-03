# 链适配器能力清单

## 1. 范围

本文覆盖项目计划支持的全部链，按原生能力、合约能力、签名密码学要求分类。冷端只负责解析、核对、签名；交易构造、状态查询、广播由观察端承担。

支持等级：

| 等级 | 含义 |
|---|---|
| A | 协议层原生支持，冷端可直接解析并签名 |
| B | 通过链上合约或程序实现，冷端需 ABI/指令解码 |
| C | 需要额外密码学模块（如 BLS）或专用硬件 |
| D | 暂不支持，仅展示地址 |

## 2. 通用模型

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

冷端约束：

- 不查询链上状态，不计算收益，不判断业务合理性。
- 所有参数由观察端提供，冷端做一致性与上限校验。
- 格式无效、完整性校验失败或无法确认签名账户时拒绝签名。
- 结构有效但操作未知的调用进入独立风险页，完整展示原始数据并要求勾选确认；不得猜测交易类型。
- 权限变更、无限授权、陌生合约、陌生 spender 列为高危。

## 3. 能力总表

| 链 | 原生多签 | 质押/资源 | 治理 | 代币标准 | 等级 |
|---|---|---|---|---|---|
| BTC 系 | 脚本多签 | 无 | 无 | BRC-20、Ordinals、Runes | A |
| EVM/L2 | 无原生，Safe 合约 | 信标存款（BLS）、合约质押 | 合约治理 | ERC-20/721/1155、ERC-4337 | A/B/C |
| TRON | 权限模型 | 冻结、能量、带宽、代理 | SR 投票、提案 | TRC-10/20/721 | A |
| Cosmos | 原生多签账户 | 委托、赎回、转委托 | 提案投票、Group | IBC 资产、CW20 | A |
| Solana | 无原生，Squads 程序 | 原生 Stake Program | 程序治理 | SPL Token、Token-2022 | B |
| Substrate | `pallet_multisig` | 提名、验证、提名池 | Referenda、Conviction Voting | Assets、NFT | A |
| Cardano | 原生脚本多签 | 委托质押 | DRep、SPO、宪法委员会 | 原生资产、Plutus | A |
| Sui | 原生多签公钥 | 质押池 | 链上治理 | Coin、NFT、对象 | A |
| Aptos | 框架多签账户 | 委托池 | 链上治理 | Coin、FA | A |
| XRP | SignerList | 无原生质押 | 无 | 信任线、MPT、NFT | A |
| TON | 合约钱包多签 | 提名池、流动性质押 | 验证者选举 | Jetton、NFT | B |
| CKB | 锁脚本多签 | Nervos DAO | 无 | UDT、Spore | B |
| Filecoin | 多签 Actor | 存储抵押、质押 | 无 | FIL、FVM 合约 | A |
| NEAR | 合约多签 | 原生质押 | 链上治理 | NEP-141/171 | B |

### 3.1 当前实现状态

| 链 | 地址派生 | 私钥导入 | 余额 | 转账 | 冷端签名 | 说明 |
|---|---|---|---|---|---|---|
| BTC 多签 | 是 | 单钥 P2WPKH/P2PKH | 是 | 是 | 是 | 单钥导入不进入多签流程 |
| Litecoin | 是 | hex/WIF | 是 | P2PKH/P2WPKH | 是 | Esplora 查询与广播 |
| Dogecoin | 是 | hex/WIF | 是 | P2PKH | 是 | BlockCypher 查询与广播 |
| Bitcoin Cash | 是 | hex/WIF | 是 | P2PKH + forkid | 是 | Blockchair 查询与广播 |
| Zcash | 是 | hex/WIF | 是 | 透明 t1 + UA 透明接收者 | 是 | v5 + ZIP-244；ZIP-316 UA 解析；屏蔽池不支持 |
| EVM | 是 | hex/WIF | 是 | 原生、ERC-20/721/1155 | 是 | EIP-155/1559 |
| TRON | 是 | hex/WIF | 是 | TRX、TRC-20 | 是 | 必须校验 `txID` |
| Cosmos | 是 | hex/WIF | 是 | `MsgSend`（uatom） | 是 | SIGN_MODE_DIRECT，签名前严格解码 |
| XRP | 是 | hex/WIF | 是 | Payment（XRP） | 是 | 冷端按字段重建，DER 签名 |
| Solana | 是 | 32/64 字节、Base58、JSON 数组 | 是 | System 转账 | 是 | 仅单签名单指令 |
| TON | 是 | 32/64 字节 | 是 | V4R2 外部消息 | 是 | 首次转账附带 StateInit |
| NEAR | 是 | 32/64 字节 | 是 | 否 | 否 | 余额只读，view_account |
| Sui | 是 | 32/64 字节 | 是 | 否 | 否 | 余额只读，GraphQL |
| Aptos | 是 | 32/64 字节 | 是 | 否 | 否 | 余额只读，CoinStore 资源 |
| Filecoin | 是 | hex/WIF | 否 | 否 | 否 | f1 地址 |
| CKB | 是 | hex/WIF | 否 | 否 | 否 | bech32m |
| Cardano | 否 | 32/64 字节 | 否 | 否 | 否 | 企业地址 |
| Substrate | 否 | 32/64 字节 | 否 | 否 | 否 | Ed25519 SS58 |

未实现签名与广播的链只能作为只读地址使用，冷端不构造、不签名。

## 4. BTC 系

覆盖 BTC、LTC、DOGE、BCH、DASH、ZEC（透明地址）、GRS、DGB、VTC 等。

当前冷端已支持 LTC、DOGE、BCH、ZEC 透明地址的原生转账。ZEC 使用 v5 交易格式与 ZIP-244 签名摘要，主网分支 ID 为 NU7 的 `0x77190AD9`；v4 交易已停用，shielded 地址不在支持范围。

原生能力：

- P2SH / P2WSH 脚本多签，`sortedmulti`。
- 时间锁：`OP_CLTV`、`OP_CSV`。
- PSBT v0/v2，RBF、CPFP。
- Taproot：Schnorr、MuSig2、Tapscript。
- Miniscript 策略描述。
- UTXO 选择与找零管理。

种子派生：BTC 自 2026-12 起走 BIP84 `m/84'/0'/0'/0/0`（P2WPKH bc1q），冷端钱包列表直接展示种子账户并可派生/命名/导出到查看端；转账仍由多签/单签钱包的 PSBT 流负责，种子账户不参与通用请求签名。

冷端解析重点：

- 输入来源、输出地址、找零归属、手续费率。
- 多签阈值、共同签名方指纹、redeem/witness script。
- 时间锁高度与序列号。
- Ordinals/BRC-20 等携带数据的输出，需识别并提示。

参考项目：

- BDK、Bitcoin Core、rust-bitcoin、miniscript。
- Sparrow、BlueWallet、Nunchuk、Electrum。
- bitcoinjs-lib、bitcoinj。

## 5. EVM 与 Layer2

覆盖 ETH、BSC、Polygon、Arbitrum、Optimism、Base 及所有 EVM 兼容链。

原生能力：

- EOA 单签，无协议层多签。
- EIP-712 结构化签名、Personal Sign。
- ERC-20 / 721 / 1155、Permit2。
- ERC-4337 账户抽象、EIP-7702 委托。
- 合约调用、批量交易、多签钱包 Safe。

质押与治理：

- 信标链存款：32 ETH、48 字节验证者公钥、32 字节提款凭证、96 字节 BLS 签名。等级 C。
- 流动性质押：Lido、Rocket Pool 等合约调用。等级 B。
- 再质押：EigenLayer 策略与 operator 授权。等级 B。
- DAO 治理：Governor 合约、Safe 模块、Snapshot 链下签名。

冷端解析重点：

- `chainId`、`to`、`value`、`data`、`nonce`、`gas`、`maxFeePerGas`。
- method selector 与 ABI 参数。
- ERC-20 `approve` 的 spender 与额度；无限授权告警。
- Safe 交易的目标、值、操作类型、nonce。
- EIP-712 domain 与 message 全字段。

参考项目：

- ethers.js、viem、web3.js。
- Safe{Wallet}、Rabby、MetaMask。
- Lido、Rocket Pool、EigenLayer 合约与 SDK。

## 6. TRON

原生能力：

- 账户权限模型：`owner`、`witness`、最多 8 个 `active` 权限。
- 每个权限包含阈值与加权地址列表，签名权重之和达到阈值即有效。
- 多签交易在 `signature` 列表追加签名，`txID = sha256(raw_data)`。
- 权限更新 `AccountPermissionUpdate`，燃烧 100 TRX；多签交易额外 1 TRX。

资源与质押：

- `FreezeBalanceV2`：冻结 TRX 获取能量或带宽。
- `UnfreezeBalanceV2`、`WithdrawExpireUnfreeze`、`CancelAllUnfreezeV2`。
- `DelegateResource`、`UnDelegateResource`：资源代理。
- `VoteWitness`：为超级代表投票。
- `ProposalCreate`、`ProposalApprove`：治理提案。

代币与合约：

- TRC-10、TRC-20、TRC-721。
- `TriggerSmartContract` 调用合约，需解码 ABI 与能量上限。

冷端解析重点：

- `permission_id`、阈值、签名权重。
- 合约类型 ID 与参数；未知类型拒绝。
- 冻结数量、资源类型、接收地址、锁定期。
- `fee_limit`、`expiration`、`memo`。

参考项目：

- tronprotocol/java-tron、tronweb、tronpy、wallet-cli。
- TronLink、TronScan 文档。

## 7. Cosmos

原生能力：

- 原生多签账户：`LegacyAminoPubKey` + threshold，公钥集合生成多签地址。
- 签名顺序需与公钥顺序一致。
- `x/authz`：通用授权、转账授权、质押授权。
- `x/feegrant`：代付手续费。
- `x/group`：链上组账户、加权投票、提案执行。

质押与治理：

- `MsgDelegate`、`MsgUndelegate`、`MsgBeginRedelegate`。
- `MsgVote`、`MsgSubmitProposal`、`MsgDeposit`。
- IBC `MsgTransfer`。
- 流动性质押模块。

冷端解析重点：

- chain-id、账户序号、gas、fee、memo。
- 多签公钥顺序与阈值。
- authz 的 granter、grantee、授权类型、额度、过期时间。
- 治理提案 ID 与投票选项。

当前实现：

- 观察端读取 chain-id、account_number、sequence，构造 `MsgSend`、AuthInfo 与 Fee。
- 冷端严格解码 protobuf，拒绝未知字段、重复字段、代付手续费与非 `uatom` denom。
- 签名摘要为 SHA-256(SignDoc)，输出 64 字节 r||s，观察端广播 TxRaw。

参考项目：

- cosmos-sdk、cosmjs、Keplr、Leap、Cosmostation。

## 8. Solana

原生能力：

- 无协议层账户多签；多签由 Squads 等程序实现。
- 原生 Stake Program：委托、拆分、合并、提取。
- SPL Token、Token-2022。
- Durable Nonce、Versioned Transaction、Address Lookup Table。

多签与治理：

- Squads v4：角色、消费限额、时间锁、子账户。
- SPL Governance / Realms：代币投票与金库执行。

冷端解析重点：

- 指令 program id、账户列表、数据。
- 转账目标、金额、mint。
- 质押账户、验证者 vote account、授权方。
- 多签提案索引、阈值、时间锁。
- 无法解码的指令拒绝。

当前实现：

- 观察端构造 legacy Message：单付款方、单 System Program 转账、固定 5000 lamports 手续费。
- 冷端仅接受单签名、单指令、无多余数据的消息，核对付款方与本地地址后 Ed25519 签名。
- 观察端以 Base64 提交 `sendTransaction` 并广播。

参考项目：

- solana-labs/solana、solana-web3.js、@sqds/multisig。
- Phantom、Solflare、Squads。

## 9. Substrate

覆盖 DOT、KSM 及平行链。

原生能力：

- `pallet_multisig`：N-of-M 阈值调用，确定性地址。
- `pallet_proxy`：代理账户，支持 Any、NonTransfer、Governance、Staking、CancelProxy 等类型。
- `pallet_utility`：批量调用。
- `pallet_identity`、`pallet_vesting`。

质押与治理：

- `pallet_staking`：`bond`、`nominate`、`validate`、`chill`、`payout`。
- Nomination Pools：`join`、`bond_extra`、`unbond`、`withdraw`。
- OpenGov：`referenda`、`conviction_voting`、`preimage`、`scheduler`。
- Treasury 提案与支出。

冷端解析重点：

- extrinsic pallet、call、参数。
- 多签其他签名方、阈值、调用哈希。
- 代理类型与 real account。
- 质押金额、验证者列表、conviction 锁定期。

参考项目：

- paritytech/polkadot-sdk、polkadot-js/api。
- Polkadot Vault、Nova Wallet、SubWallet、PolkaSafe。

## 10. Cardano

原生能力：

- 原生脚本：多签、时间锁、签名条件组合。
- 原生资产与 NFT。
- Plutus 脚本。
- UTXO 模型，交易输入输出可预先核算。

质押与治理：

- 委托至 stake pool，无锁定期、无罚没。
- stake key 注册与质押凭证。
- Conway 治理：DRep 委托、治理行动、宪法委员会。

冷端解析重点：

- 输入输出、找零、手续费、TTL。
- 原生脚本哈希与签名者集合。
- 质押证书：注册、委托、撤销。
- 治理行动类型、锚点文档哈希、投票选项。

参考项目：

- IntersectMBO/cardano-node、cardano-serialization-lib、cardano-wallet。
- Eternl、Lace、MeshJS。

## 11. Sui

原生能力：

- 原生多签：`MultiSigPublicKey`，公钥权重与阈值，协议层验证。
- 对象模型，交易为 Programmable Transaction Block。
- 赞助交易、zkLogin。

质押与治理：

- `RequestAddStake` 至 `0x3::staking_pool`。
- `RequestWithdrawStake` 提取。
- 验证者质押与流动性质押协议。

冷端解析重点：

- 交易 digest、gas budget、gas price。
- 调用包地址、模块、函数、类型参数。
- 对象 ID、共享对象、可变对象。
- 多签公钥权重与阈值。

参考项目：

- MystenLabs/sui、sui-sdk、Sui Wallet、Suiet。

## 12. Aptos

原生能力：

- 框架多签账户 `0x1::multisig_account`，链上账户所有权与阈值。
- 单签账户与认证密钥轮换。
- Move 模块调用。

质押与治理：

- `0x1::delegation_pool` 委托池。
- `0x1::staking_proxy` 代理质押。
- 链上治理提案与投票。

冷端解析重点：

- 交易负载类型、函数、类型参数、参数。
- 多签账户地址、提案序号、阈值。
- 委托池地址、金额、锁定期。

参考项目：

- aptos-labs/aptos-core、aptos-sdk、Petra。

## 13. XRP Ledger

原生能力：

- `SignerListSet`：M-of-N 多签，权重与 quorum，最多 32 个签名者。
- 多签交易离线收集签名后合并提交。
- `EscrowCreate` / `EscrowFinish` / `EscrowCancel`。
- `PaymentChannelCreate` / `Claim` / `Fund`。
- 原生 DEX、AMM、NFT、Check、DID、凭证。

冷端解析重点：

- `TransactionType`、`Account`、`Fee`、`Sequence`、`LastLedgerSequence`。
- SignerList 的 quorum 与 SignerEntry 权重。
- Escrow 条件、到期时间、目标地址。
- 支付通道金额与过期时间。

当前实现：

- 观察端读取 Sequence、当前账本与 open ledger 手续费，构造 Payment 参数。
- 冷端校验地址、金额、LastLedgerSequence 与可选 DestinationTag，按规范序列化后 DER 签名。
- 观察端通过 `submit` 广播 tx_blob。

参考项目：

- XRPLF/rippled、xrpl.js、Xaman、XRPL Ledger。

## 14. TON

原生能力：

- 钱包合约 v4/v5，多签由合约实现。
- Jetton、NFT、DNS。
- TON Connect 会话。

质押：

- 提名池合约，最低门槛与验证周期。
- 流动性质押协议（Tonstakers、bemo、Hipo）。
- 验证者选举与罚没。

冷端解析重点：

- 目标地址、金额、bounce 标志、payload。
- Jetton 转账的目标、数量、forward payload。
- 质押池地址、周期、提取请求。

当前实现：

- 冷端实现 Cell/BOC 编解码与期望哈希，按官方 V4R2 code 计算 StateInit 与 `UQ` 地址。
- 转账体包含 subwallet、validUntil、seqno、op=0、mode=1 与内部消息；seqno 0 时 validUntil 固定为 `0xFFFFFFFF`。
- 观察端读取 `getAddressInformation`/`getWalletInformation` 判断部署状态与 seqno，广播 `sendBocReturnHash`。

参考项目：

- ton-blockchain/ton、ton-core、Tonkeeper、tonstakers。

## 15. CKB

原生能力：

- 锁脚本多签，支持多公钥与阈值。
- Nervos DAO 存款与提取，补偿随 epoch 变化。
- UDT 代币、Spore 协议。

冷端解析重点：

- 输入输出、cell 容量、锁脚本参数。
- DAO 存款/提取的 witness 与 since。
- 多签脚本的阈值与公钥顺序。

参考项目：

- nervosnetwork/ckb、ckb-sdk、Neuron。

## 16. Filecoin

原生能力：

- 多签 Actor，支持提案、批准、执行。
- 归属与 vesting。
- 存储交易与抵押。

冷端解析重点：

- Actor 方法、提案序号、批准人。
- 转账目标、金额、方法参数。
- 存储交易条款与抵押。

参考项目：

- filecoin-project/lotus、builtin-actors、Glif。

## 17. NEAR

原生能力：

- 无原生多签账户，多签由合约实现。
- 访问密钥、Function Call Key。
- 原生质押动作 `Stake`、`Unstake`。

冷端解析重点：

- 接收方、金额、动作列表。
- 质押金额与验证者公钥。
- 合约调用方法、参数、附带的 NEAR。

参考项目：

- near/nearcore、near-api-js、MyNearWallet、Meteor。

## 18. 参考项目汇总

| 链 | 参考项目 | 用途 |
|---|---|---|
| BTC | BDK、Bitcoin Core、Sparrow、BlueWallet、Nunchuk | 描述符、PSBT、多签、UTXO |
| EVM | ethers.js、viem、Safe、Rabby、Lido、EigenLayer | ABI、EIP-712、合约质押、多签 |
| TRON | java-tron、tronweb、tronpy、TronLink | 权限模型、资源质押、交易解析 |
| Cosmos | cosmos-sdk、cosmjs、Keplr、Leap | 多签、authz、feegrant、group |
| Solana | solana-web3.js、Squads v4、Phantom | 指令解析、多签、质押 |
| Substrate | polkadot-sdk、polkadot-js、Polkadot Vault、PolkaSafe | 多签、代理、质押、治理 |
| Cardano | cardano-serialization-lib、cardano-wallet、Eternl | 原生脚本、质押、治理 |
| Sui | sui-sdk、Sui Wallet、Suiet | 多签、PTB、质押 |
| Aptos | aptos-sdk、Petra | 多签账户、委托池 |
| XRP | xrpl.js、rippled、Xaman | SignerList、Escrow、支付通道 |
| TON | ton-core、Tonkeeper、tonstakers | 钱包合约、提名池 |
| CKB | ckb-sdk、Neuron | 锁脚本、Nervos DAO |
| Filecoin | lotus、builtin-actors、Glif | 多签 Actor、存储抵押 |
| NEAR | near-api-js、MyNearWallet | 质押动作、合约调用 |

## 19. 实施顺序

| 阶段 | 内容 |
|---|---|
| P1 | EVM 适配器：EIP-712、ERC-20/721/1155、Safe、合约质押 |
| P2 | TRON 适配器：权限多签、资源质押、SR 投票 |
| P3 | Cosmos 适配器：原生多签、质押、治理、authz |
| P4 | Solana 适配器：Stake Program、Squads、SPL Token |
| P5 | Substrate 适配器：multisig、proxy、staking、OpenGov |
| P6 | Cardano、Sui、Aptos、XRP |
| P7 | TON、CKB、Filecoin、NEAR |

## 20. 安全边界

- 冷端不实现业务逻辑，不计算收益，不查询链上状态。
- 复杂合约调用优先完整解码；无法识别但结构有效时进入未知交易风险页，展示原始数据并需显式确认。
- 多签与权限变更需展示完整权限结构。
- 质押类交易需展示锁定期、提取条件、罚没风险。
- 无限授权、陌生 spender、陌生合约地址列为高危。
- 所有链的适配器需独立测试向量，覆盖正常、边界与恶意构造。
