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
& (Join-Path $PSScriptRoot 'GroupScope.Fixture.ps1')
$fixture=Get-Content (Join-Path $taskHome 'hocbong-group-fixture.json') -Raw|ConvertFrom-Json
if($fixture.marker -cne 'SYN-HB-GROUP-20261202' -or $fixture.database -cne 'ctsv_dev'){throw 'Wrong owned fixture'}
$taskOrigin='https://127.0.0.1:'+$taskConfig.FrontendPort;$taskBase='/api/ctsv/hoc-bong';$taskMedia='application/vnd.ctsv.hocbong.groups-1+json'
$actors=@{};$stages=[Collections.Generic.List[string]]::new()
function Assert-Group([bool]$Value,[string]$Message){if(-not $Value){throw $Message}}
function Invoke-Group($Actor,[string]$Path,[string]$Method='GET',[hashtable]$Headers=@{},$Body=$null){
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
  Assert-Group ([int]$login.StatusCode -eq 200) ('Login failed '+$role);$actors[$role]=@{Session=$session;Token=($login.Content|ConvertFrom-Json).accessToken};$login=$null
 }
 $cv=$actors.specialist;$stages.Add('login-two-real-roles')
 $catalogPath=$taskBase+'/kkht/pham-vi-nguon?semesterId='+$fixture.semesterId+'&cohortId='+$fixture.cohortId+'&facultyId='+$fixture.facultyId+'&internalMajorId='+$fixture.internalMajorId
 $cat=Invoke-Group $cv $catalogPath
 Assert-Group ($cat.Status -eq 200 -and $cat.Body.formatVersion -eq 5 -and @($cat.Body.items).Count -eq 1 -and $cat.Body.items[0].selectable) 'Group catalogue unavailable'
 $group=$cat.Body.items[0].group
 Assert-Group ($group.cohortId -ceq $fixture.cohortId -and $group.internalMajorId -ceq $fixture.internalMajorId -and $group.facultyId -ceq $fixture.facultyId) 'Group ID domain/hierarchy mismatch'
 Assert-Group ((@($group.programmes.id|Sort-Object) -join ',') -ceq (@($fixture.programmeIds|Sort-Object) -join ',')) 'Group is not complete or includes future programme'
 $stages.Add('hierarchy-filter-complete-group-future-excluded')
 $command=@{semesterId=$fixture.semesterId;catalogRevision=$cat.Body.catalogRevision;scope=@{mode='groups';groups=@(@{cohortId=$fixture.cohortId;internalMajorId=$fixture.internalMajorId})};ruleVersionId=$fixture.ruleVersionId;applyGraduationEligibility=$false;programTypeFilter='KHONG_LOC'}
 $requestFile=Join-Path $taskHome 'hocbong-group-request.json'
 if(Test-Path -LiteralPath $requestFile){$saved=Get-Content $requestFile -Raw|ConvertFrom-Json -AsHashtable;Assert-Group ($saved.marker -ceq $fixture.marker -and $saved.command.semesterId -ceq $fixture.semesterId) 'Non-owned request receipt';$command=$saved.command}
 else{@{marker=$fixture.marker;command=$command}|ConvertTo-Json -Depth 15|Set-Content -LiteralPath $requestFile}
 $lookup=Invoke-Group $cv ($taskBase+'/kkht/lenh-tao-dot/'+$fixture.requestId) 'GET' @{Accept='application/json'}
 if($lookup.Status -eq 404){$created=Invoke-Group $cv ($taskBase+'/kkht/dot-xet') 'POST' @{'Idempotency-Key'=$fixture.requestId} $command;Assert-Group ($created.Status -eq 201) ('Create failed status='+$created.Status+'; inspect receipt before retry');$id=[string]$created.Body.id}
 else{Assert-Group ($lookup.Status -eq 200) 'Unknown receipt lookup';$id=[string]$lookup.Body.roundId}
 $path=$taskBase+'/kkht/dot-xet/'+$id;$view=Invoke-Group $cv $path
 Assert-Group ($view.Status -eq 200 -and $view.Body.inputModel -ceq 'GROUPED' -and $view.Body.semester.id -ceq $fixture.semesterId -and $view.Body.scope.formatVersion -eq 5) 'Group detail mismatch'
 Assert-Group ($null -eq $view.Body.scope.studentCount -and $null -eq $view.Body.scope.membershipRevision -and @($view.Body.scope.groups[0].programmes).Count -eq 2) 'Draft copied membership or lost programmes'
 $stages.Add('create-receipt-detail-no-student-inputs')
 $readScope=Invoke-Group $cv ($path+'/pham-vi');Assert-Group ($readScope.Status -eq 200 -and ($readScope.Body|ConvertTo-Json -Depth 15 -Compress) -ceq ($view.Body.scope|ConvertTo-Json -Depth 15 -Compress)) 'Saved scope readback mismatch';$stages.Add('saved-scope-readback')
 $editCat=Invoke-Group $cv ($catalogPath+'&roundId='+$id);Assert-Group ($editCat.Status -eq 200) 'Edit catalogue unavailable'
 $update=@{catalogRevision=$editCat.Body.catalogRevision;scope=$command.scope;ruleVersionId=$view.Body.ruleVersionId;applyGraduationEligibility=[bool]$view.Body.applyGraduationEligibility;programTypeFilter=$view.Body.programTypeFilter}
 $oldTag=[string]$view.Headers.ETag[0]
 $same=Invoke-Group $cv $path 'PUT' @{'If-Match'=$oldTag} $update
 Assert-Group ($same.Status -eq 200 -and [string]$same.Headers.ETag[0] -ceq $oldTag -and $same.Body.inputRevision -eq $view.Body.inputRevision) 'No-op changed root';$stages.Add('no-op-etag-input-revision')
 $missing=Invoke-Group $cv $path 'PUT' @{} $update;Assert-Group ($missing.Status -eq 428 -and $missing.Body.code -ceq 'PRECONDITION_REQUIRED') ('Missing ETag not rejected: status='+$missing.Status+' code='+$missing.Body.code)
 $staleCatalog=@{}+$update;$staleCatalog.catalogRevision='A'*43
 $wrong=Invoke-Group $cv $path 'PUT' @{'If-Match'=$oldTag} $staleCatalog;Assert-Group ($wrong.Status -eq 409 -and $wrong.Body.code -ceq 'SCOPE_SOURCE_CHANGED') 'Stale catalogue not rejected';$stages.Add('missing-etag-and-stale-catalogue')
 $update.applyGraduationEligibility=-not $update.applyGraduationEligibility
 $changed=Invoke-Group $cv $path 'PUT' @{'If-Match'=$oldTag} $update
 Assert-Group ($changed.Status -eq 200 -and [string]$changed.Headers.ETag[0] -cne $oldTag -and $changed.Body.inputRevision -eq ($view.Body.inputRevision+1) -and $changed.Body.scope.id -ceq $view.Body.scope.id) 'Configuration update/CAS failed'
 $stale=Invoke-Group $cv $path 'PUT' @{'If-Match'=$oldTag} $update;Assert-Group ($stale.Status -eq 412 -and $stale.Body.code -ceq 'VERSION_CONFLICT') 'Stale ETag not rejected';$stages.Add('configuration-update-and-stale-etag')
 $replay=Invoke-Group $cv ($taskBase+'/kkht/dot-xet') 'POST' @{'Idempotency-Key'=$fixture.requestId} $command
 Assert-Group ($replay.Status -eq 200 -and $replay.Body.id -ceq $id -and [string]$replay.Headers.'Idempotency-Replayed'[0] -ceq 'true') 'Committed replay failed';$stages.Add('committed-replay')
 $list=Invoke-Group $cv ($taskBase+'/kkht/dot-xet?semesterId='+$fixture.semesterId);Assert-Group ($list.Status -eq 200 -and @($list.Body.items|Where-Object{$_.id -ceq $id -and $_.inputModel -ceq 'GROUPED'}).Count -eq 1) 'Group list missing round';$stages.Add('group-list')
 $old=Invoke-Group $cv $path 'GET' @{Accept='application/vnd.ctsv.hocbong.foundation-1+json'};Assert-Group ($old.Status -eq 409 -and $old.Body.code -ceq 'CONTRACT_UPGRADE_REQUIRED') 'Group reinterpreted as legacy programme scope';$stages.Add('old-contract-upgrade-guard')
 $deny=Invoke-Group $actors.student $catalogPath;Assert-Group ($deny.Status -eq 403) 'Student reached catalogue'
 $deny=Invoke-Group $actors.student $path;Assert-Group ($deny.Status -eq 403) 'Student reached detail'
 $deny=Invoke-Group $actors.student ($taskBase+'/kkht/dot-xet') 'POST' @{'Idempotency-Key'=[guid]::NewGuid()} @{};Assert-Group ($deny.Status -eq 403) 'Input validation preceded authorization';$stages.Add('student-catalogue-detail-write-denied')
 $next=Invoke-Group $cv ($taskBase+'/kkht/dot-xet') 'POST' @{'Idempotency-Key'=[guid]::NewGuid()} $command
 Assert-Group ($next.Status -eq 409 -and $next.Body.code -ceq 'ROUND_SEQUENCE_NOT_READY') 'Absent engine proof bypassed';$stages.Add('next-round-proof-guard')
 @{Task='HB-GROUP-SCOPE';Source='daily launcher HTTPS/JWT/Tomcat/Foundation/SQL REAL; backend only';Database='ctsv_dev';Origin=$taskOrigin;Marker=$fixture.marker;RoundId=$id;Stages=@($stages)}|ConvertTo-Json -Depth 6|Set-Content (Join-Path $taskHome 'hocbong-group-smoke.json')
 "Group DEV HTTP stages PASS: $($stages.Count)"
}finally{
 foreach($actor in $actors.Values){if($actor.Token){try{$logout=Invoke-WebRequest -Uri ($taskOrigin+'/api/xac-thuc/dang-xuat') -Method Post -WebSession $actor.Session -Headers @{Authorization='Bearer '+$actor.Token;Origin=$taskOrigin;'X-CSRF-Protection'='1'} -SkipHttpErrorCheck -TimeoutSec 30;Assert-Group ([int]$logout.StatusCode -eq 204) 'Logout failed'}finally{$actor.Token=$null}}}
 $actors.Clear()
}
