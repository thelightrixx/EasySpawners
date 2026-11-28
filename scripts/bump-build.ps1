#Requires -Version 5.1
[CmdletBinding()]
param(
    [Alias('Base')][string]$Version = '',
    [ValidateSet('', 'patch', 'minor', 'major')][string]$Increment = '',
    [string]$Build = '',
    [string]$ProjectPath = (Split-Path -Parent $PSScriptRoot)
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$root = (Resolve-Path -LiteralPath $ProjectPath).Path
[xml]$pom = Get-Content -LiteralPath (Join-Path $root 'pom.xml') -Raw -Encoding UTF8
$old = [string]$pom.project.version
if (-not $Version -and -not $Increment -and -not $Build) { Write-Output "Version unchanged: $old"; return }
if ($Version -and $Increment) { throw 'Use Version or Increment, not both.' }
$new = if ($Version) { $Version.Trim() } else { $old.Split('+')[0] }
if ($new -notmatch '^v(\d+)\.(\d+)\.(\d+)(-(alpha|beta|preview|rc)(\.\d+)?)?$') { throw 'Expected vMAJOR.MINOR.PATCH[-alpha|beta|preview|rc[.N]].' }
$new = $new.ToLowerInvariant()
if ($Increment) {
    $major = [int]$Matches[1]; $minor = [int]$Matches[2]; $patch = [int]$Matches[3]; $channel = $Matches[4]
    switch ($Increment) {
        'major' { $major++; $minor = 0; $patch = 0 }
        'minor' { $minor++; $patch = 0 }
        'patch' { $patch++ }
    }
    $new = "v$major.$minor.$patch$channel"
}
if ($Build) {
    $parsedBuild = [datetime]::MinValue
    if (-not [datetime]::TryParseExact($Build, 'ddMMyy-HHmm', [Globalization.CultureInfo]::InvariantCulture, [Globalization.DateTimeStyles]::None, [ref]$parsedBuild)) { throw 'Build must be a valid date DDMMYY-HHMM.' }
    $new += '+' + $Build
}
if ($new -eq $old) { Write-Output "Version unchanged: $old"; return }
$files = @('pom.xml', 'common/pom.xml', 'paper/pom.xml', 'README.md', 'docs/CHANGELOG.md', 'docs/pages/changelog.html', 'docs/REFERENZABGLEICH.md')
$updates = @{}
foreach ($relative in $files) {
    $path = Join-Path $root $relative
    if (-not (Test-Path -LiteralPath $path)) { throw "Version file missing: $relative" }
    $text = [IO.File]::ReadAllText($path)
    if (-not $text.Contains($old)) { throw "Current version missing: $relative" }
    $updates[$path] = if ($relative -like '*changelog*' -or $relative -eq 'docs/CHANGELOG.md') {
        ([regex]::new([regex]::Escape($old))).Replace($text, $new, 1)
    } else { $text.Replace($old, $new) }
}
$python = Get-Command python -ErrorAction Stop
foreach ($entry in $updates.GetEnumerator()) { [IO.File]::WriteAllText($entry.Key, $entry.Value, [Text.UTF8Encoding]::new($false)) }
& $python.Source (Join-Path $root 'scripts/render-docs.py') --root $root
if ($LASTEXITCODE -ne 0) { throw 'Documentation render failed. Review version files before building.' }
Write-Output "Version: $old -> $new"
