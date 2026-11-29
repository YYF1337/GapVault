# Security Policy

GapVault is an air-gapped wallet that holds private keys. Security issues have priority.

## Reporting a vulnerability

Open a GitHub issue with the label `security` describing the vulnerability, the affected component, and reproduction steps. Do not include real keys, recovery phrases, or transaction data. A maintainer responds and coordinates a fix before public details are published.

No private bug-bounty program or security contact address exists; this section will be updated if one is established.

## Scope

- Cold app (`app-cold`): vault encryption, key handling, signing flow, transaction review, QR protocol.
- Watch-only app (`app-watch`): node configuration, request parsing, broadcasting.
- Shared core (`shared/core`): cryptography glue, derivation, PSBT/UR parsing, chain adapters.

Out of scope: the operating system, device firmware, third-party nodes and RPC providers, and the Watch Relay service operated by others.

## Security properties and limits

- The cold app declares no `INTERNET` permission; `verifyNoInternetPermission` fails the build when the merged manifest contains it.
- Keys are encrypted at rest (AES-256-GCM; DEK wrapped by Android Keystore and an Argon2id password) and zeroed on lock.
- Startup device checks (root indicators, debugger, hook frameworks, APK signature baseline) are local, read-only, and best-effort. A passing check does not mean the device is safe.
- Not defended against: physical forensics, system-level malware, compromised host OS, screen or camera hijacking, supply-chain attacks, coercion. A regular app cannot prevent software with sufficient system privileges from reading process memory.

## Verification

```bash
./gradlew :shared:core:test
./gradlew :app-cold:assembleDebug :app-cold:verifyNoInternetPermission
./gradlew :app-cold:assembleRelease :app-watch:assembleRelease
```

`verifyNoInternetPermission` inspects both debug and release merged manifests.
CI (`.github/workflows/build.yml`) runs these checks, Android lint and Gradle
wrapper validation on every push.
