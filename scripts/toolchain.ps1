# Hilfsfunktionen für den lokalen Paper-Testserver (PowerShell 5.1 oder neuer).
function Assert-ProjectPath([string]$Path, [string]$Root) {
    $prefix = [IO.Path]::GetFullPath($Root).TrimEnd([IO.Path]::DirectorySeparatorChar, [IO.Path]::AltDirectorySeparatorChar) + [IO.Path]::DirectorySeparatorChar
    $resolved = [IO.Path]::GetFullPath($Path)
    if (-not $resolved.StartsWith($prefix, [StringComparison]::OrdinalIgnoreCase)) { throw "Path is outside project: $resolved" }
}

function Initialize-Java {
    $candidates = @()
    if ($env:JAVA_HOME) { $candidates += Join-Path $env:JAVA_HOME 'bin/javac' }
    $javac = Get-Command javac -ErrorAction SilentlyContinue
    if ($javac) { $candidates += $javac.Source }
    if ($env:ProgramFiles) {
        $adoptium = Join-Path $env:ProgramFiles 'Eclipse Adoptium'
        if (Test-Path -LiteralPath $adoptium) {
            $candidates += @(Get-ChildItem -LiteralPath $adoptium -Directory | Sort-Object Name -Descending | ForEach-Object { Join-Path $_.FullName 'bin/javac.exe' })
        }
    }
    foreach ($candidate in $candidates) {
        if (-not (Get-Command $candidate -ErrorAction SilentlyContinue)) { continue }
        $output = & $candidate --version 2>&1
        if ("$output" -match 'javac (\d+)' -and [int]$Matches[1] -ge 25) {
            $env:JAVA_HOME = Split-Path -Parent (Split-Path -Parent (Get-Command $candidate).Source)
            $env:PATH = (Join-Path $env:JAVA_HOME 'bin') + [IO.Path]::PathSeparator + $env:PATH
            Write-Output "JDK: $env:JAVA_HOME"
            return
        }
    }
    throw 'JDK 25 or newer is required to compile the Paper 26.x API. Set JAVA_HOME.'
}

function Resolve-Maven([string]$Requested, [switch]$Offline) {
    if ($Requested) { return (Get-Command $Requested -ErrorAction Stop).Source }
    $command = Get-Command mvn -ErrorAction SilentlyContinue
    if ($command) { return $command.Source }
    $root = Split-Path -Parent $PSScriptRoot
    $local = Join-Path $root '.tools/apache-maven-3.9.11/bin/mvn.cmd'
    if (Test-Path -LiteralPath $local) { return $local }
    if ($env:ProgramFiles) {
        $jetbrains = Join-Path $env:ProgramFiles 'JetBrains'
        if (Test-Path -LiteralPath $jetbrains) {
            foreach ($ide in Get-ChildItem -LiteralPath $jetbrains -Directory | Sort-Object Name -Descending) {
                $bundled = Join-Path $ide.FullName 'plugins/maven/lib/maven3/bin/mvn.cmd'
                if (Test-Path -LiteralPath $bundled) { return $bundled }
            }
        }
    }
    if ($Offline) { throw 'Maven not found. Set -MavenPath or install Maven before using -Offline.' }
    $tools = Join-Path $root '.tools'
    Assert-ProjectPath $tools $root
    New-Item -ItemType Directory -Path $tools -Force | Out-Null
    $archive = Join-Path $tools 'apache-maven-3.9.11-bin.zip'
    $url = 'https://archive.apache.org/dist/maven/maven-3/3.9.11/binaries/apache-maven-3.9.11-bin.zip'
    [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
    Invoke-WebRequest -UseBasicParsing -Uri $url -OutFile $archive
    $checksum = (Invoke-WebRequest -UseBasicParsing -Uri ($url + '.sha512')).Content.Trim().Split(' ')[0]
    if ($checksum -notmatch '^[a-fA-F0-9]{128}$' -or (Get-FileHash -LiteralPath $archive -Algorithm SHA512).Hash -ne $checksum) { throw 'Maven SHA512 verification failed.' }
    Expand-Archive -LiteralPath $archive -DestinationPath $tools -Force
    if (-not (Test-Path -LiteralPath $local)) { throw 'Maven bootstrap failed.' }
    return $local
}
