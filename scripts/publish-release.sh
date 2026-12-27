#!/usr/bin/env bash
# After release.sh: push dev, open dev→main PR, merge, push tag vX.Y.Z (GitLab CI publishes the
# GitHub release + APK). Use --local-build to create the release and upload the APK from this machine.
set -euo pipefail
# origin is GitLab, so gh can't infer the GitHub repo from the remotes.
export GH_REPO="${GH_REPO:-Darknetzz/jotty-android}"

VERSION=""
DRY_RUN=0
SKIP_PUSH=0
SKIP_PR=0
SKIP_MERGE=0
SKIP_RELEASE=0
WAIT_FOR_CHECKS=0
LOCAL_BUILD=0
CHECK_TIMEOUT_MINUTES=20

usage() {
  echo "Usage: $0 [--version X.Y.Z] [--dry-run] [--skip-push] [--skip-pr] [--skip-merge] [--skip-release] [--wait-for-checks] [--local-build]"
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --version) VERSION="${2:-}"; shift 2 ;;
    --dry-run) DRY_RUN=1; shift ;;
    --skip-push) SKIP_PUSH=1; shift ;;
    --skip-pr) SKIP_PR=1; shift ;;
    --skip-merge) SKIP_MERGE=1; shift ;;
    --skip-release) SKIP_RELEASE=1; shift ;;
    --wait-for-checks) WAIT_FOR_CHECKS=1; shift ;;
    --local-build) LOCAL_BUILD=1; shift ;;
    --check-timeout-minutes) CHECK_TIMEOUT_MINUTES="${2:-20}"; shift 2 ;;
    -h|--help) usage; exit 0 ;;
    *) echo "Unknown option: $1" >&2; usage; exit 1 ;;
  esac
done

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
cd "$REPO_ROOT"

GRADLE_FILE="gradle.properties"
CHANGELOG_FILE="CHANGELOG.md"

[[ -f "$GRADLE_FILE" ]] || { echo "Missing $GRADLE_FILE" >&2; exit 1; }
[[ -f "$CHANGELOG_FILE" ]] || { echo "Missing $CHANGELOG_FILE" >&2; exit 1; }

if [[ -z "$VERSION" ]]; then
  VERSION="$(sed -n 's/^VERSION_NAME=\(.*\)$/\1/p' "$GRADLE_FILE" | head -n 1 | tr -d '\r')"
fi
[[ -n "$VERSION" ]] || { echo "Could not read VERSION_NAME" >&2; exit 1; }

TAG="v${VERSION}"

if [[ -n "$(git status --porcelain)" ]]; then
  echo "Working tree is not clean. Commit release prep first." >&2
  exit 1
fi

BRANCH="$(git branch --show-current)"
[[ "$BRANCH" == "dev" ]] || { echo "Expected branch dev (current: $BRANCH)" >&2; exit 1; }

command -v gh >/dev/null || { echo "gh CLI required" >&2; exit 1; }
gh auth status >/dev/null

# shellcheck source=lib/release-notes.sh
source "$SCRIPT_DIR/lib/release-notes.sh"
NOTES_FILE=".gh-release-${VERSION}.md"
write_release_notes "$REPO_ROOT" "$VERSION" "$NOTES_FILE"

if [[ "$DRY_RUN" -eq 1 ]]; then
  echo "[DryRun] version=$VERSION tag=$TAG"
  [[ "$SKIP_PUSH" -eq 1 ]] || echo "[DryRun] git push origin dev"
  [[ "$SKIP_PR" -eq 1 ]] || echo "[DryRun] gh pr create dev -> main"
  [[ "$SKIP_MERGE" -eq 1 ]] || echo "[DryRun] gh pr merge"
  if [[ "$SKIP_RELEASE" -eq 0 ]]; then
    if [[ "$LOCAL_BUILD" -eq 1 ]]; then
      echo "[DryRun] gh release create $TAG + local APK upload"
    else
      echo "[DryRun] git push origin main + tag $TAG (GitLab CI publishes the release)"
    fi
  fi
  rm -f "$NOTES_FILE"
  exit 0
fi

if [[ "$SKIP_PUSH" -eq 0 ]]; then
  # The pushes below start full pipelines for the merged commit (tag, then dev), so skip this one.
  if [[ "$SKIP_PR" -eq 0 && "$SKIP_MERGE" -eq 0 ]]; then
    git push -o ci.skip origin dev
  else
    git push origin dev
  fi
fi
# GitHub is a GitLab push mirror: the GitHub PR below needs GitHub dev to have the new commits.
GH_REPO=Darknetzz/jotty-android bash "$SCRIPT_DIR/ci/wait-for-github-ref.sh" dev "$(git rev-parse dev)" 600

PR_NUMBER=""
if [[ "$SKIP_PR" -eq 0 ]]; then
  PR_NUMBER="$(gh pr list --base main --head dev --state open --json number --jq '.[0].number' 2>/dev/null || true)"
  if [[ -z "$PR_NUMBER" || "$PR_NUMBER" == "null" ]]; then
    PR_URL="$(gh pr create --base main --head dev --title "Release v${VERSION}" --body "Stable release v${VERSION}. See CHANGELOG on dev.")"
    PR_NUMBER="$(sed -n 's|.*/pull/\([0-9]*\).*|\1|p' <<<"$PR_URL")"
    echo "Created PR #${PR_NUMBER}"
  else
    echo "Using existing PR #${PR_NUMBER}"
  fi
fi

if [[ "$SKIP_MERGE" -eq 0 && -n "$PR_NUMBER" ]]; then
  if [[ "$WAIT_FOR_CHECKS" -eq 1 && "$LOCAL_BUILD" -eq 0 ]]; then
    deadline=$((SECONDS + CHECK_TIMEOUT_MINUTES * 60))
    while [[ $SECONDS -lt $deadline ]]; do
      if gh pr checks "$PR_NUMBER" 2>/dev/null | grep -qE 'fail|cancel'; then
        echo "PR checks failed" >&2
        exit 1
      fi
      if gh pr checks "$PR_NUMBER" 2>/dev/null | grep -qE 'pending|in_progress'; then
        sleep 20
        continue
      fi
      break
    done
  elif [[ "$WAIT_FOR_CHECKS" -eq 1 && "$LOCAL_BUILD" -eq 1 ]]; then
    echo "Skipping PR check wait (--local-build). Run ./scripts/ci-local.sh before publish if needed."
  fi
  gh pr merge "$PR_NUMBER" --merge --delete-branch=false
  # The merge commit exists only on GitHub: copy it to GitLab (origin) so the mirror keeps it.
  git fetch git@github.com:Darknetzz/jotty-android.git main
  # No pipeline for main: the tag pipeline runs the same full checks on this commit.
  if [[ "$SKIP_RELEASE" -eq 0 && "$LOCAL_BUILD" -eq 0 ]]; then
    git push -o ci.skip origin FETCH_HEAD:refs/heads/main
  else
    git push origin FETCH_HEAD:refs/heads/main
  fi
  git fetch origin main
fi

if [[ "$SKIP_RELEASE" -eq 0 && "$LOCAL_BUILD" -eq 0 ]]; then
  # GitLab CI (github-release job) builds the APK and publishes the GitHub release for the tag.
  git fetch origin main
  git rev-parse -q --verify "refs/tags/$TAG" >/dev/null || git tag "$TAG" origin/main
  git push origin "refs/remotes/origin/main:refs/heads/main" "refs/tags/$TAG"
  echo "Pushed $TAG; GitLab CI will publish https://github.com/Darknetzz/jotty-android/releases/tag/${TAG}"
elif [[ "$SKIP_RELEASE" -eq 0 ]]; then
  if gh release view "$TAG" >/dev/null 2>&1; then
    gh release edit "$TAG" --notes-file "$NOTES_FILE"
  else
    gh release create "$TAG" --target main --title "$TAG" --notes-file "$NOTES_FILE"
  fi
  echo "https://github.com/Darknetzz/jotty-android/releases/tag/${TAG}"
  echo "Building release APK locally..."
  APK_PATH="$("$SCRIPT_DIR/build-release-apk.sh" --output-dir "$REPO_ROOT" | tail -n 1)"
  echo "Uploading $APK_PATH to $TAG..."
  gh release upload "$TAG" "$APK_PATH" --clobber
  echo "APK attached to release."
fi

rm -f "$NOTES_FILE"
if [[ "$SKIP_MERGE" -eq 0 ]]; then
  "$SCRIPT_DIR/sync-dev-with-main.sh"
else
  echo "Done. Run ./scripts/sync-dev-with-main.sh after main updates if needed."
fi
