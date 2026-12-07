#!/usr/bin/env bash
# Apply the workflow patches that the automation token cannot push itself.
#
# These patches touch .github/workflows/, which requires a credential with the
# `workflows` scope. Run this from the repository root with such a credential:
#
#   patches/apply.sh
#
# The script refuses to run on a dirty tree, applies each patch in order, and
# stops at the first failure so a partially applied set is never committed.
set -euo pipefail

cd "$(dirname "$0")/.."

if [ -n "$(git status --porcelain)" ]; then
  echo "Refusing to apply patches on a dirty working tree." >&2
  echo "Commit or stash your changes first." >&2
  exit 1
fi

patches=(
  patches/0001-publish-workflow-immutable-release-idempotency.patch
  patches/0002-codeql-java-kotlin-manual-build.patch
  patches/0003-apksigner-report-format.patch
  patches/0004-pin-apksigner-and-derived-report.patch
)

for patch in "${patches[@]}"; do
  echo "==> $patch"
  if ! git apply --check "$patch"; then
    echo "Patch does not apply cleanly; aborting before any commit." >&2
    exit 1
  fi
  git apply "$patch"
done

git add .github/workflows
git commit -m "Apply workflow patches 0001-0004

- publish: never add assets to an already published immutable release
- codeql: build java-kotlin manually after prepare.py
- apksigner: accept the build-tools 35 and 36+ report shapes
- apksigner: pin build-tools 35 and compare derived reports by identity"

echo
echo "Applied and committed. Push with a credential that has the workflows scope:"
echo "  git push origin HEAD"
