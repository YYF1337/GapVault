# Changelog

All notable changes to this project are documented here.
The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and versions follow [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added
- Watch-only Stellar, Filecoin and Hedera mainnet balances, with native currency price estimates. Aptos reads the Move balance view to include migrated balances.
- Monero: native wallet2 offline signing. The cold app matches the request address to a vault XMR key, decrypts and reviews the `unsigned_monero_tx` set (inputs, ring size, fee, destinations, change), signs it offline, and returns `GVM2` raw transactions; the view app runs a watch-only wallet2 instance, syncs from monerod, builds unsigned RingCT transaction sets as `GVM1` QR codes, and broadcasts the signed raw transactions.
- Build: `monero-native` GitHub Actions workflow builds the official wallet2 Android libraries and the `libgapvault_monero.so` JNI bridge for arm64-v8a and armeabi-v7a. Binaries are copied from `native/monero/out/<abi>/` and are not committed.
- dApp: TronLink real-time sessions through the WalletConnect v2 `tron:0x2b6653dc` namespace, including `tron_signTransaction` v1/v2 parameter shapes and TIP-191 `tron_signMessage`.
- Feature: TON NFT cards on the watch chain page. The list is fetched from TonAPI when the page opens, shows name, collection, contract address and thumbnail, and includes Telegram usernames/gifts and other TEP-62 NFTs. Each card opens a transfer dialog for a new owner address, builds a TEP-62 `transfer` message, routes it through cold signing, then broadcasts the signed BOC. The cold app decodes the NFT contract, new owner and attached TON before signing.
- Watch: standalone BTC addresses gained a tabbed detail page mirroring the wallet detail — Overview (per-address Esplora balance with USDT estimate and refresh), Receive (address + QR), Send (cold-side PSBT guidance), Activity (per-address transaction history). The page auto-syncs on entry and clears its snapshot on exit so state never leaks across addresses.
- Cold: every network's wallet list now offers a primary "Add wallet" entry — non-BTC networks route to wallet & backup management (seeds and private keys live there); BTC keeps its multisig and single-sig creation buttons.
- Feature: BIP-39 passphrase (25th word) end to end — create/import dialogs with a masked field, stored byte-resident inside the encrypted vault, threaded through every derivation (BDK, SLIP-10), shown in backup sheets behind the second-factor gate; official BIP-39 vector covered.
- Feature: custom dice-roll entropy for seed creation — base-6 rolls are mixed with secure randomness so bias cannot weaken the key (12 words = 50 rolls, 24 words = 99).
- Feature: backup verification quiz after revealing a recovery phrase — two random "pick word #N" rounds with wordlist distractors confirm the backup was written down correctly.
- Feature: clipboard auto-clear 60 seconds after copying (addresses, envelopes) across both apps.
- Tests: `PrivateKeyFormatsTest` covers per-chain private key parsing, Monero mnemonic-only policy and stable error keys.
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
- Release builds without a keystore now produce unsigned APKs. GitHub publication requires a manual run from main with verified signing credentials and both matching Monero ARM artifacts. See [the release instructions](CONTRIBUTING.md#github-releases).
- Updated BDK to 2.3.0 and JNA to 5.17.0 for Android 16 KB page support. Watch wallets now persist updates and revealed addresses in SQLite.
- Migrated the view app to Reown WalletKit with SDK telemetry disabled. Existing WalletConnect sessions may need to be paired again.
- Both apps mark copied data as sensitive. Auto-clear checks that the current clip still belongs to the same copy action.
- Build: Gradle is upgraded to 9.9.3 and AGP to 9.5.3 with built-in Kotlin; the Kotlin JVM and Compose compiler plugins remain 2.4.21. This removes the R8 Kotlin-metadata warning and the Kotlin 2.4 lint false positive; debug and release variants build for both apps.
- Module: the watch-side Android module was renamed from `app-watch` to `app-view` (Gradle path, APK name, CI and docs); package and application id remain `org.gapvault.view`.
- WalletConnect: the supported EVM chain list now derives from `NetworkCatalog` (all 20 catalog networks); Fantom was removed because it has no catalog entry, and previously missing Cronos, ETC, Monad, X Layer, opBNB, Hyperliquid, Plasma and Ink now work.
- Refactor: PSBT combine/finalize/extract moved to `shared/core` `PsbtOps`; chain and network icon assets plus mappings moved to `shared/ui`, removing duplicated PNG sets and mapping tables from both apps. View settings/dialogs and chain pages were split out of the oversized `WatchScreens.kt`.
- Refactor: view wallet switching now closes the previous `WatchWallet` before opening another, and the WalletConnect listener is cleared with the ViewModel.
- Watch home: the network dropdown is gone — networks render as cards in the same style as the cold app (icon, name, wallet/address count or "nothing imported", hot badge, imported networks first). Tapping a card opens the wallet list (address preview + balance), and tapping a wallet/address opens the detail or operations page; system back walks the stack. The manual-add dialog preselects the current network.
- Cold: the network wallet list renders one large card per wallet/seed in sequence — name, note/type tag, address count and inline "Select address" / "Wallet detail" entries (tapping the card body selects addresses) — replacing the horizontal chip selector plus a single hero card.
- Navigation: system back (gesture or button) now pops the in-app stack on both apps instead of exiting. The cold app unwinds management/records → wallet detail → address selection → network list in order; both apps return to the wallet home tab first when backing out of other tabs.
- Cold: exporting wallets or deriving a seed address no longer pops a success "Notice" dialog — the QR sheet and the appearing address are the feedback; failures still surface.
- Chain icons: every chain now renders as the same circular badge. The drawable set was normalised to 256×256 badges with transparent corners (Monero's wide wordmark replaced by its circular mark, opaque white/black square backgrounds cropped away), so icons no longer mix squares, bare glyphs and discs; a shared `ChainIcon` composable clips to a circle, keeps one diameter across both apps and falls back to a two-letter badge when a chain has no art.
- Chain icons: the watch app was missing LTC, DOGE, BCH, ZEC, XLM and XMR in its chain→icon mapping, so those accounts showed no icon at all; both apps now share the same complete mapping and the cold app's duplicate network-icon table was removed.
- EVM networks: every network in the catalog now has its own circular badge instead of the shared Ethereum mark — BNB, Polygon, Arbitrum, Base, Avalanche, Optimism, Linea, Mantle, Blast, zkSync Era, Scroll, opBNB, Cronos, Ethereum Classic, Monad, Plasma, Ink, X Layer and Hyperliquid. `NetworkIcon` picks the badge by `evmChainId` and falls back to the chain icon for non-EVM networks.
- Watch: the network selector replaces the chain selector. EVM is split into its individual networks, the control uses the same `icon + "Name (SYMBOL)" + ▾` layout as the cold app, and each network queries its own JSON-RPC endpoint, shows its own native symbol, scopes ERC-20 tokens to that network and sends its own `eip155:<chainId>` in signing requests. The settings JSON-RPC field is now an optional override for all EVM networks; leaving it blank uses the per-network defaults.
- Wallet selection: the cold wallet page no longer repeats the network dropdown (the network was already chosen on the previous screen), and the watch replaced its horizontal wallet chips with one selectable card per wallet — label, type tag and address count, with the selected card outlined. Address-only BTC wallets are no longer filtered out of the watch's network list.
- Seeds now derive Bitcoin accounts. `Chain.BTC` gained the BIP84 path `m/84'/0'/0'/0/0`, so a seed appears on the Bitcoin wallet page like any other chain: addresses can be derived, named, shown as QR and exported to the watch, which lists them as receive-only seed addresses. BTC transfers stay on the multisig/single-sig PSBT flow; `supportsSigning` remains false so seed accounts never enter the generic request signer. Verified against the BIP84 official vector.
- CI: third-party actions pinned to full commit SHAs; duplicate permission-check invocation removed.
- QA: on-device regression pass on a physical device; the fixes below were found and verified on hardware.
- UX: the Sign tab no longer embeds a persistent camera view — the camera preview opens in a dedicated dialog window (matching the QR input fields) because an always-attached SurfaceView inside the main window is composited at the wrong position on MIUI and covers the request text; the multi-frame UR progress keeps updating inside the dialog and closes when the payload completes.
- UX: password fields, unlock and setup screens now resize above the soft keyboard (`adjustResize` + `imePadding`), so the confirmation field and primary button are reachable while typing; the same padding is applied to watch screens.
- UX: unlock screen labels the field "Vault password" and adds an explicit hint that a lost password can only be recovered by destroying the vault and rebuilding from the recovery phrase.
- UX: wrong-password unlock error no longer claims the vault may be corrupted; import errors are localized instead of leaking raw core messages.
- UX: seed words are displayed in two columns so long words (account/version/acoustic) no longer wrap and misalign; wallet/seed counts use proper plurals ("1 seed"); backup-type chips fit without truncation; management stat tiles use compact labels.
- UX: the network list counts all wallets per chain (BTC showed "0 multisig wallets" even when a seed existed) and Monero's empty state offers a direct "wallet & backup management" action.
- UX: the security gate no longer appears on every launch — it only appears when actionable risks exist (root/debugger/hook/APK mismatch), the acknowledgement is persisted, and it reappears automatically when the risk state changes.
- UX: with no biometric/device credential configured, sensitive actions degrade to password + explicit risk confirmation instead of being permanently disabled; the gate's step heading matches the fallback.
- UX: the Sign tab no longer fires the camera permission dialog on tab entry; the embedded scanner shows an "Enable camera" button and requests on tap.
- UX: status bar and navigation bar now follow the theme (light theme no longer keeps a black status bar with white icons).
- Monero import: the private-key hint explains that only the official 25-word mnemonic is accepted; README no longer advertises spend-key import (deliberately removed earlier).

### Fixed
- Bitcoin wallets show an unknown balance until a successful sync or an existing local record. The send form accepts an explicit integer fee rate or a node estimate. Failed requests no longer display a default rate as a recommendation.
- WalletConnect waits for the wallet delegate before pairing a browser link during startup. The first project ID saved in the app now starts the SDK immediately.
- Filecoin f1 and CKB addresses now use the standard payload and checksum rules. The cold app can correct saved entries by index. Watch imports and saved accounts are corrected only when the old address matches the public key. Re-export entries without public keys and compare the receive addresses on the cold device.
- Bitcoin transaction IDs exclude witness data. Amounts with fractional satoshis are rejected.
- Balance views track network, endpoint and account selection. Unavailable balances and partial totals are distinguished from confirmed zeros. The EVM node must report the selected chain ID before the app builds or broadcasts a transfer.
- Restored compilation of device tests and limited cleanup to vaults created by the running test.
- Cold: sensitive-action grants now require a fresh `PasswordProof` plus either a `BiometricProof` or an explicit fallback risk acknowledgment; proofs and grants are single-use and time-limited. Keystore unlock also requires a fresh biometric proof instead of unlocking on a bare call.
- View: the network detail page now sums the native balance of every address on that network instead of showing only the focused/first account; partial query failures surface a warning instead of silently understating the total (verified with TON).
- Watch: the non-BTC address detail page now shows only the address you tapped instead of every address on the chain. Balance queries, NFT cards and transaction building follow the focused account; a newly imported address becomes focused automatically. TON balance queries no longer require a public key, so manually imported watch-only TON addresses display correctly.
- TON: the external message envelope now targets the sender's own V4R2 wallet instead of the transfer recipient, and the deploy path writes the full `Maybe (Either StateInit ^StateInit)` tag. Jetton and NFT bodies now serialize `MsgAddress` with the `addr_std` tag. Without these fields a signed BOC is delivered to the wrong contract or rejected by the wallet.
- Cold: SLIP-39 import accepts any superset of the required shards instead of rejecting extra ones, records the member threshold from the shard metadata, and adds an optional total-shard field for display because SLIP-39 does not encode the member count.
- Cold: renaming a recovery phrase no longer drops its BIP-39 passphrase. The rebuilt seed record now carries the passphrase, so derived addresses and multisig key checks stay valid after an edit.
- Cold: dApp signing derives keys and addresses with the same BIP-39 passphrase. EVM and TRON requests no longer fail the address check or sign with a key from a different derivation; Solana, Cosmos, XRP, TON and UTXO transfers accept passphrase-protected seeds.
- Cold: deleting a recovery phrase is refused while a single-signature Bitcoin wallet still references it, matching the existing multisig check.
- Cold: the vault is replaced atomically and a `.bak` left by an interrupted write is restored on the next read; `hasVault` also counts the backup file.
- Cold: PSBT decoding and wallet matching run on a background dispatcher instead of the main thread.
- Cold: auto-lock defaults to 60 seconds for new installations; `0` still disables it.
- Cold: BIP-39 and SLIP-39 passphrase fields use the clearable character-array state and are wiped after submit or dismissal.
- Watch: merging a signed PSBT requires an unsigned baseline, so an unrelated signed transaction cannot be finalized and broadcast.
- CI: GitHub Releases carry the release APKs (R8 and resource shrinking applied) instead of debug builds.
- Build: `shared/ui` compiles against SDK 35, matching both apps.
- Watch: EVM-family accounts show the concrete network name and icon on each network page (Ethereum, Base, BNB Smart Chain…) instead of the generic "EVM / L2" chain label or a bare chain-id string; QR sheet titles follow the network too.
- Watch: four strings (advanced actions, Solana stake creation) had swapped en/zh values; both locales now match.
- TON Connect: the wallet now honours the `bridgeUrl` carried in the connect request instead of a hard-coded `connect.ton.org`. The dApp posts to the bridge it named, so ignoring it put both sides on different queues and the connect event could never be delivered; the default fallback is `bridge.tonapi.io`.
- TON Connect: `sendTransaction` returns the signed BOC to the dApp, as the protocol specifies. The wallet previously broadcast the external message itself and only returned the signature when that broadcast succeeded, so an unfunded or unreachable RPC turned a successful signature into an error, and a dApp re-broadcasting the same message would be rejected on seqno.
- TON Connect: a cold-signing result for a request received over TON Connect was displayed locally but never sent back — the response branch was armed only for transfers built inside the watch app. Sessions therefore hung until timeout.
- TON: a request for an undeployed wallet (seqno 0) now forces `valid_until = 0xFFFFFFFF` instead of passing the dApp's expiry through. V4R2 requires the all-ones expiry on first deployment, so the cold side and the decoder both rejected such requests.
- dApp approval: when the bound account is missing (no EVM account for WalletConnect, no TON public key) the proposal dialog now says so inline and disables "Approve"; previously the reason was written to the page banner behind the dialog, so tapping through appeared to do nothing.
- WalletConnect: the proposal dialog falls back to the optional namespaces when a dApp declares no required chains, so "Chains:" is no longer blank.

## [0.1.0] - 2026-11-29

First pre-release.

### Added
- Cold app (`app-cold`): cold wallet without `INTERNET` permission (build-time `verifyNoInternetPermission` gate on debug and release), AES-256-GCM vault with Keystore + Argon2id DEK wrapping, signing authentication, field-by-field transaction review, QR signing.
- Watch-only app (`app-view`): read-only wallets, PSBT build / merge / finalize / broadcast, WalletConnect v2 and TON Connect 2.0 request forwarding, balances with USDT conversion (CoinGecko, 5-minute cache).
- Chains with full transfer + cold signing: BTC (descriptor multisig, P2WSH / P2SH-P2WSH / P2SH), EVM (EIP-155 / 1559 / 712, ERC-20/721/1155, Permit2, Safe, ERC-4337), TRON (incl. staking, resource delegation, SR voting, multisig weight), Litecoin, Dogecoin, Bitcoin Cash, Zcash (transparent v5 / ZIP-244), Cosmos (MsgSend, staking, governance, IBC), XRP (Payment, TrustSet, NFT offers, escrow), Solana (System transfer, SPL token, ATA, Stake Program), TON (V4R2, Jetton transfer).
- Address-derivation / read-only chains: NEAR, Sui, Aptos, Filecoin, CKB, Stellar; partial: Cardano (enterprise addresses), Substrate (Ed25519 SS58), Monero (official 25-word import only).
- Backup: BIP-39 and SLIP-39; Monero official 25-word import and export.
- Bilingual UI (English / Simplified Chinese), unified design system shared by both apps.
- Security baseline: unknown-call rejection or explicit risk acknowledgment, TRON txID verification, PSBT UTXO cross-checks, auto-lock, FLAG_SECURE, `allowBackup=false`.
- Engineering: release signing via untracked `keystore.properties`, R8 + resource shrinking with keep rules, CI running unit tests, lint, debug/release builds and the no-INTERNET gate.
