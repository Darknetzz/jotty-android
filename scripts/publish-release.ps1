# After release.ps1: push dev, open dev→main PR, merge, push tag vX.Y.Z (GitLab CI publishes the
# GitHub release + APK). Use -LocalBuild to create the release and upload the APK from this machine.
param(
    [string]$Version,
    [switch]$DryRun,
    [switch]$SkipPush,
    [switch]$SkipPr,
    [switch]$SkipMerge,
    [switch]$SkipRelease,
    [switch]$WaitForChecks,
    [switch]$LocalBuild,
    [int]$CheckTimeoutMinutes = 20
)

$ErrorActionPreference = "Stop"
# origin is GitLab, so gh can't infer the GitHub repo from the remotes.
if (-not $env:GH_REPO) { $env:GH_REPO = "Darknetzz/jotty-android" }

function Get-RepoRoot {
    if ($PSScriptRoot) {
        return (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
    }
    return (Get-Location).Path
}

function Get-VersionNameFromGradle {
    param([string]$GradlePath)
    $content = Get-Content -Raw -LiteralPath $GradlePath
    if ($content -notmatch '(?m)^VERSION_NAME=(.+)\r?$') {
        throw "VERSION_NAME not found in gradle.properties"
    }
    return $Matches[1].Trim()
}

function Get-ChangelogSection {
    param(
        [string]$ChangelogPath,
        [string]$VersionName
    )
    $content = Get-Content -Raw -LiteralPath $ChangelogPath
    $escaped = [regex]::Escape($VersionName)
    $pattern = "(?ms)^## \[$escaped\] - [^\r\n]+\r?\n\r?\n(.*?)(?=^---\r?\n\r?\n## |\z)"
    if ($content -match $pattern) {
        return $Matches[1].Trim()
    }
    throw "Could not find changelog section ## [$VersionName] in CHANGELOG.md"
}

function Assert-GhAvailable {
    $null = Get-Command gh -ErrorAction Stop
    gh auth status 2>&1 | Out-Null
    if ($LASTEXITCODE -ne 0) {
        throw "gh is not authenticated. Run: gh auth login"
    }
}

function Wait-PrChecks {
    param(
        [int]$PrNumber,
        [int]$TimeoutMinutes
    )
    $deadline = (Get-Date).AddMinutes($TimeoutMinutes)
    while ((Get-Date) -lt $deadline) {
        $json = gh pr checks $PrNumber --json name,state 2>$null
        if ($LASTEXITCODE -ne 0) {
            Start-Sleep -Seconds 15
            continue
        }
        $checks = $json | ConvertFrom-Json
        if ($checks.Count -eq 0) {
            Start-Sleep -Seconds 15
            continue
        }
        $pending = @($checks | Where-Object { $_.state -in @("PENDING", "IN_PROGRESS", "QUEUED", "WAITING") })
        $failed =
            @(
                $checks |
                    Where-Object {
                        $_.state -in @("FAILURE", "ERROR", "CANCELLED", "TIMED_OUT") -and
                            $_.name -notlike "GitGuardian*"
                    }
            )
        if ($failed.Count -gt 0) {
            throw "PR #$PrNumber has failing checks: $($failed.name -join ', ')"
        }
        $ggFailed = @($checks | Where-Object { $_.name -like "GitGuardian*" -and $_.state -match "FAIL" })
        if ($ggFailed.Count -gt 0) {
            Write-Warning "GitGuardian reported failures (often test-fixture false positives). Fix or merge manually if required."
        }
        if ($pending.Count -eq 0) {
            Write-Host "All PR checks passed."
            return
        }
        Write-Host "Waiting for checks ($($pending.Count) pending)..."
        Start-Sleep -Seconds 20
    }
    throw "Timed out after ${TimeoutMinutes}m waiting for PR checks."
}

$repoRoot = Get-RepoRoot
Set-Location $repoRoot

$gradlePath = Join-Path $repoRoot "gradle.properties"
$changelogPath = Join-Path $repoRoot "CHANGELOG.md"

if (-not $Version) {
    $Version = Get-VersionNameFromGradle -GradlePath $gradlePath
}
$tag = "v$Version"

$status = git status --porcelain
if ($status) {
    throw "Working tree is not clean. Commit release prep first, then run publish-release.ps1"
}

$branch = (git branch --show-current).Trim()
if ($branch -ne "dev") {
    throw "Expected to be on branch 'dev' (current: '$branch')."
}

Assert-GhAvailable

$changelogBody = Get-ChangelogSection -ChangelogPath $changelogPath -VersionName $Version
$releaseNotesPath = Join-Path $repoRoot ".gh-release-$Version.md"
$installBlurb = @"
## Install

Download **`jotty-android-$Version.apk`** from this release.

**Full changelog:** https://github.com/Darknetzz/jotty-android/blob/v$Version/CHANGELOG.md

---

"@
$releaseNotes = $installBlurb + $changelogBody

if ($DryRun) {
    Write-Host "[DryRun] Version=$Version tag=$tag branch=$branch"
    Write-Host "[DryRun] Would write $releaseNotesPath and publish release notes ($($releaseNotes.Length) chars)"
    if (-not $SkipPush) { Write-Host "[DryRun] Would: git push origin dev" }
    if (-not $SkipPr) { Write-Host "[DryRun] Would: gh pr create --base main --head dev --title Release $Version" }
    if (-not $SkipMerge) { Write-Host "[DryRun] Would: gh pr merge (after checks)" }
    if (-not $SkipRelease) {
        if ($LocalBuild) {
            Write-Host "[DryRun] Would: gh release create $tag --target main + build and upload APK locally"
        } else {
            Write-Host "[DryRun] Would: git push origin main + tag $tag (GitLab CI publishes the release)"
        }
    }
    exit 0
}

if (-not $SkipPush) {
    Write-Host "Pushing dev..."
    # The pushes below start full pipelines for the merged commit (tag, then dev), so skip this one.
    if (-not $SkipPr -and -not $SkipMerge) {
        git push -o ci.skip origin dev
    } else {
        git push origin dev
    }
}

# GitHub is a GitLab push mirror: the GitHub PR below needs GitHub dev to have the new commits.
$devSha = (git rev-parse dev).Trim()
$deadline = (Get-Date).AddMinutes(10)
while ((gh api "repos/Darknetzz/jotty-android/commits/dev" --jq .sha 2>$null) -ne $devSha) {
    if ((Get-Date) -ge $deadline) { throw "GitHub dev is not at $devSha after 10 min: check the GitLab push mirror." }
    Write-Host "Waiting for the GitLab push mirror to copy dev to GitHub..."
    Start-Sleep -Seconds 10
}

$prNumber = $null
if (-not $SkipPr) {
    $existing = gh pr list --base main --head dev --state open --json number --jq '.[0].number' 2>$null
    if ($existing) {
        $prNumber = [int]$existing
        Write-Host "Using existing PR #$prNumber (dev → main)."
    } else {
        $prTitle = "Release v$Version"
        $prBody = @"
## Summary

Stable release **v$Version** (`gradle.properties` / CHANGELOG).

## Test plan

- [ ] CI green on this PR
- [ ] Merge to ``main``
- [ ] GitHub release ``$tag`` published (GitLab CI ``github-release`` job attaches APK)
- [ ] ``dev`` fast-forwards to ``main`` (sync-dev-with-main)

See [CHANGELOG.md](https://github.com/Darknetzz/jotty-android/blob/dev/CHANGELOG.md) on ``dev`` for full notes.
"@
        $prUrl = gh pr create --base main --head dev --title $prTitle --body $prBody
        if ($prUrl -match '/pull/(\d+)') {
            $prNumber = [int]$Matches[1]
        } else {
            throw "Could not parse PR number from: $prUrl"
        }
        Write-Host "Created PR #$prNumber"
    }
}

if (-not $SkipMerge -and $prNumber) {
    if ($WaitForChecks -and -not $LocalBuild) {
        Wait-PrChecks -PrNumber $prNumber -TimeoutMinutes $CheckTimeoutMinutes
    } elseif ($WaitForChecks -and $LocalBuild) {
        Write-Host "Skipping PR check wait (-LocalBuild). Run .\scripts\ci-local.ps1 before publish if needed."
    }
    Write-Host "Merging PR #$prNumber..."
    gh pr merge $prNumber --merge --delete-branch=false
    if ($LASTEXITCODE -ne 0) { throw "gh pr merge failed" }
    # The merge commit exists only on GitHub: copy it to GitLab (origin) so the mirror keeps it.
    git fetch git@github.com:Darknetzz/jotty-android.git main
    if ($LASTEXITCODE -ne 0) { throw "Failed to fetch main from GitHub" }
    # No pipeline for main: the tag pipeline runs the same full checks on this commit.
    if (-not $SkipRelease -and -not $LocalBuild) {
        git push -o ci.skip origin FETCH_HEAD:refs/heads/main
    } else {
        git push origin FETCH_HEAD:refs/heads/main
    }
    if ($LASTEXITCODE -ne 0) { throw "Failed to push the merged main to origin" }
    git fetch origin main
}

if (-not $SkipRelease -and -not $LocalBuild) {
    # GitLab CI (github-release job) builds the APK and publishes the GitHub release for the tag.
    git fetch origin main
    git rev-parse -q --verify "refs/tags/$tag" | Out-Null
    if ($LASTEXITCODE -ne 0) { git tag $tag origin/main }
    git push origin "refs/remotes/origin/main:refs/heads/main" "refs/tags/$tag"
    if ($LASTEXITCODE -ne 0) { throw "Failed to push $tag" }
    Write-Host "Pushed $tag; GitLab CI will publish https://github.com/Darknetzz/jotty-android/releases/tag/$tag"
} elseif (-not $SkipRelease) {
    Set-Content -LiteralPath $releaseNotesPath -Value $releaseNotes -NoNewline
    try {
        $prevEap = $ErrorActionPreference
        $ErrorActionPreference = "Continue"
        gh release view $tag 2>&1 | Out-Null
        $releaseExists = $LASTEXITCODE -eq 0
        $ErrorActionPreference = $prevEap
        if ($releaseExists) {
            Write-Host "Release $tag already exists; updating notes only."
            gh release edit $tag --notes-file $releaseNotesPath
        } else {
            Write-Host "Publishing GitHub release $tag (target: main)..."
            gh release create $tag --target main --title $tag --notes-file $releaseNotesPath
        }
        Write-Host "Release: https://github.com/Darknetzz/jotty-android/releases/tag/$tag"
        Write-Host "Building release APK locally..."
        $apkPath = & (Join-Path $repoRoot "scripts/build-release-apk.ps1") -OutputDir $repoRoot | Select-Object -Last 1
        if (-not (Test-Path -LiteralPath $apkPath)) {
            throw "Build did not produce APK at: $apkPath"
        }
        Write-Host "Uploading $apkPath to $tag..."
        gh release upload $tag $apkPath --clobber
        Write-Host "APK attached to release."
    } finally {
        Remove-Item -LiteralPath $releaseNotesPath -ErrorAction SilentlyContinue
    }
}

if (-not $SkipMerge) {
    Write-Host "Syncing dev to main locally..."
    & (Join-Path $repoRoot "scripts/sync-dev-with-main.ps1")
} else {
    Write-Host "Done. Run .\scripts\sync-dev-with-main.ps1 after main updates."
}
