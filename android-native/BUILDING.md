# Building GaGa

Everything needed to produce a working GaGa APK/AAB from a clean checkout, and
the rules that keep a sandbox build from being mistaken for a release.

## Toolchain

| | |
| --- | --- |
| JDK | 17 (Temurin or OpenJDK; `javac` must be present, a JRE is not enough) |
| Gradle | 8.11.1 — use the committed wrapper, `./gradlew` |
| Android SDK | `platforms;android-36`, `build-tools;35.0.0`, `platform-tools` |
| Kotlin | 2.0.21 (resolved by the build, nothing to install) |

`compileSdk`/`targetSdk` are 36 and `minSdk` is 26. The build fails fast with a
clear message if the SDK platform is missing.

## Two generated files are intentionally not in git

`local.properties` and `app/google-services.json` are gitignored because the
first is machine-specific and the second carries project identifiers that must
not drift from the real Firebase project. Both are generated from a single
committed source of truth, `ci/backend-public.json`:

```bash
cd android-native
python3 ci/prepare.py
```

That writes:

- `local.properties` — the Android SDK path plus the Supabase URL and anon key
  that `core/network` injects into `BuildConfig`.
- `app/google-services.json` — the Firebase Android config consumed by the
  `com.google.gms.google-services` plugin, including the `gagachat.app` and
  `gagachat.app.debug` clients. Without it `process<Variant>GoogleServices`
  fails with *"No matching client found"*, and without a matching client FCM
  token registration silently fails, so push notifications and background
  incoming calls never arrive.

If `ANDROID_HOME` is not set, export it before running the script.

## Build

```bash
cd android-native

./gradlew :core:model:test :feature:calls:testReleaseUnitTest   # fast gate
./gradlew :app:assembleRelease                                  # APK
./gradlew :app:bundleRelease                                    # AAB
```

Outputs land in `app/build/outputs/apk/release/` and
`app/build/outputs/bundle/release/`.

On a machine with less than ~6 GB of RAM, add:

```bash
./gradlew :app:assembleRelease \
  -Dorg.gradle.jvmargs="-Xmx1600m -XX:MaxMetaspaceSize=1024m" \
  -Pkotlin.compiler.execution.strategy=in-process --max-workers=2
```

The committed `gradle.properties` already uses conservative defaults for that
reason; the release workflows override them for their own runners.

## Signing

Release signing reads four Gradle properties, normally supplied as environment
variables by CI:

```
GAGA_RELEASE_STORE_FILE
GAGA_RELEASE_STORE_PASSWORD
GAGA_RELEASE_KEY_ALIAS
GAGA_RELEASE_KEY_PASSWORD
```

If they are absent, `:app:assembleRelease` produces an **unsigned** APK. That is
expected locally and is never acceptable for a published artifact.

### The production identity

`ci/signing-identities.json` is the canonical registry. The active production
certificate is pinned in `ci/release-signing-public.json` and
`ci/direct-apk-signing-public.json`:

```
SHA-256 c8c02d08fb92a228eabd06c7a08651a0119e696ed50d97a4f914a709f84a1d91
alias   gaga-release
```

The private key lives only in the repository secrets
(`GAGA_RELEASE_KEYSTORE_BASE64` and friends). It is not, and must never be, in
this repository. `ci/verify_release_privacy.py` fails the build if key material
or credentials ever appear in tracked source.

### Building a throwaway local key

To verify that a change compiles, signs and installs without touching the
production key:

```bash
keytool -genkeypair -v -keystore /tmp/local.jks -alias gaga-release \
  -keyalg RSA -keysize 4096 -validity 10000 \
  -storepass "$(openssl rand -hex 16)" -keypass same \
  -dname "CN=GaGa Chat, OU=Mobile, O=GaGa, L=Dakar, C=SN"

export GAGA_RELEASE_STORE_FILE=/tmp/local.jks
export GAGA_RELEASE_STORE_PASSWORD=...
export GAGA_RELEASE_KEY_ALIAS=gaga-release
export GAGA_RELEASE_KEY_PASSWORD=...
./gradlew :app:assembleRelease
```

An APK signed this way **cannot** upgrade-install over a production install, and
its SHA-1 is not a Firebase Android OAuth client, so Google Sign-In returns
`DEVELOPER_ERROR`. Record its certificate in the `rejected_candidates` array of
`ci/signing-identities.json` so it can never be mistaken for the release
identity, and never upload it as a release asset.

## Continuous integration

| Workflow | Purpose |
| --- | --- |
| `android-repair.yml` | Builds on every PR touching `android-native/**` or `supabase/**`; runs the Node edge-function tests, the Python release gates and the Gradle build |
| `build-signed-candidate.yml` | Manual. Builds a signed APK + AAB with the approved key and verifies both signatures against the pinned certificate |
| `build-play-upload-candidate.yml` | Manual. Builds the APK with the production key and the AAB with the new Play upload key |
| `publish-signed-android.yml` | Publishes immutable release assets after `hosting/public/app-updates/android.json` changes |
| `release-privacy.yml` | Fails if credentials or key material appear in tracked source |

## Database

Backend migrations are additive. Apply them with the Supabase CLI:

```bash
supabase db push          # remote
supabase db reset         # local, from scratch
```

`supabase/tests/run.sh` runs the SQL regression suites against a throwaway
database. Two harnesses need their own runner because they must seed fixtures
*before* the migration under test runs:

```bash
supabase/tests/wallet_ledger/run.sh
supabase/tests/dup_consolidation/run.sh
```
