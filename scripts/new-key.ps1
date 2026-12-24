# Makes the key that signs every version of the app. Once, and never again: without this key no phone accepts an update.
# It asks for a password. Only the owner types it, and it is not kept anywhere.
param([Parameter(Mandatory)][string]$Folder)
$ErrorActionPreference = 'Stop'
$file = Join-Path $Folder 'hed-release.p12'
if (Test-Path $file) { throw "There is a key in $file already. It was not touched." }
$keytool = Get-ChildItem 'C:\Program Files\*\jdk-21*\bin\keytool.exe' | Select-Object -First 1
if (-not $keytool) { throw 'JDK 21 was not found.' }
New-Item -ItemType Directory -Force $Folder | Out-Null
& $keytool -genkeypair -keystore $file -storetype PKCS12 -alias hed -keyalg RSA -keysize 4096 -sigalg SHA256withRSA -validity 10950 -dname 'CN=Solvaris'
if ($LASTEXITCODE -ne 0) { throw 'The key was not made.' }
Write-Host "Done: $file. Copy it to another drive now, and keep the password apart from it." -ForegroundColor Green
