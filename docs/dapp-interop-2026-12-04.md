# dApp 互联互通联调记录（2026-12-04）

真机：小米 23090RA98C / HyperOS / Android 16（`6DDQD6EY99RGWWQ8`）。
目标：在真机上跑通 WalletConnect v2 与 TON Connect 2.0 的「配对 → 提案 → 会话 → 请求 → 冷端签名 → 回传」链路。

## 1. 联调环境

| 组件 | 说明 |
|---|---|
| 观察端 | `app-watch` debug 构建，WalletConnect SDK 1.35.2 |
| 冷端 | `app-cold` debug 构建，真实保险库（seed index 0，Argon2id + Keystore） |
| TON dApp | 自写 Node 模拟器（`tweetnacl` + `https-proxy-agent`），直连 `bridge.tonapi.io` |
| WC dApp | 官方 `@walletconnect/sign-client` + `global-agent`，经本机代理连 relay |
| 冷端签名 | 仪器化测试直接调用 `VaultSession.signDapp`（真实保险库、真实派生与签名代码） |

网络限制（影响测试而非产品）：

- `relay.walletconnect.com`、`connect.ton.org` 在本网络被 DNS 污染/不可达；`bridge.tonapi.io`、`tonapi.io`、`toncenter.com` 直连可达。
- 本机代理（`127.0.0.1:7897`）可通 relay 与 `connect.ton.org`，但会中断 TON bridge 的 SSE 长连接，且不通 `tonapi.io`。
- 因此两条链路分开测：TON 直连、WC 走 `adb reverse` + 系统代理。

单设备限制：冷端签名页只接受摄像头输入（气隙设计），一台设备无法扫自己的屏幕。本轮用
「观察端转发二维码内容 → 冷端同一套 `VaultSession.signDapp` 代码签名 → 回执文本注入观察端粘贴框」
替代中间的一次物理扫码，其余全部走真实链路。

## 2. 验证结果

### TON Connect（闭环）

1. `tc://` 深链 → 提案对话框：dApp 名称 `Connect Demo Dapp with React UI`、域名、待绑定账户 `UQBH9pb…4nzM`。
2. 批准 → 钱包向 bridge POST `connect` 事件（`ton_addr` + `walletStateInit` + `device` 能力声明）。
3. dApp 用 `tweetnacl.box.open` 成功解密 → **自研 `NaclBox`（BC 拼装 HSalsa20/XSalsa20/Poly1305）与标准 `crypto_box` 字节级互通**。
4. dApp 发 `sendTransaction` → 观察端解码为「0.2 TON / seqno 0 / 首次部署（全 1）/ 未激活附带 StateInit」。
5. 冷端匹配账户（`m/44'/607'/0'/0'/0'`，index 0）并签出 962 字节 BOC。
6. 回执注入 → 观察端回传 → dApp 收到 `{"result":"<base64 BOC>","id":"…"}`，BOC magic `b5ee9c72`。

### WalletConnect（闭环）

1. `wc:` 配对 URI → 提案：`GapVault Demo dApp` / `https://gapvault.local` / `0x95c7…18f5`。
2. 批准 → 会话建立，dApp 侧 `session.namespaces.eip155.accounts = eip155:1:0x95c7…`，peer 名称 `View`。
3. `personal_sign` 送达 → 观察端展示「WalletConnect · 消息签名 / 地址 / 消息内容 / 39 字节」。
4. 冷端签出 65 字节签名。
5. 回执回传 → dApp 收到 `0xce3d1ad2…071b`，与冷端输出逐字节一致（ECDSA 使用确定性 k，可复现）。

> 首次尝试时设备 USB 掉线，回执提交已过请求 TTL，relay 返回 `This request has expired`；重建会话后重跑即闭环，属测试环境中断而非实现缺陷。

## 3. 本轮修复的缺陷

| 缺陷 | 影响 | 修复 |
|---|---|---|
| 连接请求里的 `bridgeUrl` 被忽略，硬编码 `connect.ton.org` | dApp 与钱包落在不同 bridge 队列，`connect` 事件永不送达；该域名在部分网络不可达 | `TonConnectLink` 解析 `bridgeUrl`（强制 https），会话按其收发；缺省回落 `bridge.tonapi.io` |
| `sendTransaction` 由钱包先广播、成功后才回传 | 广播失败（余额不足/RPC 不可达）把「签名成功」变成错误；dApp 再广播会被 seqno 拒绝 | 直接回传已签名 BOC（协议语义），广播交给 dApp |
| TON Connect 的冷端回执只本地展示、不回传 | 会话挂起到超时 | `beginDappForward` 置 `awaitingTon = awaitingTonConnect != null` |
| `seqno = 0` 时仍透传 dApp 的 `valid_until` | V4R2 要求首次部署为全 1，冷端与解码器均拒绝 | seqno 为 0 时强制 `0xFFFFFFFF` |
| 提案批准失败只在对话框背后的横幅报错 | 用户点了「Approve」像没反应 | 对话框内联原因 + 不可批准时禁用按钮 |
| dApp 只用 optional namespaces 时提案对话框「Chains」为空 | 用户看不到将授权的链 | required 为空时回落到 optional 链 |

## 4. 遗留

- 冷端「相机扫码」这一段仍需双机或人工：单机只能覆盖到二维码内容的编解码。
- 真机只验证了 EVM（`personal_sign`）与 TON（`sendTransaction`）两条方法；其余链的 dApp 方法复用同一解码/核签链路，仍建议在双机联调里覆盖。
