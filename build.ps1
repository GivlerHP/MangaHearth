param([string]$Sdk)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
. (Join-Path $PSScriptRoot 'scripts\android-sdk.ps1')
$Sdk = Resolve-AndroidSdk $Sdk
Push-Location $PSScriptRoot
try {
    & (Join-Path $PSScriptRoot 'test.ps1') -Sdk $Sdk
    $tools = Get-ChildItem (Join-Path $Sdk 'build-tools') -Directory |
        Where-Object { $_.Name -match '^\d+\.\d+\.\d+$' } |
        Sort-Object { [version]$_.Name } -Descending |
        Select-Object -First 1
    if (!$tools) { throw 'No Android build-tools found. Install Android SDK Build-Tools 36.0.0.' }
    $jar = Get-AndroidPlatformJar $Sdk
    $build = Join-Path $PSScriptRoot 'build'
    New-Item -ItemType Directory -Force $build | Out-Null
    $classOutput = Join-Path (Resolve-Path -LiteralPath $build).Path ([Guid]::NewGuid().ToString('N'))
    New-Item -ItemType Directory -Path $classOutput | Out-Null
    $sources = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot "src") -Recurse -Filter *.java -File | ForEach-Object FullName)
    try {
        & javac -encoding UTF-8 --release 8 -classpath $jar -d $classOutput @sources
        if ($LASTEXITCODE) { throw "javac exited with code $LASTEXITCODE" }
        & jar cf "$build\classes.jar" -C $classOutput .
        if ($LASTEXITCODE) { throw "jar exited with code $LASTEXITCODE" }
    } finally {
        $resolved = (Resolve-Path -LiteralPath $classOutput).Path
        $workspace = (Resolve-Path -LiteralPath $PSScriptRoot).Path
        if ($resolved.StartsWith((Join-Path $workspace 'build') + [IO.Path]::DirectorySeparatorChar,
                [StringComparison]::OrdinalIgnoreCase)) {
            Remove-Item -LiteralPath $resolved -Recurse -Force
        }
    }
    & "$($tools.FullName)\d8.bat" --min-api 24 --lib $jar --output "$build\dex.zip" "$build\classes.jar"
    if ($LASTEXITCODE) { throw "Android build tool exited with code $LASTEXITCODE" }
    & "$($tools.FullName)\aapt2.exe" compile --dir res -o "$build\resources.zip"
    if ($LASTEXITCODE) { throw "Android build tool exited with code $LASTEXITCODE" }
    & "$($tools.FullName)\aapt2.exe" link -I $jar --manifest 'AndroidManifest.xml' -o "$build\unsigned.apk" "$build\resources.zip"
    if ($LASTEXITCODE) { throw "Android build tool exited with code $LASTEXITCODE" }
    Expand-Archive -LiteralPath "$build\dex.zip" -DestinationPath $build -Force
    Push-Location $build
    try { & jar uf unsigned.apk classes.dex } finally { Pop-Location }
    & "$($tools.FullName)\zipalign.exe" -f 4 "$build\unsigned.apk" "$build\aligned.apk"
    if ($LASTEXITCODE) { throw "Android build tool exited with code $LASTEXITCODE" }
    if (!(Test-Path "$build\local-signing.jks")) {
        & keytool -genkeypair -keystore "$build\local-signing.jks" -storepass android -keypass android -alias local -dname 'CN=Manga Reader Local' -keyalg RSA -validity 10000
        if ($LASTEXITCODE) { throw "Android build tool exited with code $LASTEXITCODE" }
    }
    & "$($tools.FullName)\apksigner.bat" sign --ks "$build\local-signing.jks" --ks-pass pass:android --out "$PSScriptRoot\MangaHearth.apk" "$build\aligned.apk"
    if ($LASTEXITCODE) { throw "Android build tool exited with code $LASTEXITCODE" }
    & "$($tools.FullName)\apksigner.bat" verify "$PSScriptRoot\MangaHearth.apk"
    if ($LASTEXITCODE) { throw "Android build tool exited with code $LASTEXITCODE" }
} finally { Pop-Location }
