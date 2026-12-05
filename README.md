English | [简体中文](docs/README.zh-CN.md)

# GapVault

GapVault is a lightweight Android cold wallet intended to support the ecosystems of different networks and their network-specific features, including TRON multisig and staking. Private keys stay on the offline device; transactions are built and broadcast on a networked device; the two devices exchange data through QR codes only.

The cold app declares no `INTERNET` permission, and the view app never holds private keys. Both are single-activity apps with no account system, push, analytics, or built-in node.

## Supported chains

| Network | Cold signing | View app | Chain-specific operations |
|---|---|---|---|
| Bitcoin | Multisig PSBT, single-sig PSBT | Esplora balance, UTXOs, fee rates | Descriptor multisig (P2WSH, P2SH-P2WSH, P2SH), BIP44/49/84/86 single sig, change detection |
| EVM (20 networks) | EIP-155, EIP-1559, EIP-712, personal_sign | JSON-RPC balance, nonce, tokens | ERC-20/721/1155, Permit2, governance delegation and voting, Safe `execTransaction`, ERC-4337, beacon deposits |
| TRON | TRX, TRC-20, staking, resource delegation, SR voting, multisig | TronGrid balance, pending transactions, weights | Stake 2.0, expiry withdrawal, delegation and reclaim, SR APY, signature merging |
| Solana | System transfer, SPL Token, Stake | RPC balance | ATA derivation and idempotent creation, stake delegate/deactivate/withdraw, Versioned v0 |
| Cosmos | MsgSend | REST balance, validators, proposals, delegations | Delegate, undelegate, redelegate, rewards, governance, IBC transfer |
| XRP | Payment, TrustSet, NFTokenAcceptOffer, Escrow | RPC balance, fee | NFT offers, escrow create/finish/cancel |
| TON | V4R2 external messages, Jetton transfer, TEP-62 NFT transfer | Toncenter balance, Jetton holdings, auto-fetched NFT list (Telegram usernames/gifts included) | StateInit, seqno, BOC encoding, NFT transfer card |
| Litecoin, Dogecoin, Bitcoin Cash, Zcash | Native UTXO transfer | Esplora balance, UTXOs | BCH CashAddr, ZEC v5 and ZIP-244, transparent and unified address parsing |
| Stellar, NEAR, Sui, Aptos | None | NEAR, Sui, Aptos balance | Address derivation and read-only queries |
| Filecoin, CKB, Cardano, Substrate, Hedera | None | Address | Address derivation and import |
| Monero | wallet2 offline signing of unsigned RingCT transaction sets | monero-lws balance and history, wallet2 watch-only sync and unsigned transaction construction | Official 25-word import, 25-word and view key export, subaddress derivation, view-only queries, `GVM1`/`GVM2` QR exchange, signed raw transaction broadcast |

EVM networks: Ethereum, BNB Smart Chain, Polygon, Arbitrum One, Optimism, Base, Avalanche C-Chain, zkSync Era, Linea, Scroll, Blast, Mantle, opBNB, Cronos, Ethereum Classic, Monad, Plasma, Ink, X Layer, Hyperliquid.

## Modules

| Module | Purpose |
|---|---|
| `app-cold` | Cold app. Encrypted vault, authentication, wallet management, transaction review and signing. Permissions: `CAMERA`, `USE_BIOMETRIC`, `USE_FINGERPRINT`. |
| `app-view` | View app `GapVault View`. Read-only wallets, node queries, transaction building, signature merging, broadcasting, WalletConnect v2 and TON Connect. |
| `shared/core` | Pure Kotlin. Descriptors, PSBT, BC-UR, BIP39/SLIP39, multi-chain derivation and transaction serialization. |
| `shared/ui` | Compose theme, design components, camera scanning and QR rendering. |
| `native/monero` | Official wallet2 build script and JNI bridge. Binaries are produced by the `monero-native` workflow and are not committed. |

## Quick start

Requirements: JDK 17, Android SDK 35.

```bash
./gradlew :shared:core:test
./gradlew :app-cold:assembleDebug :app-cold:verifyNoInternetPermission
./gradlew :app-view:assembleDebug
```

Output:

```text
app-cold/build/outputs/apk/debug/app-cold-debug.apk
app-view/build/outputs/apk/debug/app-view-debug.apk
```

Set `sdk.dir` in `local.properties`. The view app reads `WALLETCONNECT_PROJECT_ID` from `local.properties` or the environment; WalletConnect is unavailable when the value is empty.

## Usage

```text
Cold:  create vault -> create or import recovery phrase -> export public keys as QR
Watch: scan keys -> build unsigned PSBT -> show QR
Cold:  scan -> review inputs, outputs, change, fee -> authenticate -> sign -> show QR
Watch: scan signature -> merge -> finalize -> broadcast
```

dApp requests use the `GVD1` and `GVS1` envelopes. The cold app displays transaction fields after full decoding. Requests that cannot be decoded, use an unknown method, or match more than one account are rejected.

## Security design

- The cold APK declares no `INTERNET` permission. `verifyNoInternetPermission` inspects the debug and release merged manifests and fails the build when the permission appears.
- The vault uses a random 256-bit DEK and AES-256-GCM. The DEK is wrapped separately by an Android Keystore key and an Argon2id password key.
- Recovery phrases, private keys, and the DEK live in byte arrays and are zeroed on lock, backgrounding, and process exit.
- Every PSBT or chain request is decoded before signing, with recipient, amount, change, and fee shown for review. Risk items require explicit acknowledgment; unknown requests open a dedicated risk page.
- Activities set `FLAG_SECURE`. Clipboard content clears after 60 seconds.
- Sensitive actions require the custom password plus biometric or device credential. Authorization tokens are bound to one action, single-use, and valid for 2 minutes.

## Documentation

| File | Content |
|---|---|
| [SECURITY.md](docs/SECURITY.md) | Vulnerability reporting |
| [CHANGELOG.md](docs/CHANGELOG.md) | Release history |

## Development

```bash
./gradlew :shared:core:test
./gradlew :app-cold:testDebugUnitTest
./gradlew :app-view:testDebugUnitTest
./gradlew :app-cold:lintDebug :app-view:lintDebug
```

CI runs core tests, unit tests for both apps, Android lint, debug and release builds, the permission check, and Gradle wrapper validation; see `.github/workflows/build.yml`. Instrumented tests under `app-cold/src/androidTest/` need a device or emulator.

Build, test, and commit conventions are in [CONTRIBUTING.md](docs/CONTRIBUTING.md).

## Status

Version 0.1.0. Licensed under Apache-2.0; see [LICENSE](LICENSE). Third-party components are listed in [THIRD_PARTY.md](docs/THIRD_PARTY.md). Report defects through the issue tracker.

## Donations

| Network | Address |
|---|---|
| Bitcoin (Native SegWit) | `bc1qnfymjzxnac3c9d9rpam9gnfemtdr7k2nclcvuz` |
| Bitcoin (Taproot) | `bc1pwljhwsjuaqz3zkjdae6cx7dglwct3d7nqlq8acxsc490g6shffqqaeh3kf` |
| Ethereum | `0xd2519a2d9C4B01A9CD7e0931Dfba5ca7469110EA` |
| TRON | `TV9GfAgQkAJs38WMLkdpfeDPjSfAyzoeuU` |
| Solana | `4EGJwQ1XkwpQQifUFY5QYTYSx2ybDagpMNSXVcxfJ88c` |
| TON | `UQDm8wrXxPmO9u8GjUhM4on0BTQGZ43JM-eAj08s4W1jUk7I` |

Send only assets on the listed network.
