#Requires -Version 5.1
[CmdletBinding()]
param(
    [Parameter(Mandatory=$true)][string]$PaperJar,
    [Parameter(Mandatory=$true)][string]$EconomySystemJar,
    [string]$ServerPath = (Join-Path (Split-Path -Parent $PSScriptRoot) 'test-server'),
    [switch]$Start,
    [switch]$AcceptEula,
    [ValidateSet('paper', 'paper-1.21')][string]$Variant = 'paper'
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
. (Join-Path $PSScriptRoot 'toolchain.ps1')
$root = Split-Path -Parent $PSScriptRoot
$server = [IO.Path]::GetFullPath($ServerPath)
Assert-ProjectPath $server $root
[xml]$pom = Get-Content -LiteralPath (Join-Path $root 'pom.xml') -Raw -Encoding UTF8
$plugin = Join-Path $root ("dist/EasySpawners-" + $pom.project.version + '-' + $Variant + '.jar')
foreach ($jar in @($PaperJar, $EconomySystemJar, $plugin)) { if (-not (Test-Path -LiteralPath $jar -PathType Leaf)) { throw "Benötigte JAR fehlt: $jar" } }
if ((Test-Path -LiteralPath $server) -and @(Get-ChildItem -LiteralPath $server -Force).Count -gt 0) { throw 'Der Testordner ist nicht leer. Dieses Skript erstellt nur eine neue, getrennte Installation.' }
New-Item -ItemType Directory -Path (Join-Path $server 'plugins') -Force | Out-Null
Copy-Item -LiteralPath $PaperJar -Destination (Join-Path $server 'server.jar')
Copy-Item -LiteralPath $EconomySystemJar -Destination (Join-Path $server 'plugins/EconomySystem.jar')
Copy-Item -LiteralPath $plugin -Destination (Join-Path $server 'plugins/EasySpawners.jar')
$encoding = [Text.UTF8Encoding]::new($false)
$eula = if ($AcceptEula) { 'eula=true' } else { 'eula=false' }
[IO.File]::WriteAllText((Join-Path $server 'eula.txt'), "# https://aka.ms/MinecraftEULA`n$eula`n", $encoding)
[IO.File]::WriteAllText((Join-Path $server 'server.properties'), "server-ip=127.0.0.1`nserver-port=25566`nonline-mode=true`nmax-players=8`nmotd=EasySpawners Development`n", $encoding)
$settings = Join-Path $server 'plugins/EasySpawners/config'
New-Item -ItemType Directory -Path $settings -Force | Out-Null
foreach ($file in Get-ChildItem -LiteralPath (Join-Path $root 'paper/src/main/resources/config') -Filter '*.yml') { Copy-Item -LiteralPath $file.FullName -Destination $settings }
Write-Output "Vorbereitet: $server"
Write-Output 'Vor dem Test MySQL und EconomySystem einrichten. Die Anleitung steht in docs/index.html#/entwicklung.'
if ($Start) {
    if (-not $AcceptEula) { throw 'Vor dem Start die Minecraft-EULA lesen und mit -AcceptEula bestätigen.' }
    Initialize-Java
    Push-Location -LiteralPath $server
    try { & java '-Xms1G' '-Xmx2G' '-jar' 'server.jar' '--nogui'; if ($LASTEXITCODE -ne 0) { throw 'Paper wurde mit einem Fehler beendet.' } }
    finally { Pop-Location }
}
