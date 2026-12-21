param(
    [Parameter(Mandatory = $true)][string]$Jdk,
    [Parameter(Mandatory = $true)][string]$Platform,
    [Parameter(Mandatory = $true)][string]$BuildTools,
    [string]$Output = (Join-Path $PSScriptRoot 'build\story-reader.apk'),
    [string]$JavacClassPath
)

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$project = $PSScriptRoot
$src = Join-Path $project 'app\src\main'
$build = Join-Path $project 'build'
$stage = Join-Path $build ('manual-' + [Guid]::NewGuid().ToString('N'))
$android = Join-Path $Platform 'android.jar'
if (-not $JavacClassPath) { $JavacClassPath = $android }
$java = Join-Path $Jdk 'bin\java.exe'
$javac = Join-Path $Jdk 'bin\javac.exe'
$keytool = Join-Path $Jdk 'bin\keytool.exe'
$aapt2 = Join-Path $BuildTools 'aapt2.exe'
$zipalign = Join-Path $BuildTools 'zipalign.exe'
$d8 = Join-Path $BuildTools 'lib\d8.jar'
$signer = Join-Path $BuildTools 'lib\apksigner.jar'
New-Item -ItemType Directory -Force -Path $stage, (Split-Path -Parent $Output), "$stage\classes", "$stage\dex" | Out-Null
& $aapt2 compile --dir "$src\res" -o "$stage\res.zip"
if ($LASTEXITCODE) { throw "Resource compilation failed" }
$manifest = (Get-Content -Raw "$src\AndroidManifest.xml").Replace('<manifest ', '<manifest package="local.storyreader" ')
Set-Content -Encoding utf8 -Path "$stage\AndroidManifest.xml" -Value $manifest
& $aapt2 link -I $android --manifest "$stage\AndroidManifest.xml" -A "$src\assets" --min-sdk-version 30 --target-sdk-version 34 --version-code 8 --version-name '0.8' -o "$stage\resources.apk" "$stage\res.zip"
if ($LASTEXITCODE) { throw "Resource linking failed" }
$sources = (Get-ChildItem -LiteralPath "$src\java" -Recurse -Filter '*.java').FullName
& $javac -encoding UTF-8 -classpath $JavacClassPath -d "$stage\classes" @sources
if ($LASTEXITCODE) { throw "Java compilation failed" }
$classes = (Get-ChildItem -LiteralPath "$stage\classes" -Recurse -Filter '*.class').FullName
& $java -cp $d8 com.android.tools.r8.D8 --min-api 30 --lib $android --output "$stage\dex" @classes
if ($LASTEXITCODE) { throw "DEX compilation failed" }
$jar = Join-Path $Jdk 'bin\jar.exe'
& $jar uf "$stage\resources.apk" -C "$stage\dex" classes.dex
if ($LASTEXITCODE) { throw "APK assembly failed" }
& $zipalign -f 4 "$stage\resources.apk" "$stage\aligned.apk"
if ($LASTEXITCODE) { throw "APK alignment failed" }
$key = "$build\debug.keystore"
if (-not (Test-Path -LiteralPath $key)) {
    & $keytool -genkeypair -keystore $key -storepass android -keypass android -alias storyreaderdebug -keyalg RSA -keysize 2048 -validity 3650 -dname 'CN=Story Reader Debug, O=Local, C=CN'
    if ($LASTEXITCODE) { throw "Debug key generation failed" }
}
& $java -jar $signer sign --ks $key --ks-pass pass:android --key-pass pass:android --out $Output "$stage\aligned.apk"
if ($LASTEXITCODE) { throw "APK signing failed" }
& $java -jar $signer verify --verbose $Output
if ($LASTEXITCODE) { throw "APK signature verification failed" }
