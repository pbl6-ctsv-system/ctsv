#requires -Version 7.0
# Integration smoke with session-local temporary copies only. No writes to persistent tables.
[CmdletBinding()]
param([string]$File="$PSScriptRoot/../../../target/SHCN-2520.json")
$ErrorActionPreference='Stop'
. "$PSScriptRoot/Seed-ShcnDemo.ps1" -Action plan -File $File | Out-Null
. "$PSScriptRoot/Authz.Dev.Common.ps1"
try{
 Open-ShcnTarget
 $tables=[regex]::Matches($sql,'shcn\.(shcn_[a-z_]+)')|ForEach-Object {$_.Groups[1].Value}|Sort-Object -Unique
 if($tables.Count -ne 13){throw "Unexpected tables: $($tables.Count)"}
 foreach($table in $tables){
  $q=$shcnDb.CreateCommand()
  $q.CommandText="SELECT TOP(0) * INTO #$table FROM shcn.$table"
  [void]$q.ExecuteNonQuery()
  $q.Dispose()
 }
 $sql=$sql.Replace('shcn.shcn_','#shcn_')
 if($sql -match '(?i)\b(INSERT|UPDATE|DELETE|MERGE)\s+(dbo|shcn)\.' -or $sql.Contains('shcn.shcn_')){throw 'Persistent target detected.'}
 $Stage='Assignments'
 $first=Invoke-DemoPhase $true
 if(!$first.assignmentId -or $first.roundId){throw 'Expected assignments only.'}
 $Stage='Published'
 $second=Invoke-DemoPhase $true
 $third=Invoke-DemoPhase $true
 if($third.roundId -ne $second.roundId -or $second.assignmentId -ne $first.assignmentId -or $third.schedules -ne 396){throw 'Repeat changed the scope.'}
 $third|ConvertTo-Json
}finally{Close-ShcnTask}
