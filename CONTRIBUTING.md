# Contributing

## Build

Prerequisites: JDK 17, Android SDK 35. `local.properties` must contain `sdk.dir`.

```bash
./gradlew :shared:core:test
./gradlew :app-cold:assembleDebug :app-cold:verifyNoInternetPermission
./gradlew :app-watch:assembleDebug
```

Release builds enable R8 and resource shrinking. Signing is read from
`keystore.properties` at the repository root (not committed):

```properties
storeFile=keystore/gapvault-release.jks
storePassword=<password>
keyAlias=gapvault
keyPassword=<same as storePassword for PKCS12>
```

Without that file, release builds fall back to the debug signature for local
verification. Bump `versionCode` as `major * 10000 + minor * 100 + patch`
before every published build.

## Rules

- The cold app must not declare `INTERNET`; do not modify `verifyNoInternetPermission` so that it passes with the permission present.
- Do not change derivation paths, the QR envelope protocol (`GVD1` / `GVS1`, `crypto-psbt`), or vault storage format without a version bump and migration.
- Do not add network libraries, analytics, ads, or push SDKs to `app-cold`.
- New chains need an adapter registered in `ChainRegistry` plus official test vectors.
- Do not commit real keys, recovery phrases, `local.properties`, `keystore.properties`, or keystore files.
- Keep R8 keep rules in sync when adding a JNI or reflection-heavy dependency.

## Tests

Unit tests run on the JVM: `:shared:core:test`, `:app-cold:testDebugUnitTest`, `:app-watch:testDebugUnitTest`. Instrumented signing tests (`app-cold/src/androidTest/`) run against a device or emulator.

## Commits

Use English imperative subjects that state the purpose, for example `Reject PSBT with mismatched non-witness utxo`.
