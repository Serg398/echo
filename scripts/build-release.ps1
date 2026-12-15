param([ValidateSet('arm', 'arm64-v8a', 'armeabi-v7a')][string]$Abi = 'arm')
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
if (-not $env:JAVA_HOME -and (Test-Path 'C:\Program Files\Android\Android Studio\jbr')) {
    $env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
}
$java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin\java.exe' } else { (Get-Command java).Source }
if (-not $env:ANDROID_HOME) { $env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
Push-Location $root
try {
    $arguments = @('-jar', 'gradle/wrapper/gradle-wrapper.jar', 'testFullDebugUnitTest', 'testLiteDebugUnitTest', 'lintFullRelease', 'lintLiteRelease', 'prepareRelease', '--no-configuration-cache', '--console=plain')
    $arguments += "-PtargetAbi=$Abi"
    & $java @arguments
    if ($LASTEXITCODE -ne 0) { throw 'Release build failed.' }
    $version = (ConvertFrom-StringData (Get-Content version.properties -Raw)).versionName
    $signer = Join-Path $env:ANDROID_HOME 'build-tools\36.0.0\lib\apksigner.jar'
    foreach ($name in @('Echo', 'Echo-Lite')) {
        $apk = "build/release/$name-$version.apk"
        & $java --enable-native-access=ALL-UNNAMED -jar $signer verify --verbose --print-certs $apk
        if ($LASTEXITCODE -ne 0) { throw 'APK signature verification failed.' }
        $expected = ((Get-Content "$apk.sha256" -Raw) -split '\s+')[0]
        if ((Get-FileHash $apk -Algorithm SHA256).Hash -ne $expected) { throw 'APK checksum mismatch.' }
        Write-Output "Release ready: $apk"
    }
} finally { Pop-Location }
