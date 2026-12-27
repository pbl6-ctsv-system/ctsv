#requires -Version 7.0
$ErrorActionPreference='Stop'
. "$PSScriptRoot/SecretaryDev.Plan.ps1"
$checks=0
function Assert-True([bool]$Value,[string]$Message){if(-not $Value){throw $Message};$script:checks++}
function Assert-Rejected([scriptblock]$Action){$rejected=$false;try{& $Action|Out-Null}catch{$rejected=$true};Assert-True $rejected 'Expected explicit configuration rejection.'}
$path=Join-Path ([IO.Path]::GetTempPath()) 'secretary-config-test.json'
$original="other.option=retained`n# keep this comment`n"
$first=Get-SecretaryDevProperties $original $path
Assert-True ($first.Contains('other.option=retained') -and $first.Contains('# keep this comment')) 'Unrelated configuration changed.'
Assert-True ($first -ceq (Get-SecretaryDevProperties $first $path)) 'Repeated apply changed properties.'
Assert-Rejected {Get-SecretaryDevProperties ($original+"ctsv.shcn.secretary.dev.enabled=false`n") $path}
Assert-Rejected {Get-SecretaryDevProperties ($original+"  ctsv.shcn.secretary.dev.enabled : false`n") $path}
Assert-Rejected {Get-SecretaryDevProperties ($first+"ctsv.shcn.secretary.dev.enabled=true`n") $path}
Assert-Rejected {Get-SecretaryDevProperties $first ($path+'.other')}
$dollarPath=Join-Path ([IO.Path]::GetTempPath()) 'secretary-$1-config.json'
Assert-True ((Get-SecretaryDevProperties $original $dollarPath).Contains('$1')) 'Literal path was interpreted as a regex replacement.'
$now=[datetimeoffset]'2026-12-27T00:00:00Z'
function Mapping([bool]$Active=$true,[string]$Until='2027-03-27T00:00:00Z'){
 return @{package='ctsv.shcn.secretary.dev.v1';database='ctsv_dev';sourceCode='DEV-SIS-SYNC';assignments=@(@{userId='7';staffId='13';unitId='9';validFrom='2026-12-01T00:00:00Z';validUntil=$Until;active=$Active})}
}
$planned=Mapping;Assert-SecretaryDevMapping (Mapping) $planned $now;$checks++
Assert-Rejected {Assert-SecretaryDevMapping (Mapping $false) $planned $now}
Assert-Rejected {Assert-SecretaryDevMapping (Mapping $true '2026-12-26T00:00:00Z') $planned $now}
$changed=Mapping;$changed.assignments[0].unitId='10';Assert-Rejected {Assert-SecretaryDevMapping $changed $planned $now}
$foreign=Mapping;$foreign.database='production';Assert-Rejected {Assert-SecretaryDevMapping $foreign $planned $now}
$baseSettings=@{'ctsv.shcn.signing.enabled'=$true;'ctsv.shcn.phan-cong-khoa.source-code'='DEV-SIS-SYNC';nested=@{kept='unchanged'}}
$patchedSettings=Get-SecretaryDevSettings $baseSettings $path
Assert-True ($patchedSettings['ctsv.shcn.signing.enabled'] -eq $true -and $patchedSettings.nested.kept -ceq 'unchanged' -and -not $baseSettings.Contains('ctsv.shcn.secretary.dev.enabled')) 'Persistent settings or input were modified.'
Assert-True ($patchedSettings['ctsv.shcn.secretary.dev.enabled'] -is [bool] -and $patchedSettings['ctsv.shcn.secretary.dev.enabled']) 'Persistent enable flag must be boolean.'
Assert-True (($patchedSettings|ConvertTo-Json -Depth 10 -Compress) -ceq ((Get-SecretaryDevSettings $patchedSettings $path)|ConvertTo-Json -Depth 10 -Compress)) 'Persistent settings are not idempotent.'
$disabled=@{'ctsv.shcn.secretary.dev.enabled'=$false};Assert-Rejected {Get-SecretaryDevSettings $disabled $path}
Assert-Rejected {Get-SecretaryDevSettings $patchedSettings ($path+'.other')}
[ordered]@{status='PASS';checks=$checks;databaseAccess=$false;fileWrites=$false}|ConvertTo-Json -Compress
