param([switch]$Offline)
$ErrorActionPreference='Stop'
Set-Location -LiteralPath $PSScriptRoot
$bin="$env:JAVA_HOME\bin"
$dir=Join-Path $PSScriptRoot ("build\test-"+[guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Path $dir | Out-Null
& "$bin\javac.exe" -encoding UTF-8 -cp "lib\zip4j.jar;lib\gson.jar" -d $dir src/io/leaf/bills/Book.java src/io/leaf/bills/Bills.java src/io/leaf/bills/Dav.java src/io/leaf/bills/Direct.java src/io/leaf/bills/Trace.java src/io/leaf/bills/Rules.java src/io/leaf/bills/Inbox.java src/io/leaf/bills/Page.java src/io/leaf/bills/SpaceAddress.java src/io/leaf/bills/Categories.java src/io/leaf/bills/CategoryMemory.java src/io/leaf/bills/Stats.java src/io/leaf/bills/StatsDemo.java src/io/leaf/bills/AiClient.java src/io/leaf/bills/AiPrompt.java desktop/Reader.java tests/DirectCheck.java tests/WebCheck.java tests/TraceCheck.java tests/RuleCheck.java tests/CaptureCheck.java tests/StatsCheck.java tests/CategoryCheck.java tests/AiClientCheck.java tests/AiPromptCheck.java tests/SpaceAddressCheck.java sampler/src/io/leaf/bills/Sample.java src/io/leaf/bills/Recovery.java src/io/leaf/bills/CapturePolicy.java sampler/desktop/Replay.java tests/SampleCheck.java tests/ReplayCheck.java src/io/leaf/bills/UpdateRelease.java tests/UpdateReleaseCheck.java src/io/leaf/bills/UpdateDownload.java tests/UpdateDownloadCheck.java tests/Check.java
if ($LASTEXITCODE -ne 0) {throw 'Compilation failed'}
if ($Offline) {
    & "$bin\java.exe" -cp "$dir;lib\zip4j.jar;lib\gson.jar" io.leaf.bills.Check $dir offline
    if ($LASTEXITCODE -ne 0) {throw 'Offline tests failed'}
    return
}
& "$bin\keytool.exe" -genkeypair -keystore "$dir\test.p12" -storetype PKCS12 -storepass LocalOnly2026 -alias test -dname CN=localhost -keyalg RSA -keysize 2048 -validity 1 -ext SAN=ip:127.0.0.1
if ($LASTEXITCODE -ne 0) {throw 'Cannot create local test certificate'}
& "$bin\java.exe" -cp "$dir;lib\zip4j.jar;lib\gson.jar" io.leaf.bills.Check $dir "$dir\test.p12"
if ($LASTEXITCODE -ne 0) {throw 'Tests failed'}

