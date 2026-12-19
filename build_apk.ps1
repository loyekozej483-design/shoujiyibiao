# 不用 Gradle 的 Android 构建脚本：aapt2 + javac + d8 + zipalign + apksigner
# 用法： powershell -ExecutionPolicy Bypass -File nxt\build_apk.ps1
$ErrorActionPreference = 'Continue'

$NXT = Split-Path -Parent $MyInvocation.MyCommand.Path
$T   = "$NXT\toolchain"
$JDK = "$T\jdk-17.0.2"
$BT  = "$T\android-sdk\build-tools\36.0.0"
$JAR = "$T\android-sdk\platforms\android-36\android.jar"
$APP = "$NXT\app"
$BUILD = "$NXT\build"
$DIST = "$NXT\dist"

$APK_NAME = 'shoujiyibiao.apk'

# d8.bat / apksigner.bat 需要 java
$env:JAVA_HOME = $JDK
$env:Path = "$JDK\bin;" + $env:Path

function Step($name) { Write-Host ""; Write-Host "=== $name ===" -ForegroundColor Cyan }

# 0. 清理
if (Test-Path $BUILD) { Remove-Item -LiteralPath $BUILD -Recurse -Force }
New-Item -ItemType Directory -Force -Path "$BUILD\classes", "$BUILD\dex", "$DIST" | Out-Null

# 1. 编译资源并链接成基础 APK
Step "aapt2 compile res"
$resZip = "$BUILD\res.zip"
if (Test-Path "$APP\res") {
    & "$BT\aapt2.exe" compile --dir "$APP\res" -o $resZip
    if ($LASTEXITCODE -ne 0) { throw "aapt2 compile res 失败 ($LASTEXITCODE)" }
}

Step "aapt2 link"
$srcFiles = Get-ChildItem -Path "$APP\src" -Recurse -Filter *.java | ForEach-Object { $_.FullName }
$aaptArgs = @(
    'link',
    '-A', "$NXT\app\assets",
    '-R', $resZip,
    '-o', "$BUILD\base.apk",
    '--manifest', "$APP\AndroidManifest.xml",
    '-I', $JAR,
    '--min-sdk-version', '26',
    '--target-sdk-version', '36',
    '--version-code', '1830',
    '--version-name', '18.3',
    '--auto-add-overlay'
)
& "$BT\aapt2.exe" @aaptArgs
if ($LASTEXITCODE -ne 0) { throw "aapt2 link 失败 ($LASTEXITCODE)" }

# 2. javac 编译 Java 源码
Step "javac"
$javacArgs = @(
    '-encoding', 'UTF-8',
    '-source', '8', '-target', '8',
    '-classpath', $JAR,
    '-d', "$BUILD\classes",
    '-nowarn',
    '-Xlint:-options'
) + $srcFiles
& "$JDK\bin\javac.exe" @javacArgs
if ($LASTEXITCODE -ne 0) { throw "javac 失败 ($LASTEXITCODE)" }

# 3. d8 生成 classes.dex
Step "d8"
$classFiles = (Get-ChildItem -Path "$BUILD\classes" -Recurse -Filter *.class | ForEach-Object { $_.FullName }) -join '" "'
$d8cmd = 'cmd /c ""' + "$BT\d8.bat" + '" --release --min-api 26 --lib "' + $JAR + '" --output "' + "$BUILD\dex" + '" "' + $classFiles + '""'
$d8log = "$BUILD\d8.log"
cmd /c ($d8cmd + ' > "' + $d8log + '" 2>&1')
if ($LASTEXITCODE -ne 0) { Get-Content -LiteralPath $d8log -Encoding UTF8 | Select-Object -First 20; throw "d8 失败 ($LASTEXITCODE)" }

# 4. 把 classes.dex 塞进 APK
Step "打包 classes.dex"
$py = 'C:\Users\Administrator\.dsh\dsh-runtimes\dsh-primary-runtime\dependencies\python\python.exe'
$packPy = @'
import zipfile, shutil, sys, os
base, dex, out = sys.argv[1], sys.argv[2], sys.argv[3]
shutil.copyfile(base, out)
with zipfile.ZipFile(out, "a", zipfile.ZIP_DEFLATED) as z:
    z.write(dex, "classes.dex")
print("packed", out, os.path.getsize(out), "bytes")
'@
$packPyPath = "$BUILD\pack.py"
Set-Content -LiteralPath $packPyPath -Value $packPy -Encoding UTF8
& $py $packPyPath "$BUILD\base.apk" "$BUILD\dex\classes.dex" "$BUILD\unsigned.apk"
if ($LASTEXITCODE -ne 0) { throw "打包失败" }

# 5. 对齐
Step "zipalign"
& "$BT\zipalign.exe" -f -p 4 "$BUILD\unsigned.apk" "$BUILD\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "zipalign 失败 ($LASTEXITCODE)" }

# 6. 生成调试签名（只需一次）
Step "keystore"
$KS = "$NXT\keys\debug.keystore"
New-Item -ItemType Directory -Force -Path "$NXT\keys" | Out-Null
if (-not (Test-Path $KS)) {
    & "$JDK\bin\keytool.exe" -genkeypair -v `
        -keystore $KS -storepass android -alias androiddebugkey -keypass android `
        -keyalg RSA -keysize 2048 -validity 10000 `
        -dname "CN=Android Debug,O=Android,C=US" 2>&1 | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "keytool 失败 ($LASTEXITCODE)" }
}

# 7. 签名
Step "apksigner"
$OUT = Join-Path $DIST $APK_NAME
$signCmd = 'cmd /c ""' + "$BT\apksigner.bat" + '" sign --ks "' + $KS + '" --ks-pass pass:android --key-pass pass:android --out "' + $OUT + '" "' + "$BUILD\aligned.apk" + '""'
cmd /c $signCmd
if ($LASTEXITCODE -ne 0) { throw "apksigner 失败 ($LASTEXITCODE)" }

# 8. 校验
Step "verify"
cmd /c "`"$BT\apksigner.bat`" verify --print-certs `"$OUT`"" 2>&1 | Select-Object -First 4

Write-Host ""
Write-Host "APK 输出: $OUT" -ForegroundColor Green
Write-Host "大小: $([math]::Round((Get-Item $OUT).Length/1KB,1)) KB" -ForegroundColor Green

