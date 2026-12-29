$ErrorActionPreference='Stop'
Set-Location -LiteralPath $PSScriptRoot
$bin="$env:JAVA_HOME\bin"
$dir=Join-Path $PSScriptRoot ("build\reader-"+[guid]::NewGuid().ToString("N"))
New-Item -Path $dir -ItemType Directory | Out-Null
& "$bin\javac.exe" --release 8 -encoding UTF-8 -cp "lib\zip4j.jar;lib\gson.jar" -d $dir src/io/leaf/bills/Book.java src/io/leaf/bills/Dav.java src/io/leaf/bills/Bills.java src/io/leaf/bills/Direct.java desktop/Reader.java
if ($LASTEXITCODE -ne 0) {throw 'Reader compilation failed'}
Push-Location -LiteralPath $dir
try {
    & "$bin\jar.exe" xf "$PSScriptRoot\lib\gson.jar" com/google/gson
    if ($LASTEXITCODE -ne 0) {throw 'Cannot package JSON dependency'}
    & "$bin\jar.exe" xf "$PSScriptRoot\lib\error_prone_annotations.jar" com/google/errorprone/annotations/CheckReturnValue.class
    if ($LASTEXITCODE -ne 0) {throw 'Cannot package Gson annotation'}
    & "$bin\jar.exe" xf "$PSScriptRoot\lib\zip4j.jar" net/lingala/zip4j
    if ($LASTEXITCODE -ne 0) {throw 'Cannot package ZIP dependency'}
} finally { Pop-Location }
& "$bin\jar.exe" "-J-Djava.io.tmpdir=$dir" cfe build/LeafReader.jar io.leaf.bills.Reader -C $dir . -C lib LICENSE-2.0.txt -C lib gson.license -C lib error_prone_annotations.license
if ($LASTEXITCODE -ne 0) {throw 'Reader packaging failed'}
& "$bin\jdeps.exe" -s build/LeafReader.jar
if ($LASTEXITCODE -ne 0) {throw 'Reader missing dependencies'}
