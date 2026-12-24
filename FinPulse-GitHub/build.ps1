$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot
if (-not $env:JAVA_HOME) { throw "Укажите JAVA_HOME на JDK 21 или используйте Gradle JDK из Android Studio" }
.\gradlew.bat :core:model:test :app:assembleDebug
exit $LASTEXITCODE
