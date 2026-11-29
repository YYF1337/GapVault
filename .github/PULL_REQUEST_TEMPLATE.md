## Summary

<!-- What does this PR change and why? Link related issues. -->

## Type of change

- [ ] Bug fix
- [ ] New chain / chain capability
- [ ] UI / UX
- [ ] Docs / repository infrastructure
- [ ] Build / CI

## Checklist

- [ ] `./gradlew :shared:core:test` passes
- [ ] `./gradlew :app-cold:testDebugUnitTest :app-watch:testDebugUnitTest` passes
- [ ] New chain decoding/signing logic includes test vectors (normal, boundary, malicious)
- [ ] Cold app changes do NOT introduce `INTERNET` / `ACCESS_NETWORK_STATE`
      (`./gradlew :app-cold:verifyNoInternetPermission` passes)
- [ ] No secrets, keys or recovery phrases in code, logs or tests
- [ ] User-facing strings added to both `values/` and `values-zh-rCN/`
- [ ] Docs updated when chain capabilities change (`docs/progress.md`, `docs/chain-adapters.md`)
- [ ] CHANGELOG.md updated under `[Unreleased]` for user-visible changes
