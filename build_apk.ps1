param(
    [string]$SdkRoot = "..\android_build\sdk",
    [string]$KeystorePath = "..\android_build\debug.keystore",
    [string]$KeyAlias = "androiddebugkey",
    [string]$KeyPass = "android"
)

$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

$bt = Join-Path $SdkRoot "build-tools\35.0.0"
$aj = Join-Path $SdkRoot "platforms\android-35\android.jar"

New-Item -ItemType Directory -Force -Path "build\classes", "build\dex", "release" | Out-Null

& "$bt\aapt2.exe" compile --dir res -o build\res.zip
javac --release 11 -classpath $aj -d build\classes src\com\eink\weather\MainActivity.java

$classFiles = Get-ChildItem -Recurse build\classes -Filter *.class | ForEach-Object { $_.FullName }
& "$bt\d8.bat" --lib $aj --output build\dex $classFiles

& "$bt\aapt2.exe" link --auto-add-overlay --manifest AndroidManifest.xml -I $aj -A assets build\res.zip -o build\unaligned.apk

Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open((Resolve-Path build\unaligned.apk).Path, 'Update')
$entry = $zip.GetEntry('classes.dex')
if ($entry) { $entry.Delete() }
[System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
    $zip,
    (Resolve-Path build\dex\classes.dex).Path,
    'classes.dex',
    [System.IO.Compression.CompressionLevel]::Optimal
) | Out-Null
$zip.Dispose()

& "$bt\zipalign.exe" -f -p 4 build\unaligned.apk build\aligned.apk
& "$bt\apksigner.bat" sign --ks $KeystorePath --ks-key-alias $KeyAlias --ks-pass "pass:$KeyPass" --key-pass "pass:$KeyPass" --out release\EinkWeather.apk build\aligned.apk
& "$bt\apksigner.bat" verify release\EinkWeather.apk

Write-Host "Built and verified: release\EinkWeather.apk"
