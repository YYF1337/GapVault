# Contributing

## Build

Use JDK 17, Android SDK 35 and Build Tools 36.0.0. Set `ANDROID_HOME` or specify `sdk.dir` in `local.properties`.

```bash
./gradlew :shared:core:test
./gradlew :app-cold:assembleDebug :app-cold:verifyNoInternetPermission
./gradlew :app-view:assembleDebug
```

Release builds enable R8 and resource shrinking. Signing is read from
`keystore.properties` at the repository root (not committed):

```properties
storeFile=keystore/gapvault-release.jks
storePassword=<password>
keyAlias=gapvault
keyPassword=<same as storePassword for PKCS12>
```

Without this file both release APKs are unsigned. Install debug APKs for local
testing. Increment `versionCode` using `major * 10000 + minor * 100 + patch`
before each release. Android requires the same signing certificate for updates.
Keep recovery material safe before switching from a debug-signed installation.
Uninstalling the cold app removes the local vault.

## GitHub releases

1. Configure the `release` environment for deployments from `main` with a reviewer.
   Store the Base64-encoded keystore in `RELEASE_KEYSTORE_BASE64` and set
   `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASSWORD` as
   environment secrets. Set the environment variable `RELEASE_CERT_SHA256` to
   the expected certificate SHA-256 digest (64 hex digits without separators).
2. Run `monero-native` on `main` if its artifacts have expired or its inputs
   changed. Both ARM libraries must come from the same successful run.
   The build looks for the most recent native run among the last 100 successful
   main runs. Check the build summary for the source commit or a warning about
   omitted wallet2 support. Only non-publishing builds may omit the libraries.
3. Run `build` manually on `main` with `publish` selected. Pushes and pull
   requests only run checks and produce CI artifacts. The publish job signs
   the unsigned APKs from that run, verifies the certificate, native libraries
   and cold app permissions, and publishes a commit-specific release with
   `SHA256SUMS`. It will not replace an existing release.
4. Download the APKs and checksums together and run `sha256sum -c SHA256SUMS`.
   Verify the certificate independently with `apksigner verify --print-certs`.
   Exercise an offline round trip on dedicated devices before distributing a build.

## Rules

- The cold app must not declare `INTERNET`; do not modify `verifyNoInternetPermission` so that it passes with the permission present.
- Do not change derivation paths, the QR envelope protocol (`GVD1` / `GVS1`, `crypto-psbt`), or vault storage format without a version bump and migration.
- Do not add network libraries, analytics, ads, or push SDKs to `app-cold`.
- New chains need an adapter registered in `ChainRegistry` plus official test vectors.
- Do not commit real keys, recovery phrases, `local.properties`, `keystore.properties`, or keystore files.
- Keep R8 keep rules in sync when adding a JNI or reflection-heavy dependency.

## Tests

Unit tests run on the JVM: `:shared:core:test`, `:app-cold:testDebugUnitTest`, `:app-view:testDebugUnitTest`. CI also compiles instrumented tests for both apps. Run
`:app-cold:connectedDebugAndroidTest` only on a dedicated device or emulator
with no existing vault. The tests only clean up a vault they created. The demo
fixture requires explicit opt-in with `-e createDemoVault true`. View app live
RPC tests require network access.

## Commits

Use English imperative subjects that state the purpose, for example `Reject PSBT with mismatched non-witness utxo`.

## Release validation

Use dedicated test devices and disposable fixtures. Keep real recovery phrases,
private keys, QR payloads and full node URLs out of test reports. Record the
commit, Android version, ABI, page size and result for each run.

| Area | Check before distribution |
|---|---|
| APK integrity | Run `bash .github/scripts/verify-apk.sh cold <cold.apk>` and repeat with `view`. On Linux this uses Build Tools 35.0.0, unzip and readelf to check package identity, cold permissions, ZIP alignment and 64-bit ELF load segments. Check the signing certificate against the separately stored release fingerprint. |
| Upgrade | Install over a previous build signed by the same certificate. Unlock a test vault, compare account labels and Bitcoin receive indices, then reopen after a process restart. Compare Filecoin and CKB addresses with the updated cold device. Re-export any old watch entry that lacks its public key. |
| Offline flow | Keep the cold device offline. Import a public descriptor on the view device, review a test PSBT on the cold device, sign, scan back and compare the decoded outputs, fee and transaction ID. Stop before broadcast. |
| Network changes | Switch accounts and EVM networks during a refresh. Confirm a mismatched node blocks the transfer and a failed refresh shows an unavailable or partial balance. Restore the default node and repeat. |
| Sessions | Pair a test dApp, reject a request, disconnect, and reopen the app. Check that the disconnected session stays removed. |
| Native code | Launch both signed APKs on a 16 KB ARM64 device. Exercise Bitcoin sync and the wallet2 watch and offline review flows. Test the 32-bit ARM artifact separately. x86_64 builds omit wallet2. |
