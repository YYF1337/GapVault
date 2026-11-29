[English](README.md) | [简体中文](README.zh-CN.md)

# GapVault

GapVault is an Android air-gapped multisig signer. The cold app keeps private keys offline and signs transactions; the watch-only app builds transactions and broadcasts. Data moves between the two devices only through QR codes.

**Limit**: the code has not been audited by a third party. Do not use it for large amounts. The cold device must stay offline permanently (no SIM, Wi-Fi, Bluetooth, or NFC).

## What it does

- **Cold app (`app-cold`)**: encrypted vault (AES-256-GCM, Keystore + Argon2id wrapping), signing authentication, transaction field-by-field review, QR signing. The manifest does not declare `INTERNET`; a build task `verifyNoInternetPermission` fails the build if it appears.
- **Watch-only app (`app-watch`)**: read-only wallets, PSBT building, signature merging, EVM / TRON / Solana / LTC / DOGE / BCH / ZEC broadcasting, WalletConnect v2 request forwarding, balances with USDT conversion (CoinGecko, 5-minute cache).
- **Shared core (`shared/core`)**: pure Kotlin descriptor / PSBT / BC-UR / multi-chain derivation code. `ChainAdapter` + `ChainRegistry` register per-chain adapters.
- **Supported chains**: BTC (descriptor multisig, P2WSH / P2SH-P2WSH / P2SH), EVM, TRON, Litecoin, Dogecoin, Bitcoin Cash, Zcash (transparent, v5 / ZIP-244), Stellar, Solana, Cosmos, XRP, TON, NEAR, Sui, Aptos, Filecoin, CKB, Cardano, Substrate, Monero.
- **Chain-specific operations**: TRON staking / resource delegation / SR voting / permission updates; Cosmos delegation, redelegation, rewards, governance and IBC transfers; Solana SPL token transfers, ATA creation and Stake Program instructions; XRP TrustSet, NFT offers and escrow; TON Jetton transfers; EVM Permit2, governance votes, Safe execTransaction, ERC-4337 and beacon deposits.
- **Bilingual UI**: English (default) and Simplified Chinese, switchable in Settings; applies after app restart.
- **Seed security**: optional BIP-39 passphrase (25th word) per seed, custom dice-roll entropy mixed with secure randomness, and a backup verification quiz; clipboard copies auto-clear after 60 seconds.
- **Monero**: import via the official 24/25-word mnemonic; export the official 25-word backup plus the view key (for view-only wallets); derive account/index subaddresses. The watch app can show balance and history from a monero-lws endpoint with that view key; shielded-style private transfers still require the cold device. BIP-39 direct derivation to Monero addresses is deliberately not supported — such addresses cannot be recovered in official wallets.

## Quick start

Prerequisites: JDK 17 (Gradle 8.11 fails on JDK 24+ with `IllegalArgumentException` while compiling build scripts), Android SDK 34, Windows / macOS / Linux.

```bash
./gradlew :shared:core:test
./gradlew :app-cold:assembleDebug :app-cold:verifyNoInternetPermission
./gradlew :app-watch:assembleDebug
```

Expected output: `BUILD SUCCESSFUL`; APKs at `app-cold/build/outputs/apk/debug/app-cold-debug.apk` and `app-watch/build/outputs/apk/debug/app-watch-debug.apk`.

Configuration: `local.properties` holds `sdk.dir`. The watch app reads `WALLETCONNECT_PROJECT_ID` from `local.properties` or the environment (empty disables WalletConnect).

## Usage flow

```text
Cold device: create vault → create/import recovery phrase → export public keys (QR)
Watch-only:  scan keys → build unsigned PSBT → show QR
Cold device: scan → review inputs/outputs/fee → authenticate → sign → show QR
Watch-only:  scan signature → merge → finalize → broadcast
```

Signing requires the cold device to fully decode a transaction before any signature; requests that cannot be decoded or that carry unknown methods are rejected, and flagged transactions need an explicit acknowledgment. dApp flows use the `GVD1` / `GVS1` QR envelope protocol.

## Documentation

- [docs/requirements.md](docs/requirements.md) — requirements baseline
- [docs/multisig.md](docs/multisig.md) — descriptor / PSBT implementation
- [docs/chain-adapters.md](docs/chain-adapters.md) — per-chain capability matrix
- [docs/progress.md](docs/progress.md) — progress and node configuration
- [docs/security-review.md](docs/security-review.md) — internal security review
- [CHANGELOG.md](CHANGELOG.md) — release history
- [SECURITY.md](SECURITY.md) — vulnerability reporting

## Development

```bash
./gradlew :shared:core:test            # core unit tests
./gradlew :app-cold:testDebugUnitTest  # cold app unit tests
./gradlew :app-watch:testDebugUnitTest # watch app unit tests
./gradlew :app-cold:lintDebug          # lint
```

CI runs core + unit tests, both debug builds, and the permission check (`.github/workflows/build.yml`). Instrumented signing tests live in `app-cold/src/androidTest/` and need a device or emulator.

See [CONTRIBUTING.md](CONTRIBUTING.md) for build, test and commit conventions.

## Security model

- The cold app runs without `INTERNET`; camera and screen are the only data channels.
- Keys stay in byte arrays, are encrypted at rest with AES-256-GCM (DEK wrapped by Keystore and Argon2id password), and are zeroed on lock.
- Startup device checks (root indicators, debugger, hook frameworks, APK signature baseline) are local and read-only; a signature mismatch blocks wallet features.
- Not covered: physical forensics, system-level malware, screen/camera hijacking, supply-chain attacks. See [docs/security-review.md](docs/security-review.md).

## Status and support

Pre-release software (version 0.1.0), under active development. Licensed Apache-2.0; see [LICENSE](LICENSE). Third-party components are listed in [THIRD_PARTY.md](THIRD_PARTY.md). Use the issue tracker for bug reports.
