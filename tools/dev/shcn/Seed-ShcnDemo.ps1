#requires -Version 7.0
[CmdletBinding()]
param(
 [ValidateSet('plan','status','apply')][string]$Action='plan',
 [ValidateSet('Assignments','Published','Full')][string]$Stage='Full',
 [string]$File="$PSScriptRoot/../../../target/SHCN-2520.json",
 [switch]$ProvisionAccounts,
 [switch]$GrantManagement,
 [switch]$ConfigureSecretaries
)
$ErrorActionPreference='Stop'
. "$PSScriptRoot/Authz.Dev.Common.ps1"
. "$PSScriptRoot/FullSemester2520.Plan.ps1"
if(!$PSBoundParameters.ContainsKey('File') -and (Test-Path "$PSScriptRoot/SHCN-2520.json")){
 $File="$PSScriptRoot/SHCN-2520.json"
}
$bytes=[IO.File]::ReadAllBytes([IO.Path]::GetFullPath($File))
if([Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes)) -cne '10C62CF72D23110EAD948F9297133868537DCEF5B49243BF9328D29B2C7319ED'){
 throw 'Expected the reviewed SHCN-2520.json. No automatic import of other snapshots.'
}
$json=[Text.Encoding]::UTF8.GetString($bytes)
$demo=ConvertFrom-Json -InputObject $json
$studentOnly=@($demo.classes|Where-Object teacherNotes -eq 0|ForEach-Object classCode)
$cte=Get-Full2520RosterCte (Get-Content -Raw -Encoding UTF8 "$shcnRoot/src/main/java/pbl6/ctsv/shcn/shared/roster/SemesterRosterSql.java")
$sql=(Get-Content -Raw -Encoding UTF8 "$PSScriptRoot/Seed-ShcnDemo.sql").Replace('/*ROSTER*/',$cte)
function Invoke-DemoPhase([bool]$Write) {
 $tx=$shcnDb.BeginTransaction([Data.IsolationLevel]::Serializable)
 $cmd=$shcnDb.CreateCommand()
 try{
  $cmd.Transaction=$tx
  $cmd.CommandTimeout=120
  $cmd.CommandText=$sql
  [void]$cmd.Parameters.AddWithValue('@p0',$shcnSourceId)
  $cmd.Parameters.Add('@json',[Data.SqlDbType]::NVarChar,-1).Value=$json
  [void]$cmd.Parameters.AddWithValue('@write',$Write)
  [void]$cmd.Parameters.AddWithValue('@publish',($Stage -ne 'Assignments'))
  $table=[Data.DataTable]::new()
  $reader=$cmd.ExecuteReader()
  try{$table.Load($reader)}finally{$reader.Dispose()}
  if($table.Rows.Count -ne 1){throw 'No demo readback.'}
  $state=[ordered]@{}
  foreach($column in $table.Columns){$state[$column.ColumnName]=if(!$table.Rows[0].IsNull($column)){$table.Rows[0][$column]}}
  if($Write -and (!$state.assignmentId -or ($Stage -ne 'Assignments' -and $state.schedules -ne 396))){throw 'Incomplete demo scope.'}
  $tx.Commit()
  return $state
 }finally{$cmd.Dispose();$tx.Dispose()}
}
function Assert-DemoScope($State){
 if($State.existingWork){throw 'Existing non-demo SHCN work in 2025-2026. No replacement.'}
 if($State.roundId -and $Stage -eq 'Assignments'){throw 'Already published. No downgrade.'}
 if($State.minutesCount -and $Stage -eq 'Published'){throw 'Minutes already exist. No downgrade.'}
 if($Stage -eq 'Full' -and $State.roundId -and !$State.reports -and $State.minutesCount){throw 'Existing class work. Refusing to simulate over it.'}
 if($Stage -eq 'Full' -and !$State.reports -and @(Read-ShcnRows "SELECT name FROM sys.extended_properties WHERE class=0 AND name='shcn_dev_full2520_v1'").Count){throw 'Another full fixture already exists.'}
}
try{
 Open-ShcnTarget
 if(!@(Read-ShcnRows "SELECT version FROM dbo.flyway_schema_history WHERE version='141' AND success=1").Count){throw 'Migrate to V141 or newer first.'}
 $state=Invoke-DemoPhase $false
 [ordered]@{action=$Action;stage=$Stage;semester='2520';current=$state;expectedClasses=396;expectedFaculties=9;expectedOriginals=791;mode='SIMULATED_NO_CA'}|ConvertTo-Json -Depth 4
 if($Action -ne 'apply'){
  if($state.existingWork){Write-Warning 'Existing non-demo work. Apply will stop. Counts above refer only to the portable demo.'}
  if($ProvisionAccounts){& "$PSScriptRoot/Provision-SisAccounts.ps1" -Action plan}
  return
 }
 Assert-DemoScope $state
 if($ProvisionAccounts){& "$PSScriptRoot/Provision-SisAccounts.ps1" -Action apply}
 $state=Invoke-DemoPhase $false
 Assert-DemoScope $state
 if($state.missingManagersOrHeads -or $state.classesMissingTeacherAccount){throw 'Missing local SIS accounts. Review Provision-SisAccounts.ps1 -Action plan.'}
 if($GrantManagement){& "$PSScriptRoot/Complete-AuthzDev.ps1" -Action grant-management -AllEligibleSis}
 if($ConfigureSecretaries){
  $settingsPath=Join-Path $shcnHome 'shcn.settings.json'
  if(!(Test-Path -LiteralPath $settingsPath)){New-Item -Path $settingsPath -ItemType File -Value '{}' | Out-Null}
  & "$PSScriptRoot/Configure-SecretaryDev.ps1" -Action apply
 }
 if(!$state.assignmentId -or (!$state.roundId -and $Stage -ne 'Assignments')){
  $state=Invoke-DemoPhase $true
 }
 if($Stage -eq 'Full'){
  & "$PSScriptRoot/Seed-FullSemester2520.ps1" -Action apply -RoundId $state.roundId -StudentOnlyClasses $studentOnly
  $state=Invoke-DemoPhase $false
  if($state.minutesCount -ne 396 -or $state.reports -ne 9 -or $state.originals -ne 791){throw 'Unexpected Full fixture counts.'}
 }
 $state|ConvertTo-Json
}finally{Close-ShcnTask}
