#Requires -Version 5.1
[CmdletBinding()]
param([string]$JarPath = '')
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$projectRoot = Split-Path -Parent $PSScriptRoot
[xml]$pom = Get-Content -LiteralPath (Join-Path $projectRoot 'pom.xml') -Raw -Encoding UTF8
$version = [string]$pom.project.version
if ($version -notmatch '^v\d+\.\d+\.\d+(-(alpha|beta|preview|rc)(\.\d+)?)?(\+\d{6}-\d{4})?$') { throw 'Invalid canonical project version.' }
foreach ($module in @('common', 'paper')) {
    [xml]$child = Get-Content -LiteralPath (Join-Path $projectRoot "$module/pom.xml") -Raw -Encoding UTF8
    if ([string]$child.project.parent.version -ne $version) { throw "Parent version mismatch: $module" }
}
$readme = Get-Content -LiteralPath (Join-Path $projectRoot 'README.md') -Raw -Encoding UTF8
$handbook = Get-Content -LiteralPath (Join-Path $projectRoot 'docs/index.html') -Raw -Encoding UTF8
$changelog = Get-Content -LiteralPath (Join-Path $projectRoot 'docs/CHANGELOG.md') -Raw -Encoding UTF8
if (-not $readme.StartsWith("# EasySpawners $version")) { throw 'README version differs from POM.' }
if (-not $handbook.Contains('<span class="ver">' + $version + '</span>')) { throw 'Handbook version differs from POM.' }
if (-not $changelog.Contains("## $version ")) { throw 'Current changelog entry missing.' }
foreach ($file in Get-ChildItem -LiteralPath (Join-Path $projectRoot 'common/src/main/java') -Recurse -Filter '*.java') {
    if ([IO.File]::ReadAllText($file.FullName) -match '(?m)^import (org\.bukkit|io\.papermc|net\.kyori)\.') { throw "Paper dependency in common: $($file.Name)" }
}
$python = Get-Command python -ErrorAction SilentlyContinue
if (-not $python) { $python = Get-Command python3 -ErrorAction Stop }
& $python.Source (Join-Path $PSScriptRoot 'render-docs.py') --check
if ($LASTEXITCODE -ne 0) { throw 'Generated handbook is outdated or invalid.' }
Write-Output "Project, module boundaries and documentation verified: $version"
if (-not $JarPath) { return }
$resolvedJar = (Resolve-Path -LiteralPath $JarPath).Path
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [IO.Compression.ZipFile]::OpenRead($resolvedJar)
function Read-ZipText([string]$Name) {
    $entry = $archive.GetEntry($Name)
    if (-not $entry) { throw "JAR entry missing: $Name" }
    $reader = [IO.StreamReader]::new($entry.Open())
    try { return $reader.ReadToEnd() } finally { $reader.Dispose() }
}
try {
    $names = @($archive.Entries | ForEach-Object FullName)
    foreach ($required in @('plugin.yml', 'config/general.yml', 'config/messages.yml', 'config/gui.yml', 'config/spawners.yml', 'config/commands.yml',
        'de/lightrixx/easyspawners/EasySpawnersPlugin.class',
        'de/lightrixx/easyspawners/model/SpawnerState.class',
        'de/lightrixx/easyspawners/util/PluginVersion.class',
        'de/lightrixx/easyspawners/lib/hikari/HikariDataSource.class',
        'de/lightrixx/easyspawners/lib/mysql/cj/jdbc/Driver.class',
        'META-INF/services/java.sql.Driver')) {
        if ($required -notin $names) { throw "JAR entry missing: $required" }
    }
    foreach ($prefix in @('org/bukkit/', 'io/papermc/', 'net/kyori/', 'org/slf4j/', 'org/yaml/', 'com/google/gson/', 'org/junit/', 'org/mockito/', 'org/h2/', 'de/Minefalo/', 'com/mysql/', 'com/zaxxer/hikari/')) {
        if ($names | Where-Object { $_.StartsWith($prefix) }) { throw "Unwanted or unrelocated dependency: $prefix" }
    }
    if (-not (Read-ZipText 'plugin.yml').Contains("version: '$version'")) { throw 'Wrong plugin metadata version.' }
    if (-not (Read-ZipText 'META-INF/MANIFEST.MF').Contains("Implementation-Version: $version")) { throw 'Wrong implementation version.' }
    if (-not (Read-ZipText 'META-INF/services/java.sql.Driver').Contains('de.lightrixx.easyspawners.lib.mysql.cj.jdbc.Driver')) { throw 'JDBC service was not relocated.' }
    $bytes = [IO.MemoryStream]::new()
    $stream = $archive.GetEntry('de/lightrixx/easyspawners/storage/MysqlStore.class').Open()
    try { $stream.CopyTo($bytes); $poolClass = [Text.Encoding]::UTF8.GetString($bytes.ToArray()) }
    finally { $stream.Dispose(); $bytes.Dispose() }
    if (-not $poolClass.Contains('de.lightrixx.easyspawners.lib.mysql.cj.jdbc.Driver')) { throw 'Pool uses an unrelocated JDBC driver.' }
    foreach ($name in @('de/lightrixx/easyspawners/EasySpawnersPlugin.class', 'de/lightrixx/easyspawners/model/SpawnerState.class')) {
        $stream = $archive.GetEntry($name).Open()
        try { $header = [byte[]]::new(8); if ($stream.Read($header, 0, 8) -ne 8) { throw 'Invalid class file.' } }
        finally { $stream.Dispose() }
        $major = ([int]$header[6] -shl 8) -bor [int]$header[7]
        $expected = 44 + [int]$pom.project.properties.'maven.compiler.release'
        if ($major -ne $expected) { throw "Wrong Java target in $name : $major (expected $expected)." }
    }
    Write-Output "JAR metadata, common classes, services and dependency isolation verified: $resolvedJar"
} finally { $archive.Dispose() }
& java '-cp' $resolvedJar (Join-Path $PSScriptRoot 'JdbcSmoke.java')
if ($LASTEXITCODE -ne 0) { throw 'JDBC class loading failed.' }
Write-Output 'Relocated JDBC driver loaded without opening a database connection.'
