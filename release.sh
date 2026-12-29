#!/bin/sh
# Tests, builds and signs PasteTV.apk, then tags it. Push the tag to publish the release.
# The APK is committed only under the tag, not on the branch.
set -eu
cd "$(dirname "$0")"
site=${PASTETV_SITE-https://pastetv.vercel.app}
tag=v$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts)

test -z "$(git status --porcelain)" || { echo "Commit your changes first."; exit 1; }
test -f keystore.properties || { echo "keystore.properties is missing. See CONTRIBUTING.md."; exit 1; }
if git rev-parse -q --verify "refs/tags/$tag" >/dev/null; then echo "$tag already exists. Raise the version."; exit 1; fi

./gradlew testDebugUnitTest assembleRelease "-Ppastetv.site=$site"

blob=$(git hash-object -w app/build/outputs/apk/release/app-release.apk)
tree=$({ git ls-tree HEAD; printf '100644 blob %s\tPasteTV.apk\n' "$blob"; } | git mktree)
commit=$(git commit-tree "$tree" -p HEAD -m "PasteTV ${tag#v}")
git tag -a "$tag" "$commit" -m "PasteTV ${tag#v}"
echo "Ready. To publish: git push origin $tag"
