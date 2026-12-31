# Use an isolated Android 15 Sampler AVD containing only synthetic notifications.
# Enable sampling and foreground mode, swipe the task away and wait for a quiet interval.
param(
    [Parameter(Mandatory=$true)][string]$Serial,
    [string]$Adb = 'adb',
    [switch]$VerifyRow
)
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)

function Invoke-ProbeShell {
    $result = & $Adb -s $Serial shell @args
    if ($LASTEXITCODE -ne 0) { throw 'Emulator shell command failed' }
    $result
}
if ($Serial -notmatch '^emulator-\d+$' -or (Invoke-ProbeShell getprop ro.boot.qemu.avd_name) -notmatch '^Sampler') {
    throw 'This probe is restricted to a dedicated Sampler emulator'
}
function Get-LiveCount {
    if ((Invoke-ProbeShell dumpsys activity recents) -match 'io\.leaf\.sampler') {
        throw 'Remove the Sampler task from recents before running this test'
    }
    $services = Invoke-ProbeShell dumpsys activity services io.leaf.sampler
    if (!($services -match 'isForeground=true foregroundId=1102 ')) { throw 'Sampler foreground service is not active' }
    $status = (Invoke-ProbeShell dumpsys notification --package io.leaf.sampler) -join [Environment]::NewLine
    $record = @($status -split 'NotificationRecord\(' | Where-Object {
        $_ -match '^[^\n]*pkg=io\.leaf\.sampler [^\n]*id=1102 [^\n]*FOREGROUND_SERVICE'
    })
    # The active record comes first. Android may also list a queued update for the same ID.
    if ($record.Count -lt 1 -or $record[0] -notmatch '(?m)^\s*number=(\d+)') {
        throw 'Missing foreground delivery counter'
    }
    [int]$Matches[1]
}

Invoke-ProbeShell input keyevent KEYCODE_HOME
$initial = Get-LiveCount
Start-Sleep -Milliseconds 1600
$before = Get-LiveCount
if ($initial -ne $before) { throw 'Counter still changing, retry when idle' }
$tag = 'probe' + [guid]::NewGuid().ToString('N').Substring(0,10)
Invoke-ProbeShell cmd notification post -t SamplerProbe $tag $tag | Out-Null
for ($attempt = 0; $attempt -lt 12; $attempt++) {
    Start-Sleep -Milliseconds 500
    $after = Get-LiveCount
    if ($after -gt $before -and ((Invoke-ProbeShell cmd notification list) -match "\|com\.android\.shell\|2020\|$tag\|")) {
        Write-Output "Foreground counter advanced with task removed ($before -> $after) for probe $tag"
        if ($VerifyRow) {
            # Only reopen the UI once the counter has advanced. Match the unique row, not group summaries.
            Invoke-ProbeShell am start -W -n io.leaf.sampler/io.leaf.bills.SamplerActivity | Out-Null
            Start-Sleep -Milliseconds 800
            Invoke-ProbeShell uiautomator dump /data/local/tmp/sampler-probe.xml | Out-Null
            $xml = [xml]((Invoke-ProbeShell cat /data/local/tmp/sampler-probe.xml) -join '')
            $row = $xml.SelectSingleNode("//node[@package='io.leaf.sampler' and contains(@text,'$tag')]/..")
            $live = [string][char]0x5b9e + [char]0x65f6
            if (!$row -or !$row.SelectSingleNode(".//node[starts-with(@text,'$live ')]")) {
                throw "No visible real-time row for $tag"
            }
            Write-Output 'PASS matching real-time row confirmed after reopening'
        } else {
            Write-Output "PASS counter check. Verify the real-time row for $tag separately."
        }
        exit 0
    }
}
throw 'No real-time save observed while the activity was in the background'
