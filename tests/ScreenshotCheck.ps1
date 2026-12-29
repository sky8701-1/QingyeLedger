# Android 15: open the new-entry dialog on an empty test ledger before running.
param([Parameter(Mandatory)][string]$Serial, [string]$Adb = 'adb')
$ErrorActionPreference = 'Stop'
$dump = & $Adb -s $Serial shell dumpsys window windows
if ($LASTEXITCODE -ne 0) { throw 'Could not inspect Android windows.' }

$windows = ($dump -join [Environment]::NewLine) -split '(?m)^\s*Window #\d+ '
$ledger = $windows | Where-Object { $_ -match '^Window\{[^\r\n]* io\.leaf\.bills/io\.leaf\.bills\.Main\}:' }
foreach ($type in 'BASE_APPLICATION', 'APPLICATION') {
    $target = @($ledger | Where-Object { $_ -match "\bty=$type\b" })
    if (!$target.Count) { throw "Missing $type window. Open the new-entry dialog." }
    foreach ($window in $target) {
        if ($window -notmatch '(?m)^\s*fl=(.+)$') { throw "No flags for $type." }
        if ($Matches[1] -match '\bSECURE\b') { throw "Screenshots blocked by $type." }
    }
    Write-Output "PASS: $type allows screenshots"
}
