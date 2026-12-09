param(
    [string]$OutputDirectory = "build_out",
    [string]$SdkRoot = "..\android_build\sdk",
    [string]$KeystorePath = "..\android_build\debug.keystore",
    [string]$KeyAlias = "androiddebugkey",
    [string]$KeyPass = "android"
)

$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

$bt = Join-Path $SdkRoot "build-tools\35.0.0"
$aj = Join-Path $SdkRoot "platforms\android-35\android.jar"

$outDir = if ([System.IO.Path]::IsPathRooted($OutputDirectory)) {
    [System.IO.Path]::GetFullPath($OutputDirectory)
} else {
    [System.IO.Path]::GetFullPath((Join-Path $PSScriptRoot $OutputDirectory))
}
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$temp = Join-Path $outDir ("work-" + [guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Path $temp | Out-Null
$aaptTemp = Resolve-Path -Relative -LiteralPath $temp
foreach ($dir in "obj", "dex", "gen", "res_zip") {
    New-Item -ItemType Directory -Path "$temp\$dir" | Out-Null
}
& "$bt\aapt2.exe" compile --dir res -o "$aaptTemp\res_zip\res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile res failed" }
& "$bt\aapt2.exe" link --manifest AndroidManifest.xml -I $aj -A assets --java "$aaptTemp\gen" "$aaptTemp\res_zip\res.zip" -o "$aaptTemp\unsigned.apk"
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

$javaFiles = Get-ChildItem -Recurse src, "$temp\gen" -Filter *.java | ForEach-Object FullName

javac --release 11 -encoding UTF-8 -classpath $aj -d "$temp\obj" $javaFiles
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

# 3. Dex & Package
$classFiles = Get-ChildItem -Recurse "$temp\obj" -Filter *.class | ForEach-Object { $_.FullName }
& "$bt\d8.bat" --min-api 26 --lib $aj --output "$temp\dex" $classFiles
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Copy-Item "$temp\unsigned.apk" "$temp\with_dex.apk"
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open("$temp\with_dex.apk", 'Update')
$entry = $zip.GetEntry('classes.dex'); if ($entry) { $entry.Delete() }
[System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
    $zip, "$temp\dex\classes.dex", 'classes.dex', [System.IO.Compression.CompressionLevel]::Optimal
) | Out-Null
$zip.Dispose()

& "$bt\zipalign.exe" -f -p 4 "$aaptTemp\with_dex.apk" "$aaptTemp\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

$outApk = Join-Path $outDir "EinkWeather.apk"
& "$bt\apksigner.bat" sign --ks $KeystorePath --ks-key-alias $KeyAlias --ks-pass "pass:$KeyPass" --key-pass "pass:$KeyPass" --out $outApk "$temp\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed" }
& "$bt\apksigner.bat" verify $outApk
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed" }

Write-Host "Built (release): $outApk"
