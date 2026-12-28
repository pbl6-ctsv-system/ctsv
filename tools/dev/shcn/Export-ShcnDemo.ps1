#requires -Version 7.0
. "$PSScriptRoot/Authz.Dev.Common.ps1"
try {
 Open-ShcnTarget
 $sql=Get-Content "$PSScriptRoot/Export-ShcnDemo.sql" -Raw
 $json=(Read-ShcnRows $sql).payload
 $data=ConvertFrom-Json -InputObject $json
 if($data.classes.Count -ne 396 -or ($data.classes.teacherNotes|Measure-Object -Sum).Sum -ne 395){throw 'Unexpected 2520 schedule or recommendations.'}
 $file=Join-Path $shcnRoot 'target/SHCN-2520.json'
 [IO.File]::WriteAllText($file,$json,[Text.UTF8Encoding]::new($false))
 Get-FileHash $file | Format-List
}finally{Close-ShcnTask}
