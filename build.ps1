param([string[]]$Tasks = @('assembleDebug'))
$ErrorActionPreference = 'Stop'
$studioJava = 'C:/Program Files/Android/Android Studio/jbr'
if (Test-Path -LiteralPath $studioJava) { $env:JAVA_HOME = $studioJava }
if (!$env:ANDROID_HOME) { $env:ANDROID_HOME = "$env:LOCALAPPDATA/Android/Sdk" }
Push-Location $PSScriptRoot
try {
    & ./gradlew.bat @Tasks --console=plain
    exit $LASTEXITCODE
} finally { Pop-Location }
