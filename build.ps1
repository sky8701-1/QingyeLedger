param(
    [string] $BuildTools = "$env:ANDROID_HOME\build-tools\35.0.0",
    [string] $AndroidJar = "$env:ANDROID_HOME\platforms\android-35\android.jar",
    [string] $KeyDir = "$PSScriptRoot\private",
    [switch] $Sampler
)
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
function Invoke-BuildTool([string]$Tool, [string[]]$ParamsList) {
    & $Tool @ParamsList
    if ($LASTEXITCODE -ne 0) {throw "$Tool failed with exit code $LASTEXITCODE"}
}
$bin = "$env:JAVA_HOME\bin"
if (-not (Test-Path "$bin\javac.exe")) { throw 'Set JAVA_HOME to JDK 17.' }
$BuildTools=(Resolve-Path -LiteralPath $BuildTools).Path
$AndroidJar=(Resolve-Path -LiteralPath $AndroidJar).Path
if ($Sampler) {
    foreach ($file in 'ledger.p12','local-signing.txt') {
        if (-not (Test-Path -LiteralPath (Join-Path $KeyDir $file) -PathType Leaf)) {
            throw "Sampler requires an existing signing key and password. Missing $file in -KeyDir."
        }
    }
    $apk='LeafSampler.apk'
    $resources='sampler\res'
    $manifest='sampler\AndroidManifest.xml'
    $libs=@('lib\gson.jar')
    $files=@(Get-ChildItem -Recurse -File -Filter '*.java' -LiteralPath 'sampler\src' | ForEach-Object { $_.FullName })
    $files+=@('src\io\leaf\bills\Rules.java','src\io\leaf\bills\Book.java','src\io\leaf\bills\Trace.java','src\io\leaf\bills\Theme.java','src\io\leaf\bills\Recovery.java')
} else {
    $apk='Leaf.apk'
    $resources='res'
    $manifest='AndroidManifest.xml'
    $libs=@('lib\zip4j.jar','lib\gson.jar')
    $files=@(Get-ChildItem -Recurse -File -Filter '*.java' -LiteralPath src,settings | ForEach-Object { $_.FullName })
}
$build = Join-Path $PSScriptRoot ("build\"+[guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Path "$build\classes","$build\dex",$KeyDir -Force | Out-Null
Invoke-BuildTool "$BuildTools\aapt2.exe" @("compile","--dir",$resources,"-o","$build\resources.zip")
Invoke-BuildTool "$BuildTools\aapt2.exe" @("link","-o","$build\app.apk","-I",$AndroidJar,"--manifest",$manifest,"$build\resources.zip")
Invoke-BuildTool "$bin\javac.exe" (@("-encoding","UTF-8","-source","8","-target","8","-bootclasspath","$AndroidJar;$BuildTools\core-lambda-stubs.jar","-cp",($libs -join ';'),"-d","$build\classes")+$files)
Invoke-BuildTool "$bin\jar.exe" @("-J-Djava.io.tmpdir=$build","cf","$build\app.jar","-C","$build\classes",".")
Invoke-BuildTool "$bin\java.exe" (@("-cp","$BuildTools\lib\d8.jar","com.android.tools.r8.D8","--min-api","28","--lib",$AndroidJar,"--output","$build\dex","$build\app.jar")+$libs)
Invoke-BuildTool "$bin\jar.exe" @("-J-Djava.io.tmpdir=$build","uf","$build\app.apk","-C","$build\dex","classes.dex","-C","lib","LICENSE-2.0.txt","-C","lib","gson.license")
Invoke-BuildTool "$BuildTools\zipalign.exe" @("-f","-p","4","$build\app.apk","$build\aligned.apk")
$KeyDir=(Resolve-Path -LiteralPath $KeyDir).Path
$store=Join-Path $KeyDir 'ledger.p12'
$secret=Join-Path $KeyDir 'local-signing.txt'
try {
    if (-not $Sampler -and -not (Test-Path -LiteralPath $store)) {
        $random=[byte[]]::new(32)
        [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($random)
        $env:LEAF_SIGN_PASS=[Convert]::ToBase64String($random)
        [IO.File]::WriteAllText($secret,$env:LEAF_SIGN_PASS)
        Invoke-BuildTool "$bin\keytool.exe" @("-genkeypair","-keystore",$store,"-storetype","PKCS12","-alias","leaf","-keyalg","RSA","-keysize","3072","-validity","10000","-dname","CN=Leaf Personal Ledger","-storepass:env","LEAF_SIGN_PASS")
    } else { $env:LEAF_SIGN_PASS=[IO.File]::ReadAllText($secret) }
    Invoke-BuildTool "$bin\java.exe" @("-jar","$BuildTools\lib\apksigner.jar","sign","--ks",$store,"--ks-pass","env:LEAF_SIGN_PASS","--ks-key-alias","leaf","--v4-signing-enabled","false","--out","$build\$apk","$build\aligned.apk")
} finally { $env:LEAF_SIGN_PASS=$null }
Invoke-BuildTool "$bin\java.exe" @("-jar","$BuildTools\lib\apksigner.jar","verify","--verbose","--print-certs","$build\$apk")
Invoke-BuildTool "$BuildTools\zipalign.exe" @("-c","-p","4","$build\$apk")
Copy-Item -LiteralPath "$build\$apk" -Destination "$PSScriptRoot\build\$apk" -Force
Get-FileHash -Algorithm SHA256 -LiteralPath "$PSScriptRoot\build\$apk" | Format-List



