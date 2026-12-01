#requires -Version 7.0
[CmdletBinding()]param()
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot;$taskConfig=Read-DevConfig $taskHome
$taskState=Get-Content (Join-Path $taskHome 'processes.json') -Raw|ConvertFrom-Json
foreach($p in @($taskState.Backend,$taskState.Frontend)){if(-not(Test-DevProcessIdentity $p (Get-DevProcess $p.Pid))){throw 'Expected owned daily launcher processes'}}
if((Get-Content (Join-Path $taskHome 'build-source.sha256') -Raw).Trim() -cne (Get-DevSourceHash $taskRoot)){throw 'DEV source/JAR mismatch'}
& (Join-Path $PSScriptRoot 'HocVuSnapshot.Fixture.ps1') # read-only DB ownership/marker guard
& (Join-Path $PSScriptRoot 'HocPhi.Fixture.ps1') -Apply # only owned SYN workbook
$fixture=Get-Content (Join-Path $taskHome 'hocbong-t043-fixture.json') -Raw|ConvertFrom-Json
$academic=Get-Content (Join-Path $taskHome 'hocbong-t043-smoke.json') -Raw|ConvertFrom-Json
if($fixture.marker -cne 'SYN-HB-T043-20261201' -or $fixture.database -cne 'ctsv_dev' -or $academic.Task -cne 'T04.3'){throw 'Missing or non-owned academic fixture receipt'}
$taskOrigin='https://127.0.0.1:'+$taskConfig.FrontendPort;$taskPath='/api/ctsv/hoc-bong/kkht/dot-xet/'+$fixture.roundId
$fileBytes=[IO.File]::ReadAllBytes((Join-Path $taskHome 'hocbong-t044-synthetic.xlsx'));$fileHash=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($fileBytes)).ToLowerInvariant();$file64=[Convert]::ToBase64String($fileBytes)
$actors=@{};$stages=[Collections.Generic.List[string]]::new()
function Assert-Tuition([bool]$Value,[string]$Message){if(-not $Value){throw $Message}}
function Invoke-Tuition($Actor,[string]$Path,[string]$Method='GET',[hashtable]$Headers=@{},$Body=$null){
 $args=@{Uri=$taskOrigin+$Path;Method=$Method;WebSession=$Actor.Session;Headers=(@{Authorization='Bearer '+$Actor.Token;Origin=$taskOrigin;'X-CSRF-Protection'='1'}+$Headers);SkipHttpErrorCheck=$true}
 if($Method -ne 'GET'){$args.ContentType='application/json;charset=UTF-8';$args.Body=($Body|ConvertTo-Json -Depth 8 -Compress)}
 $r=Invoke-WebRequest @args;$raw=if($r.Content -is [byte[]]){[Text.Encoding]::UTF8.GetString($r.Content)}else{[string]$r.Content}
 return @{Status=[int]$r.StatusCode;Body=($raw|ConvertFrom-Json);Headers=$r.Headers}
}
try{
 foreach($role in @('specialist','student')){
  $account=$taskConfig.Accounts.$role;$session=[Microsoft.PowerShell.Commands.WebRequestSession]::new();$password=Open-DevSecret $account.Password
  try{$loginBody=@{username=$account.Username;password=$password}|ConvertTo-Json -Compress;$login=Invoke-WebRequest -Uri ($taskOrigin+'/api/xac-thuc/dang-nhap') -Method Post -WebSession $session -Headers @{Origin=$taskOrigin;'X-CSRF-Protection'='1'} -ContentType application/json -Body $loginBody -SkipHttpErrorCheck}finally{$password=$null;$loginBody=$null}
  Assert-Tuition ([int]$login.StatusCode -eq 200) ('Login failed '+$role);$actors[$role]=@{Session=$session;Token=($login.Content|ConvertFrom-Json).accessToken};$login=$null
 }
 $stages.Add('login-two-real-roles');$cv=$actors.specialist
 $context=Invoke-Tuition $cv ($taskPath+'/ngu-canh-chuan-bi');Assert-Tuition ($context.Status -eq 200) 'Saved context unavailable'
 foreach($g in $context.Body.scope.groups){Assert-Tuition ($g.nationalMajorCode -ceq 'SYN-HB-V05-20261130' -and $g.programCode.StartsWith('SYN-HB-V05-20261130-')) 'Non-owned round scope'}
 Assert-Tuition (($context.Body.scope.groups|Measure-Object studentCount -Sum).Sum -eq 2) 'Expected exact two SYN students';$stages.Add('owned-scope-context')
 $intentPath=Join-Path $taskHome 'hocbong-t044-request.json';$intent=$null
 if(Test-Path $intentPath){$intent=Get-Content $intentPath -Raw|ConvertFrom-Json;Assert-Tuition ($intent.roundId -ceq $fixture.roundId -and $intent.fileHash -ceq $fileHash -and $intent.academicSnapshotId -ceq $academic.SnapshotId) 'Existing intent differs; do not resend'}
 if($null -eq $intent){
  $preview=Invoke-Tuition $cv ($taskPath+'/hoc-phi/xem-truoc') 'POST' @{'If-Match'=$context.Body.roundEtag} @{academicSnapshotId=$academic.SnapshotId;file=$file64}
  Assert-Tuition ($preview.Status -eq 200 -and $preview.Body.canConfirm -eq $true -and $preview.Body.studentCount -eq 2 -and $preview.Body.coveredCount -eq 2 -and $preview.Body.fileHash -ceq $fileHash -and $preview.Body.sourceStatus -ceq 'UNCONFIGURED') 'SYN tuition preview failed'
  $intent=@{roundId=$fixture.roundId;academicSnapshotId=$academic.SnapshotId;roundEtag=$context.Body.roundEtag;previewRevision=$preview.Body.previewRevision;fileHash=$fileHash;requestId=[guid]::NewGuid().ToString()};$intent|ConvertTo-Json|Set-Content $intentPath
  $stages.Add('preview-full-roster-before-write')
 }
 $lookup=Invoke-Tuition $cv ($taskPath+'/hoc-phi/yeu-cau/'+$intent.requestId);Assert-Tuition ($lookup.Status -in @(200,404)) 'Cannot establish previous commit; do not resend'
 if($lookup.Status -eq 404){Assert-Tuition ($context.Body.roundEtag -ceq $intent.roundEtag) 'Context changed with unknown receipt; do not resend stale intent'}
 $body=@{academicSnapshotId=$intent.academicSnapshotId;previewRevision=$intent.previewRevision;file=$file64}
 $write=Invoke-Tuition $cv ($taskPath+'/hoc-phi/xac-nhan') 'POST' @{'If-Match'=$intent.roundEtag;'Idempotency-Key'=$intent.requestId} $body
 Assert-Tuition ($write.Status -in @(200,201)) 'Confirmation failed';$b=$write.Body.preparedInput
 Assert-Tuition ($b.status -ceq 'READY' -and $b.studentCount -eq 2 -and $b.tuitionCount -eq 2 -and $b.notAssessedCount -eq 1 -and $b.courseCount -eq 1) 'Wrong full input counts';$stages.Add('confirm-atomic-full-input')
 # Discard the response object deliberately: establish the committed ID using actor/request receipt.
 $committedId=[string]$b.id;$write=$null;$receipt=Invoke-Tuition $cv ($taskPath+'/hoc-phi/yeu-cau/'+$intent.requestId)
 Assert-Tuition ($receipt.Status -eq 200 -and $receipt.Body.preparedInput.id -ceq $committedId) 'Receipt cannot recover committed request';$stages.Add('receipt-recovers-discarded-response')
 $replay=Invoke-Tuition $cv ($taskPath+'/hoc-phi/xac-nhan') 'POST' @{'If-Match'=$intent.roundEtag;'Idempotency-Key'=$intent.requestId} $body
 Assert-Tuition ($replay.Status -eq 200 -and $replay.Body.preparedInput.id -ceq $committedId) 'Replay created another input';$stages.Add('same-key-replay')
 $current=Invoke-Tuition $cv ($taskPath+'/du-lieu-chuan-bi');Assert-Tuition ($current.Status -eq 200 -and $current.Body.current.id -ceq $committedId -and $current.Body.roundEtag -ceq $receipt.Body.roundEtag) 'Current pointer/tag mismatch';$stages.Add('current-manifest-pointer')
 $students=Invoke-Tuition $cv ($taskPath+'/du-lieu-chuan-bi/'+$committedId+'/sinh-vien');Assert-Tuition ($students.Status -eq 200 -and $students.Body.totalElements -eq 2) 'Student readback failed'
 $a=@($students.Body.items|Where-Object{$_.studentId -ceq $fixture.studentA});$n=@($students.Body.items|Where-Object{$_.studentId -ceq $fixture.studentB})
 Assert-Tuition ($a.Count -eq 1 -and $a[0].paidTuition -ceq '0' -and $n.Count -eq 1 -and $n[0].paidTuition -ceq '1234567.8901234567' -and $null -eq $n[0].academicAverage -and $n[0].notAssessedReason -ceq 'Không xét: chưa có điểm trung bình học bổng') 'Exact money0/NULL-average source lost';$stages.Add('frozen-money-zero-and-not-assessed')
 $courses=Invoke-Tuition $cv ($taskPath+'/du-lieu-chuan-bi/'+$committedId+'/sinh-vien/'+$fixture.studentA+'/hoc-phan');Assert-Tuition ($courses.Status -eq 200 -and $courses.Body.items[0].grade -ceq '8.5' -and $courses.Body.items[0].retakeSource -ceq '1') 'Academic course reference lost';$stages.Add('exact-academic-course-reference')
 $ready=Invoke-Tuition $cv ($taskPath+'/hoc-phi/xem-truoc') 'POST' @{'If-Match'=$current.Body.roundEtag} @{academicSnapshotId=$intent.academicSnapshotId;file=$null}
 Assert-Tuition ($ready.Status -eq 200 -and $ready.Body.canConfirm -eq $true -and $ready.Body.missingCount -eq 0 -and @($ready.Body.items|Where-Object{$_.source -cne 'STORED'}).Count -eq 0) 'Stored fee versions still demand an upload';$stages.Add('no-file-needed-for-confirmed-versions')
 $denied=Invoke-Tuition $actors.student ($taskPath+'/du-lieu-chuan-bi/'+$committedId);Assert-Tuition ($denied.Status -eq 403 -and $denied.Body.code -ceq 'FORBIDDEN') 'Student access not denied';$stages.Add('student-denied')
 $anon=Invoke-WebRequest -Uri ($taskOrigin+$taskPath+'/du-lieu-chuan-bi/'+$committedId) -SkipHttpErrorCheck;Assert-Tuition ([int]$anon.StatusCode -eq 401) 'Anonymous access not denied';$stages.Add('anonymous-denied')
 [ordered]@{Task='T04.4';Database='ctsv_dev';URL=$taskOrigin;Services='REAL HTTPS/Vite/Tomcat/Auth/Foundation/HB/SQL; Finance UNCONFIGURED, no engine';Stages=@($stages);PreparedInputId=$committedId}|ConvertTo-Json -Depth 5|Set-Content (Join-Path $taskHome 'hocbong-t044-smoke.json')
 'PASS '+$stages.Count+' DEV stages: '+($stages -join ', ')
}finally{
 foreach($actor in $actors.Values){try{[void](Invoke-WebRequest -Uri ($taskOrigin+'/api/xac-thuc/dang-xuat') -Method Post -WebSession $actor.Session -Headers @{Authorization='Bearer '+$actor.Token;Origin=$taskOrigin;'X-CSRF-Protection'='1'} -ContentType application/json -Body '{}' -SkipHttpErrorCheck)}finally{$actor.Token=$null}}
 $file64=$null;$fileBytes=$null
}
