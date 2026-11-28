#Requires -Version 5.1
[CmdletBinding()]
param(
    [Parameter(Mandatory=$true)][string]$PaperJar,
    [Parameter(Mandatory=$true)][string]$EconomySystemJar,
    [string]$ServerPath = (Join-Path (Split-Path -Parent $PSScriptRoot) 'test-server'),
    [switch]$Start,
    [switch]$AcceptEula
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
. (Join-Path $PSScriptRoot 'toolchain.ps1')
$root = Split-Path -Parent $PSScriptRoot
$server = [IO.Path]::GetFullPath($ServerPath)
Assert-ProjectPath $server $root
[xml]$pom = Get-Content -LiteralPath (Join-Path $root 'pom.xml') -Raw -Encoding UTF8
$plugin = Join-Path $root ("dist/EasySpawners-" + $pom.project.version + '-paper.jar')
foreach ($jar in @($PaperJar, $EconomySystemJar, $plugin)) { if (-not (Test-Path -LiteralPath $jar -PathType Leaf)) { throw "Required JAR missing: $jar" } }
if ((Test-Path -LiteralPath $server) -and @(Get-ChildItem -LiteralPath $server -Force).Count -gt 0) { throw 'Test folder is not empty. Reuse it manually; this helper creates a new isolated setup.' }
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
Write-Output "Prepared: $server"
Write-Output 'Configure local MySQL and EconomySystem before testing. See docs/index.html#/entwicklung.'
if ($Start) {
    if (-not $AcceptEula) { throw 'Starting requires explicit -AcceptEula after reading the Minecraft EULA.' }
    Initialize-Java
    Push-Location -LiteralPath $server
    try { & java '-Xms1G' '-Xmx2G' '-jar' 'server.jar' '--nogui'; if ($LASTEXITCODE -ne 0) { throw 'Paper exited with an error.' } }
    finally { Pop-Location }
}
