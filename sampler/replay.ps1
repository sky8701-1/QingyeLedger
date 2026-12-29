param(
    [Parameter(Mandatory, Position=0)][string] $Path,
    [switch] $Banks,
    [switch] $Strict
)
$ErrorActionPreference = 'Stop'
$file = (Resolve-Path -LiteralPath $Path).ProviderPath
$bin = "$env:JAVA_HOME\bin"
if (-not (Test-Path -LiteralPath "$bin\javac.exe")) { throw 'Set JAVA_HOME to JDK 17.' }
Push-Location -LiteralPath "$PSScriptRoot\.."
try {
    $dir = Join-Path $PWD 'build\replay'
    New-Item -ItemType Directory -Path $dir -Force | Out-Null
    & "$bin\javac.exe" --release 8 -encoding UTF-8 -cp lib\gson.jar -d $dir src/io/leaf/bills/Book.java src/io/leaf/bills/Rules.java src/io/leaf/bills/Trace.java sampler/desktop/Replay.java
    if ($LASTEXITCODE -ne 0) { throw 'Replay compilation failed' }
    $options = @()
    if ($Banks) { $options += '--banks' }
    if ($Strict) { $options += '--strict' }
    & "$bin\java.exe" "-Dfile.encoding=$([Console]::OutputEncoding.WebName)" -cp "$dir;lib\gson.jar" io.leaf.bills.Replay $file @options
    if ($LASTEXITCODE -ne 0) { throw 'Replay failed. Check the report above.' }
} finally { Pop-Location }
