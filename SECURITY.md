# Security Policy

GapVault is a lightweight Android cold wallet. Security reports are handled before other issues.

## Reporting a vulnerability

Do not open a public issue for a vulnerability. Use GitHub Private Vulnerability Reporting: open the repository's **Security** tab, select **Advisories**, then **Report a vulnerability**.

Include the affected component, the preconditions, and reproduction steps. Do not include real recovery phrases, private keys, or transaction data. A maintainer coordinates the fix before public disclosure.

## Scope

- `app-cold`: vault encryption, key handling, signing flow, transaction review, QR protocol.
- `app-watch`: node configuration, request parsing, broadcasting.
- `shared/core`: derivation, PSBT and UR parsing, chain adapters, transaction serialization.

Out of scope: the operating system, device firmware, third-party nodes and RPC providers.

## Security properties

- The cold app declares no `INTERNET` permission. `verifyNoInternetPermission` fails the build when the merged manifest contains it.
- Keys are encrypted at rest with AES-256-GCM. The DEK is wrapped by an Android Keystore key and an Argon2id password key, and is zeroed on lock.
- Startup device checks cover root indicators, debugger, hook frameworks, and the APK signature baseline. Results are local, read-only, and advisory.
- Signing requires a decoded transaction and an account match. Unknown methods, undecodable payloads, and ambiguous accounts are rejected.

## Verification

```bash
./gradlew :shared:core:test
./gradlew :app-cold:assembleDebug :app-cold:verifyNoInternetPermission
./gradlew :app-cold:assembleRelease :app-watch:assembleRelease
```

`verifyNoInternetPermission` inspects both debug and release merged manifests. CI runs these checks, Android lint, and Gradle wrapper validation on every push.
