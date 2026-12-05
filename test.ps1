param(
    [string]$Sdk,
    [string]$Collection = ''
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
. (Join-Path $PSScriptRoot 'scripts\android-sdk.ps1')
$Sdk = Resolve-AndroidSdk $Sdk
$platformJar = Get-AndroidPlatformJar $Sdk
$classes = Join-Path $PSScriptRoot 'build\test-classes'
New-Item -ItemType Directory -Force $classes | Out-Null
$sources = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot "src") -Recurse -Filter *.java -File | ForEach-Object FullName)
& javac -encoding UTF-8 --release 8 -classpath $platformJar -d $classes `
    @sources (Join-Path $PSScriptRoot 'tests\ReaderTests.java')
if ($LASTEXITCODE) { throw "javac exited with code $LASTEXITCODE" }
$testArguments = @()
if ($Collection) { $testArguments += (Resolve-Path -LiteralPath $Collection).Path }
& java "-Djava.io.tmpdir=$classes" -classpath "$platformJar;$classes" com.local.mangareader.ReaderTests @testArguments
if ($LASTEXITCODE) { throw "Reader tests exited with code $LASTEXITCODE" }
