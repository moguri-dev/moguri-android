#!/usr/bin/env bash
# Releases the tip of main (.github/workflows/auto-release.yml). A moguriVersion without a tag is tagged as it is. Any
# other merge first gets a "release: X.Y.Z" patch bump pull request, which this script merges. See docs/releasing.md.
set -euo pipefail
: "${GH_TOKEN:?auto-release runs in GitHub Actions with GH_TOKEN set}" "${GITHUB_REPOSITORY:?}"

fail() { echo "::error::$*" >&2; exit 1; }
version_at() { git show "$1:gradle.properties" | sed -n 's/^moguriVersion=//p'; }
tagged() { git rev-parse -q --verify "refs/tags/$1" >/dev/null; }

git config user.name "github-actions[bot]"
git config user.email "41898282+github-actions[bot]@users.noreply.github.com"
git fetch --quiet --tags origin main
target="$(git rev-parse origin/main)"
version="$(version_at "$target")"
[[ "$version" =~ ^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$ ]] || fail "gradle.properties moguriVersion \"$version\" must look like 1.2.3."
next="${BASH_REMATCH[1]}.${BASH_REMATCH[2]}.$((BASH_REMATCH[3] + 1))"

if tagged "v$version"; then
  if [[ "$(git rev-parse "v$version^{commit}")" == "$target" ]]; then
    echo "main is already released as v$version; nothing to release."
    exit 0
  fi
  version="$next"
  branch="release/v$version"
  title="release: $version"
  if tagged "v$version"; then fail "v$version already exists but main is behind it. Set a newer moguriVersion in a pull request."; fi
  open="$(gh pr list --repo "$GITHUB_REPOSITORY" --head "$branch" --state open --json number --jq '.[0].number // empty')"
  [[ -z "$open" ]] || fail "Bump pull request #$open is still open. Merge or close it, then run this workflow again."

  git switch --quiet -C "$branch" "$target"
  sed -i.bak "s/^moguriVersion=.*/moguriVersion=$version/" gradle.properties
  rm -f gradle.properties.bak
  git commit --quiet -m "$title" gradle.properties
  bump="$(git rev-parse HEAD)"
  git push --quiet --force origin "HEAD:refs/heads/$branch"
  url="$(gh pr create --repo "$GITHUB_REPOSITORY" --base main --head "$branch" --title "$title" \
    --body "Automatic patch release after ${target::12}. The Auto release workflow merges and tags it.")"
  gh pr merge "$url" --squash --delete-branch --match-head-commit "$bump" --subject "$title" --body ""
  git fetch --quiet origin main
  target="$(git rev-parse origin/main)"
  [[ "$(version_at "$target")" == "$version" && "$(git log -1 --format=%s "$target")" == "$title" ]] ||
    fail "main moved while $version was being merged, so nothing was tagged. Run this workflow again."
fi

tag="v$version"
git tag -a "$tag" "$target" -m "Release $version"
git push --quiet origin "refs/tags/$tag"
gh workflow run release.yml --repo "$GITHUB_REPOSITORY" --ref "$tag"
echo "Tagged $tag at ${target::12} and dispatched the Release workflow."
