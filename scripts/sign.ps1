# Signs a release build. apksigner asks for the password by itself, and only the owner types it.
param([Parameter(Mandatory)][string]$Key, [Parameter(Mandatory)][string]$Unsigned, [Parameter(Mandatory)][string]$Out)
$ErrorActionPreference = 'Stop'
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\Sdk" }
$tools = (Get-ChildItem "$sdk\build-tools" -Directory | Where-Object Name -Match '^\d+\.\d+\.\d+$' | Sort-Object { [version]$_.Name } | Select-Object -Last 1).FullName
if (-not $env:JAVA_HOME) { $env:JAVA_HOME = (Get-ChildItem 'C:\Program Files\*\jdk-21*' -Directory | Select-Object -First 1).FullName }
$aligned = "$Out.aligned"
& "$tools\zipalign.exe" -f -P 16 4 $Unsigned $aligned
if ($LASTEXITCODE -ne 0) { throw 'zipalign failed.' }
try {
    & "$tools\apksigner.bat" sign --ks $Key --ks-key-alias hed --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false --out $Out $aligned
    if ($LASTEXITCODE -ne 0) { throw 'It was not signed.' }
} finally { Remove-Item $aligned -ErrorAction SilentlyContinue }
& "$tools\apksigner.bat" verify --print-certs $Out | Select-String 'SHA-256'
Write-Host "Done: $Out" -ForegroundColor Green
