# 链优先级：热门、可搁置与门罗专项

判断依据：2026-11 市值与钱包实际需求（CoinMarketCap 100、altstation 快照，11 月 20–28 日），叠加本项目实现成本。市值不是唯一标准，但能反映用户「会不会真的往里放钱」。

## 1. 分层结论

### Tier S — 必须闭环且已闭环（12）

| 链 | 市值（2026-11） | 状态 | 备注 |
|---|---|---|---|
| BTC | $1.20T | 闭环 | 多签 PSBT 是核心卖点 |
| EVM（ETH/BNB/Base/Arbitrum/Polygon/AVAX/HYPE…） | ETH $204B / BNB $72B | 闭环 | 一套适配器覆盖全部 EVM 链 |
| XRP | $59B | 闭环 | |
| SOL | $42B | 闭环 | 缺 Versioned Tx / Squads |
| TRX | $29B | 闭环 | 支持权限多签与资源质押 |
| ZEC | $12.3B | **半闭环** | 仅透明 t1；隐私卖点在屏蔽池，见 §3 |
| DOGE | $8.9B | 闭环 | |
| XMR | $8.3–9.4B | **未闭环** | 见 §4 专项 |
| ADA | $5.5B | 未闭环 | 成本最高，需战略决策 |
| XLM | $4.4B | 只读地址 | XDR 工作量中等 |
| BCH | $4.2B | 闭环 | |
| LTC | $3.4B | 闭环 | |

### Tier A — 值得投入，按成本排序（5）

| 链 | 市值 | 现状 | 补齐成本 |
|---|---|---|---|
| NEAR | $3.9B | 余额已通 | 中：borsh + SignedTransaction 解码 |
| TON | $2.8B | 闭环 | 缺 ton_proof |
| SUI | $2.7B | 余额已通 | 中大：BCS + gRPC 广播（JSON-RPC 已弃用） |
| HBAR | $2.2B | 目录占位 | 中：protobuf + ECDSA，但散户钱包需求低 |
| ATOM | $0.69B | 闭环（仅 uatom） | 小：denom/chain-id 参数化 |

### Tier B — 顺手可做（3）

APT（$0.53B）、FIL（$0.48B）、DOT（$1.2B）。其中 DOT 需要 sr25519（Schnorrkel），成本远高于市值对应的需求，建议排在最后。

### Tier C — 直接搁置（不投入、不加功能）

| 链 | 理由 |
|---|---|
| CKB | 市值与钱包需求都小，Molecule 序列化成本高 |
| Waves / Keeper | 生态边缘化，目前只有扫码展示 |
| Cardano | 市值不低（$5.5B），但 Ed25519-BIP32 + CBOR + 质押证书是独立密码学项目，见 §5 决策 |

## 2. 处理原则

1. **热门链要么闭环要么明确标注**：目录里不出现「能点进去但什么都不能做」的链。对 Tier B/C 的链，网络选择器标记为只读或直接隐藏。
2. **冷门链不删代码，只冻结**：地址派生与导入保留，避免用户已导出的观察地址失效；但不再投入新功能。
3. **隐私币单独评估**：ZEC 与 XMR 的用户是奔着隐私来的，透明交易/只能看地址等于没做。

## 3. Zcash 的隐形缺口

ZEC 目前「闭环」只对透明地址成立。2026 年 ZEC 的市值上涨几乎全部来自 shielded 叙事，而本项目：

- 不支持 t→z、z→z、z→t 的屏蔽池交易；
- 不支持 Orchard / Sapling 密钥与 note 管理；
- 冷端无法解析 shielded 交易。

已实现（2026-11-29）：ZIP-316 统一地址解析（Bech32m + F4Jumble + TLV，官方 librustzcash 向量验证），可识别 UA 中的透明 / Sapling / Orchard 接收者；**付款到「含透明接收者的 UA」已可用**，会明确提示资金以透明方式到账。纯屏蔽地址（zs1、仅屏蔽 UA）在观察端被拒绝并说明原因。

补齐 Orchard 签名（Halo 2）在 Kotlin 中相当于重写一个证明系统，不建议做；若必须，唯一现实路径是引入 librustzcash 的 Rust JNI（需 NDK + 供应链评估），属独立立项。**现实定位：ZEC 作为透明地址钱包，并对统一地址做透明收款。**

## 4. 门罗专项（XMR）

### 4.1 现状

- 支持：官方 25 词导入 → spend key → view key 派生 → 主地址展示 → 官方 25 词导出（二次认证）。
- 已加固（2026-11-29）：地址前缀 / 校验和 / 类型 / 网络严格校验（`MoneroAddress`），观察端手填地址不再只看长度；view key 以 hex 导出（二次认证 + 二维码），可直接在官方钱包导入为 view-only 钱包；子地址派生（`MoneroSubaddress`）通过 6 组官方向量（账户 0/1 × 索引 0/1/2）。
- 不支持：余额、交易历史、转账、签名、子地址（派生公式待 P1 完成）。

### 4.2 目标架构

门罗与 BTC 不同，余额必须靠 **view key 扫描**，签名需要 **环签名（CLSAG）**，交易体积 2–10KB。因此沿用「冷端只签名、观察端联网」的模型，但观察端需要链数据来源：

```text
观察端：view key + monero-wallet-rpc / monero-lws（用户自建或可信节点）
        → 余额、交易历史、构造 unsigned_monero_tx
冷端：  解析 unsigned_monero_tx → 逐项核对收款人/金额/手续费/环成员
        → CLSAG 签名 → signed_monero_tx（多帧二维码回传）
观察端：submit_transfer 广播
```

不自研扫描器：在 Kotlin 里重写输出扫描 + RingCT 金额解码是数周工作量且极易出错；`monero-lws` 只暴露 view key 即可提供余额与历史。

### 4.3 分阶段

| 阶段 | 内容 | 验收标准 | 预估 |
|---|---|---|---|
| P1 密钥与地址层 | 严格地址编解码（前缀/校验和/类型）✅、view key 导出 ✅、子地址派生 ✅（6 组官方向量）、集成地址拒绝 ✅ | 与官方钱包对同一 25 词的地址、子地址、view key 完全一致 | 1–2 周 |
| P2 余额与历史 | 接入 monero-lws / monero-wallet-rpc（HTTPS，可配置），view key 只读查询 ✅（默认公共实例，可改自建） | 测试钱包余额、交易列表与官方 GUI 一致 | 2–3 周 |
| P3 冷端签名 | ①②③④ | 解析 unsigned_monero_tx、核对页、CLSAG 签名、多帧 QR 回传 | stagenet 上签名交易被 `submit_transfer` 接受并确认 | 3–5 周 |
| P4 加固 | key image 导出、子地址扫描、view tag、手续费优先级 | 与官方钱包逐笔对账无差异 | 1–2 周 |

P1 完成后即可对外宣称「门罗地址与备份兼容官方钱包」；P2 完成才算「能看余额」；P3 完成才算闭环。

P3 拆分与现状：

1. ✅ 共识交易解析（`MoneroTxParser`）：版本/解锁高度、输入环（key image + 环大小）、输出公钥、手续费、RingCT 类型、tx public key、payment id；以真实主网交易 c006f282… 与 monerod `decode_as_json` 逐字段对照验证。仅覆盖完整交易，不含 prunable 尾部校验。
2. ⬜ `unsigned_monero_tx`（wallet2 序列化）解析：这是冷端签名真正的输入格式，含 tx_construction_data 与 transfer_details，需要按 boost 序列化逐版本实现，且样本稀少。
3. ⬜ 核对页：收款人、金额、手续费、环成员数量、找零。
4. ⬜ CLSAG 签名与多帧二维码回传；stagenet 端到端验证。

### 4.4 风险

- **二维码带宽**：unsigned/signed tx 2–10KB，必须多帧动画二维码；现有 bcur 已支持，但需要实测扫描稳定性。
- **信任边界**：观察端持有 view key 即可看到全部收支，这是设计使然；需在 UI 明示。
- **合规**：部分交易所下架隐私币，分发渠道可能受限；README 需说明用途与合规责任。

## 5. Cardano 决策建议

ADA 市值 $5.5B，但闭环需要：

1. Ed25519-BIP32（Icarus）派生 —— 与现有 SLIP-0010 不同；
2. CBOR 交易与多资产输出；
3. 质押证书、DRep 委托；
4. 冷端 UTXO 与证书核对页。

工作量约等于门罗 P1–P3。建议：**要么立项 1–2 个月，要么明确不做**，不要停在「企业地址只读」这种半成品状态。
