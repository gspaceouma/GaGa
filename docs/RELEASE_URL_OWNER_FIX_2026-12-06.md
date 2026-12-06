# Release URL owner fix (2026-12-06)

## Symptom

Three things were broken at once, all from the same root cause.

1. `Publish verified signed GaGa Android release` failed on `main` with
   `RuntimeError: Verified public asset unavailable: SHA256SUMS.txt`.
2. The in-app updater advertised an APK URL that returned **HTTP 404**.
3. `hosting/release_policy.py` pinned the "current" repository as
   `gspaceouma/GaGa-` — note the stray trailing dash.

## Root cause

The repository moved from `omarouma/GaGa` to `gspaceouma/GaGa`. GitHub keeps a
redirect for renamed repositories, but it does **not** redirect release-asset
downloads (`/releases/download/...`). Every checked-in URL that still named the
old owner therefore resolved to a 404:

```
$ curl -sL -o /dev/null -w '%{http_code}\n' \
    https://github.com/omarouma/GaGa/releases/download/android-2.9.5/GaGa-2.9.5-release.apk
404
$ curl -sL -o /dev/null -w '%{http_code}\n' \
    https://github.com/gspaceouma/GaGa/releases/download/android-2.9.5/GaGa-2.9.5-release.apk
200
```

The publish workflow downloads `SHA256SUMS.txt` from
`apk_config['url'].rsplit('/', 1)[0] + '/SHA256SUMS.txt'`. Because the manifest
still pointed at the old owner, that fallback URL was a 404, so the workflow
aborted before it ever mirrored anything.

The public-surface guard did not catch the dead manifest URL because
`check_download` follows the *deployed* `/downloads/gaga-latest.apk` redirect
rather than the manifest's `channels.apk.url`. The deployed redirect had already
been repointed out of band, so the guard stayed green while the manifest — the
file the app itself reads — was stale.

## Fix

| File | Change |
| --- | --- |
| `hosting/release_policy.py` | `REPOSITORIES = {"gspaceouma/GaGa", "omarouma/GaGa"}` — dropped the malformed `gspaceouma/GaGa-` entry. The legacy owner stays accepted so older manifests still validate. |
| `hosting/tests/test_release_urls.py` | `NEW_REPOSITORY = "gspaceouma/GaGa"` so the test pins the real repository instead of the typo. |
| `hosting/public/app-updates/android.json` | APK URL repointed to `gspaceouma/GaGa`; removed the `artifacts.aab` block, because the `bundle-2.9.5` companion release was never published and the manifest was advertising a 404. An APK-only manifest is explicitly supported and covered by `test_apk_only_manifest_preserves_the_independent_play_channel`. |
| `hosting/firebase.json` | All six `/downloads/*` redirects repointed to `gspaceouma/GaGa`. |
| `hosting/release_upload.ts` | Legacy mirror URL repointed (the function is pinned to 2.8.12 and is not part of the current pipeline, but it should not carry a dead host). |
| `docs/SIGNED_BUILD_RUNBOOK.md` | `gh workflow run ... --repo` commands now name `gspaceouma/GaGa`. |

## Verification

```
hosting: Ran 32 tests ... OK
manifest validates against release_policy.validate_manifest
SHA256SUMS.txt -> 200
GaGa-2.9.5-release.apk -> 200, 52,020,944 bytes
sha256 c24ef4d6e84da824f1f9df5219b7f953b698ec1d286d89edf9c6cd4c30d9673e
matches manifest: True | matches sums: True
```

## Why the policy typo mattered for future releases

`validate_manifest` is called by the publish workflow *before* anything is
mirrored. With `REPOSITORIES` containing `gspaceouma/GaGa-` instead of
`gspaceouma/GaGa`, any future manifest that correctly named the real repository
would have raised `Artifact URL is not an approved immutable release path` and
blocked the release. The typo was a latent release blocker, not just cosmetic.
