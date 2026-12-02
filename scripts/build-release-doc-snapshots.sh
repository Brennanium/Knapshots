#!/usr/bin/env bash
# Build the tagged source for each stable release beside the main site.
set -euo pipefail
repo=$(git rev-parse --show-toplevel)
docs_python=${DOCS_PYTHON:-python3}
worktree=''
cleanup() {
  if [ -n "$worktree" ]; then git -C "$repo" worktree remove --force "$worktree" || true; fi
}
trap cleanup EXIT
while IFS= read -r version; do
  worktree=$(mktemp -d "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/knapshots-docs.XXXXXX")
  git -C "$repo" worktree add --detach "$worktree" "$version"
  (
    cd "$worktree"
    ./gradlew docsBuild -PdocumentationVersion="$version" "-PdocsPython=$docs_python"
  )
  rm -rf -- "$repo/build/docs/site/$version"
  mkdir -p "$repo/build/docs/site/$version"
  cp -a "$worktree/build/docs/site/." "$repo/build/docs/site/$version/"
  git -C "$repo" worktree remove --force "$worktree"
  worktree=''
done < <(git -C "$repo" tag --list --sort=version:refname | grep -E '^[0-9]+\.[0-9]+\.[0-9]+$' || true)
"$docs_python" "$repo/scripts/assemble-versioned-docs.py" "$repo/build/docs/site"
