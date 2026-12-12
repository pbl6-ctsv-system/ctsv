#requires -Version 7.0
[CmdletBinding()]param()
# Backend HTTP smoke only. No browser/UI, upstream transport, fund or engine assertions.
# Historical contract only; never run this journey against the configured-group schema.
throw 'NCTDT07_RETIRED_TOOL: Use NhomCtdt.Smoke.ps1 / NhomCtdtUi.Smoke.ps1. No legacy receipts are remapped or reseeded.'
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot;$taskConfig=Read-DevConfig $taskHome
$taskState=Get-Content (Join-Path $taskHome 'processes.json') -Raw|ConvertFrom-Json
foreach($p in @($taskState.Backend,$taskState.Frontend)){if(-not(Test-DevProcessIdentity $p (Get-DevProcess $p.Pid))){throw 'Expected owned daily launcher processes'}}
if((Get-Content (Join-Path $taskHome 'build-source.sha256') -Raw).Trim() -cne (Get-DevSourceHash $taskRoot)){throw 'DEV source/JAR mismatch'}
& (Join-Path $PSScriptRoot 'DirectInput.Fixture.ps1')
$fixture=Get-Content (Join-Path $taskHome 'hocbong-hsi56-fixture.json') -Raw|ConvertFrom-Json
if($fixture.marker -cne 'SYN-HB-HSI56-20261202' -or $fixture.database -cne 'ctsv_dev'){throw 'Wrong owned fixture'}
$taskOrigin='https://127.0.0.1:'+$taskConfig.FrontendPort;$taskBase='/api/ctsv/hoc-bong';$taskMedia='application/vnd.ctsv.hocbong.groups-1+json'
$actors=@{};$stages=[Collections.Generic.List[string]]::new()
function Assert-Direct([bool]$Value,[string]$Message){if(-not $Value){throw $Message}}
function Invoke-Direct($Actor,[string]$Path,[string]$Method='GET',[hashtable]$Headers=@{},$Body=$null){
 # WebRequestSession retains custom headers. Each request must express its own preconditions/key.
 foreach($key in @('If-Match','Idempotency-Key')){[void]$Actor.Session.Headers.Remove($key)}
 $requestHeaders=@{Authorization='Bearer '+$Actor.Token;Origin=$taskOrigin;'X-CSRF-Protection'='1';Accept=$taskMedia}
 foreach($key in $Headers.Keys){$requestHeaders[$key]=$Headers[$key]}
 $requestArgs=@{Uri=$taskOrigin+$Path;Method=$Method;WebSession=$Actor.Session;Headers=$requestHeaders;SkipHttpErrorCheck=$true;TimeoutSec=30}
 if($Method -ne 'GET'){$requestArgs.ContentType='application/json;charset=UTF-8';$requestArgs.Body=($Body|ConvertTo-Json -Depth 15 -Compress)}
 $r=Invoke-WebRequest @requestArgs;$raw=if($r.Content -is [byte[]]){[Text.Encoding]::UTF8.GetString($r.Content)}else{[string]$r.Content}
 return @{Status=[int]$r.StatusCode;Body=($raw|ConvertFrom-Json);Headers=$r.Headers}
}
try {
 foreach($role in @('specialist','student')){
  $account=$taskConfig.Accounts.$role;$session=[Microsoft.PowerShell.Commands.WebRequestSession]::new();$password=Open-DevSecret $account.Password
  try{$body=@{username=$account.Username;password=$password}|ConvertTo-Json -Compress;$login=Invoke-WebRequest -Uri ($taskOrigin+'/api/xac-thuc/dang-nhap') -Method Post -WebSession $session -Headers @{Origin=$taskOrigin;'X-CSRF-Protection'='1'} -ContentType application/json -Body $body -SkipHttpErrorCheck -TimeoutSec 30}finally{$password=$null;$body=$null}
  Assert-Direct ([int]$login.StatusCode -eq 200) ('Login failed '+$role);$actors[$role]=@{Session=$session;Token=($login.Content|ConvertFrom-Json).accessToken};$login=$null
 }
 $cv=$actors.specialist;$stages.Add('login-two-real-roles')
 $lookup=Invoke-Direct $cv ($taskBase+'/kkht/lenh-tao-dot/'+$fixture.groupRequestId) 'GET' @{Accept='application/json'}
 Assert-Direct ($lookup.Status -eq 200) 'Run GroupScope smoke once to create its owned draft; do not create an arbitrary round'
 $id=[string]$lookup.Body.roundId;$path=$taskBase+'/kkht/dot-xet/'+$id
 $context=Invoke-Direct $cv ($path+'/ngu-canh-chuan-bi')
 Assert-Direct ($context.Status -eq 200 -and $context.Body.round.id -ceq $id -and $context.Body.scope.formatVersion -eq 5) 'Group context unavailable'
 $tag=[string]$context.Body.roundEtag
 Assert-Direct ([string]$context.Headers.ETag[0] -cne $tag) 'Context ETag was confused with round ETag'
 $stages.Add('group-context-and-round-etag')
 $check=Invoke-Direct $cv ($path+'/kiem-tra-du-lieu') 'GET' @{'If-Match'=$tag}
 Assert-Direct ($check.Status -eq 200 -and $check.Body.canUseData -and $check.Body.studentCount -eq 2 -and $check.Body.notAssessedCount -eq 1 -and $check.Body.courseCount -eq 2 -and $check.Body.errorCount -eq 0) 'Live data check failed'
 Assert-Direct ($check.Body.tuitionTotal -ceq $fixture.expectedTuition) ('Full tuition mismatch: actual='+$check.Body.tuitionTotal+' expected='+$fixture.expectedTuition)
 $a=@($check.Body.students|Where-Object{$_.studentId -ceq $fixture.studentIds[0]});$b=@($check.Body.students|Where-Object{$_.studentId -ceq $fixture.studentIds[1]})
 Assert-Direct ($a.Count -eq 1 -and $a[0].programmeId -ceq $fixture.programmeIds[0] -and $a[0].academicAverage -ceq '9.123456789') 'Historical programme/decimal mismatch'
 Assert-Direct ($b.Count -eq 1 -and $null -eq $b[0].academicAverage -and $b[0].notAssessedReason -ceq 'Không xét: chưa có điểm trung bình học bổng' -and $b[0].tuition -ceq '20000000') 'NULLaverage handling mismatch'
 $stages.Add('live-academic-courses-tuition-historical-programme')
 $again=Invoke-Direct $cv ($path+'/kiem-tra-du-lieu') 'GET' @{'If-Match'=$tag}
 Assert-Direct ($again.Status -eq 200 -and $again.Body.sourceRevision -ceq $check.Body.sourceRevision -and $again.Body.context.roundEtag -ceq $tag) 'Repeated check changed context/revision'
 $stages.Add('repeated-read-stable-context')
 $page=Invoke-Direct $cv ($path+'/kiem-tra-du-lieu?notAssessed=true&page=0&size=1') 'GET' @{'If-Match'=$tag}
 Assert-Direct ($page.Status -eq 200 -and @($page.Body.students).Count -eq 1 -and $page.Body.students[0].studentId -ceq $fixture.studentIds[1] -and $page.Body.studentCount -eq 2 -and $page.Body.tuitionTotal -ceq $fixture.expectedTuition) 'NULLaverage page changed global tuition/counts'
 $stages.Add('not-assessed-list-with-full-tuition')
 $missing=Invoke-Direct $cv ($path+'/kiem-tra-du-lieu');Assert-Direct ($missing.Status -eq 428 -and $missing.Body.code -ceq 'PRECONDITION_REQUIRED') 'Missing round tag not rejected'
 $stale=Invoke-Direct $cv ($path+'/kiem-tra-du-lieu') 'GET' @{'If-Match'='"stale-hsi"'};Assert-Direct ($stale.Status -eq 412 -and $stale.Body.code -ceq 'VERSION_CONFLICT') 'Stale context not rejected'
 $stages.Add('missing-and-stale-context')
 $retired=Invoke-Direct $cv ($path+'/snapshot-hoc-vu') 'POST' @{Accept='application/json';'If-Match'=$tag;'Idempotency-Key'=[guid]::NewGuid()} @{}
 Assert-Direct ($retired.Status -eq 410 -and $retired.Body.code -ceq 'INPUT_PREPARATION_RETIRED') 'Fresh snapshot not retired'
 $retired=Invoke-Direct $cv ($path+'/hoc-phi/xem-truoc') 'POST' @{Accept='application/json'} @{file='not-base64'}
 Assert-Direct ($retired.Status -eq 410 -and $retired.Body.code -ceq 'INPUT_PREPARATION_RETIRED') 'Fresh file preview not retired'
 $retired=Invoke-Direct $cv ($path+'/hoc-phi/xac-nhan') 'POST' @{Accept='application/json';'Idempotency-Key'=[guid]::NewGuid()} @{file='not-base64'}
 Assert-Direct ($retired.Status -eq 410 -and $retired.Body.code -ceq 'INPUT_PREPARATION_RETIRED') 'Fresh file confirmation not retired'
 $stages.Add('snapshot-preview-confirm-retired-without-file-parse')
 foreach($suffix in @('/ngu-canh-chuan-bi','/kiem-tra-du-lieu')){$denied=Invoke-Direct $actors.student ($path+$suffix);Assert-Direct ($denied.Status -eq 403) 'Student reached specialist data'}
 $denied=Invoke-Direct $actors.student ($path+'/hoc-phi/xac-nhan') 'POST' @{Accept='application/json';'Idempotency-Key'=[guid]::NewGuid()} @{};Assert-Direct ($denied.Status -eq 403) 'Retirement leaked before capability check'
 $stages.Add('student-context-data-and-retired-command-denied')
 $legacyFile=Join-Path $taskHome 'hocbong-t043-fixture.json';$oldAcademic=Join-Path $taskHome 'hocbong-t043-smoke.json';$oldFees=Join-Path $taskHome 'hocbong-t044-smoke.json'
 if((Test-Path $legacyFile) -and (Test-Path $oldAcademic) -and (Test-Path $oldFees)){
  $oldFixture=Get-Content $legacyFile -Raw|ConvertFrom-Json;$oldA=Get-Content $oldAcademic -Raw|ConvertFrom-Json;$oldF=Get-Content $oldFees -Raw|ConvertFrom-Json
  Assert-Direct ($oldFixture.marker -ceq 'SYN-HB-T043-20261201' -and $oldFixture.database -ceq 'ctsv_dev' -and $oldA.Task -ceq 'T04.3' -and $oldF.Task -ceq 'T04.4') 'Non-owned legacy receipts'
  $oldPath=$taskBase+'/kkht/dot-xet/'+$oldFixture.roundId
  $historical=Invoke-Direct $cv ($oldPath+'/snapshot-hoc-vu/'+$oldA.SnapshotId) 'GET' @{Accept='application/json'}
  Assert-Direct ($historical.Status -eq 200 -and $historical.Body.id -ceq [string]$oldA.SnapshotId) 'Legacy academic header unreadable'
  $historical=Invoke-Direct $cv ($oldPath+'/du-lieu-chuan-bi/'+$oldF.PreparedInputId+'/sinh-vien') 'GET' @{Accept='application/json'}
  Assert-Direct ($historical.Status -eq 200 -and @($historical.Body.items).Count -eq 2) 'Legacy prepared students unreadable'
  $stages.Add('legacy-exact-snapshot-and-tuition-students-read')
 }
 $after=Invoke-Direct $cv ($path+'/ngu-canh-chuan-bi');Assert-Direct ($after.Status -eq 200 -and $after.Body.roundEtag -ceq $tag -and $after.Body.round.inputRevision -eq $context.Body.round.inputRevision) 'Reads/retired commands touched round'
 $stages.Add('round-unchanged-after-reads-and-retired-writes')
 @{Task='HSI-05-06';Database='ctsv_dev';Origin=$taskOrigin;Source='daily launcher HTTPS/JWT/Foundation/SQL REAL; no upstream transport or UI';Marker=$fixture.marker;RoundId=$id;Stages=@($stages)}|ConvertTo-Json -Depth 6|Set-Content (Join-Path $taskHome 'hocbong-hsi56-smoke.json')
 "HSI05/06 DEV HTTP stages PASS: $($stages.Count)"
}finally{
 foreach($actor in $actors.Values){if($actor.Token){try{$logout=Invoke-WebRequest -Uri ($taskOrigin+'/api/xac-thuc/dang-xuat') -Method Post -WebSession $actor.Session -Headers @{Authorization='Bearer '+$actor.Token;Origin=$taskOrigin;'X-CSRF-Protection'='1'} -SkipHttpErrorCheck -TimeoutSec 30;Assert-Direct ([int]$logout.StatusCode -eq 204) 'Logout failed'}finally{$actor.Token=$null}}}
 $actors.Clear()
}
