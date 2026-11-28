# Local, private PEMESA test build. Never publish these APKs.
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
if (-not (Test-Path -LiteralPath '.\gradlew.bat')) {
    throw 'Run this script from the PEMESA project root.'
}

$url = (Read-Host 'InfluxDB HTTPS URL').Trim()
$parsed = $null
if (-not [Uri]::TryCreate($url, [UriKind]::Absolute, [ref]$parsed) -or
    $parsed.Scheme -ne 'https' -or -not $parsed.Host -or
    $parsed.UserInfo -or $parsed.Query -or $parsed.Fragment) {
    throw 'Enter a valid HTTPS server URL.'
}
$org = (Read-Host 'InfluxDB organization').Trim()
if (-not $org) { throw 'Organization is required.' }
$secureToken = Read-Host 'InfluxDB write-only API token' -AsSecureString
$ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secureToken)
$names = @('PEMESA_INFLUX_URL', 'PEMESA_INFLUX_ORG', 'PEMESA_INFLUX_TOKEN')
$previous = @{}
foreach ($name in $names) {
    $previous[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
}
try {
    $token = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr).Trim()
    if (-not $token) { throw 'API token is required.' }
    $env:PEMESA_INFLUX_URL = $url
    $env:PEMESA_INFLUX_ORG = $org
    $env:PEMESA_INFLUX_TOKEN = $token

    # Android Studio must already have configured the SDK and Java 17.
    # Use the same local debug signing key for the phone and watch.
    & .\gradlew.bat --no-daemon :app:assembleDebug :wear:assembleDebug
    if ($LASTEXITCODE -ne 0) { throw "Gradle build failed ($LASTEXITCODE)." }

    $out = Join-Path $PSScriptRoot 'build\private-apks'
    New-Item -ItemType Directory -Force -Path $out | Out-Null
    Copy-Item -LiteralPath '.\app\build\outputs\apk\debug\app-debug.apk' -Destination (Join-Path $out 'pemesa-phone-private.apk') -Force
    Copy-Item -LiteralPath '.\wear\build\outputs\apk\debug\wear-debug.apk' -Destination (Join-Path $out 'pemesa-watch-private.apk') -Force
    Write-Host "Private APKs: $out"
    Write-Host 'Install both APKs. Open Settings > InfluxDB and press Save to confirm.'
    Write-Warning 'Keep the phone APK and generated build files private: the embedded token can be extracted.'
} finally {
    foreach ($name in $names) {
        [Environment]::SetEnvironmentVariable($name, $previous[$name], 'Process')
    }
    Remove-Variable token -ErrorAction SilentlyContinue
    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr)
    $secureToken.Dispose()
}
