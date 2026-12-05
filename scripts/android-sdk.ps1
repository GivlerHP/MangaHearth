function Resolve-AndroidSdk([string]$Sdk) {
    if (!$Sdk) { $Sdk = $env:ANDROID_HOME }
    if (!$Sdk) { $Sdk = $env:ANDROID_SDK_ROOT }
    if (!$Sdk -or !(Test-Path -LiteralPath $Sdk -PathType Container)) {
        throw 'Android SDK not found. Set ANDROID_HOME or pass -Sdk to the script.'
    }
    (Resolve-Path -LiteralPath $Sdk).Path
}

function Get-AndroidPlatformJar([string]$Sdk) {
    $platforms = Join-Path $Sdk 'platforms'
    if (!(Test-Path -LiteralPath $platforms -PathType Container)) {
        throw 'No Android SDK platforms installed. Install Android SDK Platform 36.'
    }
    $platform = Get-ChildItem -LiteralPath $platforms -Directory |
        Where-Object { $_.Name -match '^android-\d+$' -and (Test-Path (Join-Path $_.FullName 'android.jar')) } |
        Sort-Object { [int]($_.Name -replace '^android-', '') } -Descending |
        Select-Object -First 1
    if (!$platform) { throw 'No android.jar found. Install Android SDK Platform 36.' }
    Join-Path $platform.FullName 'android.jar'
}
