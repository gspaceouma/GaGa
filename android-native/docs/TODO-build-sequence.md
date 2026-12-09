# Build sequence status (2.8.26)

Tracked against PR #190 (draft) on `design/gaga-premium-final-ui-2026-12-01`.

1. [x] Resolve Build Tools mismatch in all six workflows
       — fixed on the build side: removed the `36.0.0` pin from both
       convention plugins so AGP uses its 35.0.0 default, matching CI.
2. [x] Android compilation, unit tests, R8/resource shrinking
       — `:core:model:test`, `:feature:calls:testReleaseUnitTest`,
       `:app:assembleRelease` (R8 + shrinking), `:app:bundleRelease` all pass.
       Unsigned APK and AAB produced and validated.
       Final clean rebuild after the Guava CVE fix: 267 tests / 0 failures,
       assembleRelease 19m6s, bundleRelease 21m30s, all 7 static gates pass.
   [ ] Emulator visual tests — no emulator/AVD/adb device in this sandbox.
3. [x] Fix compile/runtime failures before more UI work
       — fixed missing `TextAlign` import that broke `:feature:chat` release
       compilation.
4. [~] Chat, group and calling integration tests
       — calls 9, chat 66 unit tests pass; full suite 267/267 across 11 modules.
       Groups now has 36 unit tests (35 new ViewModel tests for the create-group
       composer and the group calendar, plus the circle-tool catalogue), and
       `:core:model` covers the private contact-remark rules. Instrumented
       integration tests still need a device.
5. [ ] Wallet production architecture and verified providers
6. [~] Security testing and release-readiness checks
       — static gates all pass (7/7); manifest, credentials, logging, network
       and backup policy audited (docs/SECURITY_AUDIT_2.8.26.md).
       Dependency CVE sweep done: 1 advisory found (Guava CVE-2026-102554),
       fixed by pinning 33.7.2-android; re-resolved to 0 matches and the full
       release build re-verified. `ci/sign-release.sh` hardened to abort on a
       fingerprint mismatch and to re-verify the signed artifact.
       Outstanding: device/instrumented security testing.
7. [ ] Signed APK/AAB + certificate verification + physical devices
       — blocked: production keystore is only in GitHub Actions secrets.
8. [~] Play production listing assets — **done for 2.12.0 / versionCode 92**
   - Store graphics are now generated, not hand-maintained: `play/make_icon.py`
     renders the 512x512 icon from the launcher vector (gradient + white glyph,
     no alpha) and `play/make_feature_graphic.py` renders the 1024x500 feature
     graphic in Aurora Noir. Both are 24-bit RGB as the Play Console requires.
   - `play/store-listing.md`, `play/README.md` and all of `play/console-kit/`
     were refreshed to 2.12.0 / versionCode 92, and the upload key reference was
     corrected to the current `c8c02d08…` identity (the previous one was lost on
     2026-12-04).
   - Still outstanding: real device screenshots from the signed build
     (`play/screenshots/` is empty), the signed AAB itself (blocked on the
     keystore living only in GitHub Actions secrets), and the closed test with
     12+ testers that new personal Play accounts require.
