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
& (Join-Path $PSScriptRoot 'HocVuSnapshot.Fixture.ps1') # default read-only DB guard
$taskFixture=Get-Content (Join-Path $taskHome 'hocbong-t043-fixture.json') -Raw|ConvertFrom-Json
if($taskFixture.marker -cne 'SYN-HB-T043-20261201' -or $taskFixture.database -cne 'ctsv_dev'){throw 'Wrong SYN receipt'}
$taskOrigin='https://127.0.0.1:'+$taskConfig.FrontendPort
$taskPath='/api/ctsv/hoc-bong/kkht/dot-xet/'+$taskFixture.roundId
$taskActors=@{};$taskPassed=[Collections.Generic.List[string]]::new()
function Assert-SnapshotSmoke([bool]$Value,[string]$Message){if(-not $Value){throw $Message}}
function Invoke-SnapshotSmoke($Actor,[string]$Path,[string]$Method='GET',[hashtable]$Extra=@{},[string]$Body=''){
 $headers=@{Authorization='Bearer '+$Actor.Token;Origin=$taskOrigin;'X-CSRF-Protection'='1'}+$Extra
 $args=@{Uri=$taskOrigin+$Path;Method=$Method;WebSession=$Actor.Session;Headers=$headers;SkipHttpErrorCheck=$true}
 if($Method -ne 'GET'){$args.ContentType='application/json';$args.Body=$Body}
 $r=Invoke-WebRequest @args;$raw=if($r.Content -is [byte[]]){[Text.Encoding]::UTF8.GetString($r.Content)}else{[string]$r.Content}
 return @{Status=[int]$r.StatusCode;Headers=$r.Headers;Body=($raw|ConvertFrom-Json)}
}
try{
 foreach($role in @('specialist','student')){
  $account=$taskConfig.Accounts.$role;$session=[Microsoft.PowerShell.Commands.WebRequestSession]::new();$password=Open-DevSecret $account.Password
  try{$body=@{username=$account.Username;password=$password}|ConvertTo-Json -Compress;$login=Invoke-WebRequest -Uri ($taskOrigin+'/api/xac-thuc/dang-nhap') -Method Post -WebSession $session -Headers @{Origin=$taskOrigin;'X-CSRF-Protection'='1'} -ContentType application/json -Body $body -SkipHttpErrorCheck}
  finally{$password=$null;$body=$null}
  Assert-SnapshotSmoke ([int]$login.StatusCode -eq 200) ('Login failed '+$role)
  $taskActors[$role]=@{Session=$session;Token=($login.Content|ConvertFrom-Json).accessToken};$login=$null
 }
 $taskPassed.Add('login-two-roles-real-auth');$cv=$taskActors.specialist
 $context=Invoke-SnapshotSmoke $cv ($taskPath+'/ngu-canh-chuan-bi');Assert-SnapshotSmoke ($context.Status -eq 200) 'Context unavailable'
 foreach($group in $context.Body.scope.groups){Assert-SnapshotSmoke ($group.programCode.StartsWith('SYN-HB-V05-20261130-') -and $group.nationalMajorCode -ceq 'SYN-HB-V05-20261130') 'Non-owned scope'}
 Assert-SnapshotSmoke (($context.Body.scope.groups|Measure-Object -Property studentCount -Sum).Sum -eq 2) 'Expected two owned SYN students'
 $taskPassed.Add('saved-context-owned-scope')
 $intentPath=Join-Path $taskHome 'hocbong-t043-request.json'
 if(Test-Path $intentPath){$intent=Get-Content $intentPath -Raw|ConvertFrom-Json;Assert-SnapshotSmoke ($intent.roundId -ceq $taskFixture.roundId) 'Receipt round changed'}
 else{$intent=@{roundId=$taskFixture.roundId;requestId=[guid]::NewGuid().ToString();roundEtag=$context.Body.roundEtag};$intent|ConvertTo-Json|Set-Content $intentPath}
 $receipt=Invoke-SnapshotSmoke $cv ($taskPath+'/snapshot-hoc-vu/yeu-cau/'+$intent.requestId)
 Assert-SnapshotSmoke ($receipt.Status -in @(200,404)) 'Cannot determine previous commit; do not resend'
 if($receipt.Status -eq 404){Assert-SnapshotSmoke ($context.Body.roundEtag -ceq $intent.roundEtag) 'Unknown receipt with changed context; do not resend stale intent'}
 $write=Invoke-SnapshotSmoke $cv ($taskPath+'/snapshot-hoc-vu') 'POST' @{'If-Match'=$intent.roundEtag;'Idempotency-Key'=$intent.requestId} '{}'
 Assert-SnapshotSmoke ($write.Status -in @(200,201)) 'Academic preparation failed'
 $b=$write.Body;Assert-SnapshotSmoke ($b.status -ceq 'READY' -and $b.studentCount -eq 2 -and $b.notAssessedCount -eq 1 -and $b.courseCount -eq 1) 'Wrong component counts'
 $taskPassed.Add('prepare-component-counts')
 $again=Invoke-SnapshotSmoke $cv ($taskPath+'/snapshot-hoc-vu') 'POST' @{'If-Match'=$intent.roundEtag;'Idempotency-Key'=$intent.requestId} '{}'
 Assert-SnapshotSmoke ($again.Status -eq 200 -and $again.Body.id -ceq $b.id) 'Replay created another component';$taskPassed.Add('same-key-replay')
 $lookup=Invoke-SnapshotSmoke $cv ($taskPath+'/snapshot-hoc-vu/yeu-cau/'+$intent.requestId)
 Assert-SnapshotSmoke ($lookup.Status -eq 200 -and $lookup.Body.id -ceq $b.id) 'Receipt readback mismatch';$taskPassed.Add('receipt-after-write')
 $skipped=Invoke-SnapshotSmoke $cv ($taskPath+'/snapshot-hoc-vu/'+$b.id+'/sinh-vien?khongXet=true')
 Assert-SnapshotSmoke ($skipped.Status -eq 200 -and $skipped.Body.totalElements -eq 1 -and $null -eq $skipped.Body.items[0].academicAverage -and $skipped.Body.items[0].notAssessedReason -ceq 'Không xét: chưa có điểm trung bình học bổng') 'NULL average lost/reason missing'
 $assessed=Invoke-SnapshotSmoke $cv ($taskPath+'/snapshot-hoc-vu/'+$b.id+'/sinh-vien?khongXet=false')
 Assert-SnapshotSmoke ($assessed.Status -eq 200 -and $assessed.Body.totalElements -eq 1 -and $assessed.Body.items[0].studentId -ceq $taskFixture.studentA -and $assessed.Body.items[0].academicAverage -ceq '9.1' -and $assessed.Body.items[0].conductScore -ceq '90' -and $assessed.Body.items[0].graduationEligible -eq $true) 'Academic/graduation readback mismatch'
 $taskPassed.Add('academic-and-graduation-readback')
 $grades=Invoke-SnapshotSmoke $cv ($taskPath+'/snapshot-hoc-vu/'+$b.id+'/sinh-vien/'+$taskFixture.studentA+'/hoc-phan')
 Assert-SnapshotSmoke ($grades.Status -eq 200 -and $grades.Body.totalElements -eq 1 -and $grades.Body.items[0].grade -ceq '8.5' -and $grades.Body.items[0].retakeSource -ceq '1') 'Course/retake readback failed';$taskPassed.Add('null-and-retake-readback')
 $after=Invoke-SnapshotSmoke $cv ($taskPath+'/ngu-canh-chuan-bi')
 Assert-SnapshotSmoke ($after.Status -eq 200 -and $after.Body.roundEtag -ceq $b.roundEtag -and $after.Body.round.inputRevision -eq $context.Body.round.inputRevision) 'Round ETag/revision mismatch';$taskPassed.Add('round-context-after-publish')
 $denied=Invoke-SnapshotSmoke $taskActors.student ($taskPath+'/snapshot-hoc-vu/'+$b.id)
 Assert-SnapshotSmoke ($denied.Status -eq 403 -and $denied.Body.code -ceq 'FORBIDDEN') 'Student snapshot access not denied';$taskPassed.Add('student-denied')
 $anonymous=Invoke-WebRequest -Uri ($taskOrigin+$taskPath+'/snapshot-hoc-vu/'+$b.id) -SkipHttpErrorCheck
 Assert-SnapshotSmoke ([int]$anonymous.StatusCode -eq 401) 'Anonymous snapshot access not denied';$taskPassed.Add('anonymous-denied')
 [ordered]@{Task='T04.3';Database='ctsv_dev';URL=$taskOrigin;Services='REAL HTTPS/Vite/Tomcat/Auth/Foundation/HB/SQL; no SIS/finance/engine';Stages=@($taskPassed);SnapshotId=$b.id}|ConvertTo-Json -Depth 5|Set-Content (Join-Path $taskHome 'hocbong-t043-smoke.json')
 Write-Output ('PASS '+$taskPassed.Count+' stages: '+($taskPassed -join ', '))
}finally{
 foreach($actor in $taskActors.Values){try{[void](Invoke-WebRequest -Uri ($taskOrigin+'/api/xac-thuc/dang-xuat') -Method Post -WebSession $actor.Session -Headers @{Authorization='Bearer '+$actor.Token;Origin=$taskOrigin;'X-CSRF-Protection'='1'} -ContentType application/json -Body '{}' -SkipHttpErrorCheck)}finally{$actor.Token=$null}}
}
