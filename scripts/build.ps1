#Requires -Version 5.1
[CmdletBinding()]
param(
    [string]$MavenPath = '',
    [string]$PaperApiVersion = '',
    [switch]$Offline,
    [switch]$SkipTests,
    [switch]$CI
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$projectRoot = Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'toolchain.ps1')
Push-Location -LiteralPath $projectRoot
try {
    Initialize-Java
    $maven = Resolve-Maven -Requested $MavenPath -Offline:$Offline
    & (Join-Path $PSScriptRoot 'verify-project.ps1')
    foreach ($module in @('', 'common', 'paper')) {
        $cleanTarget = [IO.Path]::GetFullPath((Join-Path (Join-Path $projectRoot $module) 'target'))
        Assert-ProjectPath $cleanTarget $projectRoot
    }
    $mavenArgs = @('-B', '-ntp', '-pl', 'paper', '-am')
    if ($Offline) { $mavenArgs += '-o' }
    if ($SkipTests) { $mavenArgs += '-DskipTests' }
    if ($PaperApiVersion) { $mavenArgs += "-Dpaper.version=$PaperApiVersion" }
    $mavenArgs += @('clean', 'verify')
    & $maven @mavenArgs
    if ($LASTEXITCODE -ne 0) { throw "Maven failed: $LASTEXITCODE" }
    [xml]$pom = Get-Content -LiteralPath (Join-Path $projectRoot 'pom.xml') -Raw -Encoding UTF8
    $version = [string]$pom.project.version
    $name = "EasySpawners-$version-paper.jar"
    $jar = Join-Path $projectRoot "paper/target/$name"
    & (Join-Path $PSScriptRoot 'verify-project.ps1') -JarPath $jar
    $dist = Join-Path $projectRoot 'dist'
    New-Item -ItemType Directory -Path $dist -Force | Out-Null
    Copy-Item -LiteralPath $jar -Destination (Join-Path $dist $name) -Force
    Copy-Item -LiteralPath $jar -Destination (Join-Path $projectRoot "EasySpawners-$version-(paper).jar") -Force
    $hash = (Get-FileHash -LiteralPath (Join-Path $dist $name) -Algorithm SHA256).Hash.ToLowerInvariant()
    [IO.File]::WriteAllText((Join-Path $dist 'SHA256SUMS.txt'), "$hash  $name`n", [Text.UTF8Encoding]::new($false))
    Write-Output "Ready: $name ($hash)"
    if ($SkipTests) { Write-Warning 'Tests were explicitly skipped; this is not a verified release build.' }
} finally { Pop-Location }
