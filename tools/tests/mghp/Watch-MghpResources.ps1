#requires -Version 7.0
[CmdletBinding()]
param([Parameter(Mandatory)][string]$Directory,[Parameter(Mandatory)][int]$BackendPid,[Parameter(Mandatory)][int]$K6Pid)
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$Directory=[IO.Path]::GetFullPath($Directory)
if(-not $Directory.StartsWith('D:\ctsv-test-artifacts\mghp\',[StringComparison]::OrdinalIgnoreCase)){throw 'Invalid monitor directory'}
$ready=Get-Content -Raw -LiteralPath (Join-Path $Directory 'ready.json')|ConvertFrom-Json
if($ready.database -ne 'ctsv_mghp_quality_test' -or $ready.backendPid -ne $BackendPid){throw 'Monitor target mismatch'}
$logical=[Environment]::ProcessorCount
$machine=Get-CimInstance Win32_ComputerSystem
$sqlPid=@(Get-CimInstance Win32_Service -Filter 'Name=''MSSQL$DEV2022'''|Where-Object {$_.ProcessId -gt 0}|ForEach-Object ProcessId)
$processIds=@($BackendPid,$K6Pid)+$sqlPid
$filter=($processIds|ForEach-Object {"IDProcess=$_"}) -join ' OR '
$path=Join-Path $Directory 'resources.jsonl'
$previousDisk=$null
$errors=0
while(-not (Test-Path -LiteralPath (Join-Path $Directory 'stop-monitor'))) {
    $sampleWatch=[Diagnostics.Stopwatch]::StartNew()
    try {
        $now=[DateTime]::UtcNow
        $memory=Get-CimInstance Win32_PerfFormattedData_PerfOS_Memory
        $cpu=Get-CimInstance Win32_PerfFormattedData_PerfOS_Processor -Filter "Name='_Total'"
        $processes=Get-CimInstance Win32_PerfFormattedData_PerfProc_Process -Filter $filter
        $disk=Get-CimInstance Win32_PerfRawData_PerfDisk_PhysicalDisk -Filter "Name='_Total'"
        $readMs=$null;$writeMs=$null;$readBps=$null;$writeBps=$null
        if($disk -and $previousDisk) {
            $readBase=[double]$disk.AvgDisksecPerRead_Base-[double]$previousDisk.AvgDisksecPerRead_Base
            $writeBase=[double]$disk.AvgDisksecPerWrite_Base-[double]$previousDisk.AvgDisksecPerWrite_Base
            if($readBase -gt 0){$readMs=1000*([double]$disk.AvgDisksecPerRead-[double]$previousDisk.AvgDisksecPerRead)/$readBase/[double]$disk.Frequency_PerfTime}
            if($writeBase -gt 0){$writeMs=1000*([double]$disk.AvgDisksecPerWrite-[double]$previousDisk.AvgDisksecPerWrite)/$writeBase/[double]$disk.Frequency_PerfTime}
            $elapsed=([double]$disk.Timestamp_PerfTime-[double]$previousDisk.Timestamp_PerfTime)/[double]$disk.Frequency_PerfTime
            if($elapsed -gt 0){$readBps=([double]$disk.DiskReadBytesPersec-[double]$previousDisk.DiskReadBytesPersec)/$elapsed;$writeBps=([double]$disk.DiskWriteBytesPersec-[double]$previousDisk.DiskWriteBytesPersec)/$elapsed}
        }
        $diskCounterReset=$false
        # A reset/wrap of an aggregate Windows counter is not a negative I/O latency.
        foreach($counter in @('readMs','writeMs','readBps','writeBps')) {
            $value=Get-Variable -Name $counter -ValueOnly
            if($null -ne $value -and ($value -lt 0 -or -not [double]::IsFinite($value))) {
                Set-Variable -Name $counter -Value $null
                $diskCounterReset=$true
            }
        }
        $previousDisk=$disk
        $cFree=([IO.DriveInfo]::new('C:\')).AvailableFreeSpace
        $sample=[ordered]@{utc=$now.ToString('o');cpuPercent=[double]$cpu.PercentProcessorTime;ramPercent=100*(1-[double]$memory.AvailableBytes/[double]$machine.TotalPhysicalMemory);cFreeBytes=$cFree;dFreeBytes=([IO.DriveInfo]::new('D:\')).AvailableFreeSpace;diskReadMs=$readMs;diskWriteMs=$writeMs;diskReadBytesPerSec=$readBps;diskWriteBytesPerSec=$writeBps;processes=@($processes|ForEach-Object {[ordered]@{pid=[int]$_.IDProcess;name=$_.Name;cpuPercent=[double]$_.PercentProcessorTime/$logical;privateBytes=[double]$_.PrivateBytes;workingSetBytes=[double]$_.WorkingSet;readBytesPerSec=[double]$_.IOReadBytesPersec;writeBytesPerSec=[double]$_.IOWriteBytesPersec}})}
        $sample['diskCounterReset']=$diskCounterReset
        $sample|ConvertTo-Json -Compress -Depth 5|Add-Content -LiteralPath $path -Encoding utf8
        if($cFree -lt 3GB){
            'C: free space fell below the approved 3 GiB stop threshold'|Set-Content -LiteralPath (Join-Path $Directory 'abort-reason.txt')
            Stop-Process -Id $K6Pid -ErrorAction SilentlyContinue
            break
        }
    }
    catch {
        $errors++
        @{utc=[DateTime]::UtcNow.ToString('o');state='COUNTER_UNAVAILABLE';error=$_.Exception.Message}|ConvertTo-Json -Compress|Add-Content -LiteralPath $path
        if($errors -ge 3){break}
    }
    $remaining=5000-$sampleWatch.ElapsedMilliseconds
    if($remaining -gt 0){Start-Sleep -Milliseconds $remaining}
}
