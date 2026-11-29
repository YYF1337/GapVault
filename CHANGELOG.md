# Changelog

All notable changes to this project are documented here.
The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and versions follow [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added
- UX: watch home shows an estimated total portfolio value (USDT) across the chains whose prices and balances are known, skipping unknown prices instead of guessing.
- UX: cold wallet detail gains a direct "view addresses & QR" entry for seed and multisig wallets, so receiving no longer requires backing out to the wallet list.
- UX: Monero card now shows fiat value, watch-only badge, scan progress, "updated at" timestamp and a stale-data warning when the LWS query fails; an info sheet explains view-key trust boundaries and the key-image limitation.
- UX: sensitive QR sheets (mnemonic, private key, view key) enable `FLAG_SECURE` while visible; the cold app also blocks screenshots for the whole window, so secrets can never be captured — use the new copy button to share addresses instead.
- UX: address book entries can be renamed; cold wallet picker gains search when there are more than four wallets; Monero subaddress dialog remembers the last account/index.
- Monero: consensus transaction parser (version 1/2, RingCT up to CLSAG) extracting inputs/ring size, key images, output keys, fee, tx public key and payment id; validated field by field against a real mainnet transaction and monerod's decoded JSON. Internal foundation for cold-side review and signing.
- Monero: subaddress receive UI in the cold app (account/index selection, derived address QR), backed by the verified derivation code; index 0/0 shows the primary address.
- Monero: view-only balance and transaction history via a monero-lws / MyMonero-compatible light wallet server (default community endpoint, configurable, with a connection test). The view key is exported from the cold app, stored with Android Keystore AES-256-GCM on the watch device, and sent over HTTPS to the configured server — the UI states this privacy trade-off explicitly.
- Zcash: ZIP-316 unified address decoding (Bech32m + F4Jumble + TLV, validated against the librustzcash vector) with Sapling/Orchard/transparent receiver extraction; payments can be sent to a unified address's transparent receiver with an explicit "funds arrive transparently" notice.
- Monero: subaddress derivation (`m = Hs("SubAddr\\0" || a || major || minor)`, `D = B + mG`, `C = aD`) verified against six official vectors; account 0/index 0 returns the primary address.
- Zcash: address classification — transparent t1 only; t3 P2SH, Sapling (z…) and Unified (u…) addresses are rejected with an explicit explanation instead of a generic format error.
- Monero: strict address validation (network prefix, Keccak checksum, standard/integrated/subaddress) when adding watch-only addresses, replacing the previous length-only check.
- Monero: view key export (second-factor gated, shown as hex + QR) for creating view-only wallets in official clients.
- Chain priority document: `docs/chain-priorities.md` (hot vs. shelf chains, Monero roadmap).
- Watch app: on-chain NEAR / Sui / Aptos native balance display (read-only), with USDT conversion; unfunded accounts show zero instead of an error. Sui uses the GraphQL endpoint because public fullnodes deprecated JSON-RPC.
- Repository: issue and pull request templates, Dependabot for Gradle and GitHub Actions, code of conduct.

### Changed
- CI: third-party actions pinned to full commit SHAs; duplicate permission-check invocation removed.

## [0.1.0] - 2026-11-29

First pre-release. **Not audited by a third party — do not use for large amounts.**

### Added
- Cold app (`app-cold`): air-gapped signer without `INTERNET` permission (build-time `verifyNoInternetPermission` gate on debug and release), AES-256-GCM vault with Keystore + Argon2id DEK wrapping, signing authentication, field-by-field transaction review, QR signing.
- Watch-only app (`app-watch`): read-only wallets, PSBT build / merge / finalize / broadcast, WalletConnect v2 and TON Connect 2.0 request forwarding, balances with USDT conversion (CoinGecko, 5-minute cache).
- Chains with full transfer + cold signing: BTC (descriptor multisig, P2WSH / P2SH-P2WSH / P2SH), EVM (EIP-155 / 1559 / 712, ERC-20/721/1155, Permit2, Safe, ERC-4337), TRON (incl. staking, resource delegation, SR voting, multisig weight), Litecoin, Dogecoin, Bitcoin Cash, Zcash (transparent v5 / ZIP-244), Cosmos (MsgSend, staking, governance, IBC), XRP (Payment, TrustSet, NFT offers, escrow), Solana (System transfer, SPL token, ATA, Stake Program), TON (V4R2, Jetton transfer).
- Address-derivation / read-only chains: NEAR, Sui, Aptos, Filecoin, CKB, Stellar; partial: Cardano (enterprise addresses), Substrate (Ed25519 SS58), Monero (official 25-word import only).
- Backup: BIP-39 and SLIP-39; Monero official 24/25-word import and 25-word export.
- Bilingual UI (English / Simplified Chinese), unified design system shared by both apps.
- Security baseline: unknown-call rejection or explicit risk acknowledgment, TRON txID verification, PSBT UTXO cross-checks, auto-lock, FLAG_SECURE, `allowBackup=false`.
- Engineering: release signing via untracked `keystore.properties`, R8 + resource shrinking with keep rules, CI running unit tests, lint, debug/release builds and the no-INTERNET gate.
