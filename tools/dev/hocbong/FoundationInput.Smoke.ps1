#requires -Version 7.0
[CmdletBinding()]param([switch]$ResumeAfterList)
# Launcher HTTPS/JWT/SQL smoke; credentials/tokens remain in RAM, fixture contains no student data.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot;$taskConfig=Read-DevConfig $taskHome
$taskState=Get-Content (Join-Path $taskHome 'processes.json') -Raw|ConvertFrom-Json
foreach($p in @($taskState.Backend,$taskState.Frontend)){if(-not(Test-DevProcessIdentity $p (Get-DevProcess $p.Pid))){throw 'Expected owned daily launcher processes'}}
if((Get-Content (Join-Path $taskHome 'build-source.sha256') -Raw).Trim() -cne (Get-DevSourceHash $taskRoot)){throw 'DEV source/JAR mismatch'}
& (Join-Path $PSScriptRoot 'FoundationInput.Fixture.ps1') # default read-only guard
$fixture=Get-Content (Join-Path $taskHome 'hocbong-hsi-fixture.json') -Raw|ConvertFrom-Json
if($fixture.marker -cne 'SYN-HB-HSI-20261202' -or $fixture.database -cne 'ctsv_dev'){throw 'Wrong fixture receipt'}
$taskOrigin='https://127.0.0.1:'+$taskConfig.FrontendPort;$taskBase='/api/ctsv/hoc-bong';$taskMedia='application/vnd.ctsv.hocbong.foundation-1+json'
$actors=@{};$stages=[Collections.Generic.List[string]]::new()
function Assert-Hsi([bool]$Value,[string]$Message){if(-not $Value){throw $Message}}
function Invoke-Hsi($Actor,[string]$Path,[string]$Method='GET',[hashtable]$Headers=@{},$Body=$null){
 # WebRequestSession remembers headers; reset Accept on every request to avoid changing API lane accidentally.
 $requestHeaders=@{Authorization='Bearer '+$Actor.Token;Origin=$taskOrigin;'X-CSRF-Protection'='1';Accept='application/json'}
 foreach($key in $Headers.Keys){$requestHeaders[$key]=$Headers[$key]}
 $requestArgs=@{Uri=$taskOrigin+$Path;Method=$Method;WebSession=$Actor.Session;Headers=$requestHeaders;SkipHttpErrorCheck=$true;TimeoutSec=30}
 if($Method -ne 'GET'){$requestArgs.ContentType='application/json;charset=UTF-8';$requestArgs.Body=($Body|ConvertTo-Json -Depth 12 -Compress)}
 $r=Invoke-WebRequest @requestArgs;$raw=if($r.Content -is [byte[]]){[Text.Encoding]::UTF8.GetString($r.Content)}else{[string]$r.Content}
 return @{Status=[int]$r.StatusCode;Body=($raw|ConvertFrom-Json);Headers=$r.Headers}
}
try {
 foreach($role in @('specialist','student')){
  $account=$taskConfig.Accounts.$role;$session=[Microsoft.PowerShell.Commands.WebRequestSession]::new();$password=Open-DevSecret $account.Password
  try{$body=@{username=$account.Username;password=$password}|ConvertTo-Json -Compress;$login=Invoke-WebRequest -Uri ($taskOrigin+'/api/xac-thuc/dang-nhap') -Method Post -WebSession $session -Headers @{Origin=$taskOrigin;'X-CSRF-Protection'='1'} -ContentType application/json -Body $body -SkipHttpErrorCheck -TimeoutSec 30}finally{$password=$null;$body=$null}
  Assert-Hsi ([int]$login.StatusCode -eq 200) ('Login failed '+$role);$actors[$role]=@{Session=$session;Token=($login.Content|ConvertFrom-Json).accessToken};$login=$null
 }
 $cv=$actors.specialist;$stages.Add('login-two-real-roles')
 if(-not $ResumeAfterList){
 $term=Invoke-Hsi $cv ($taskBase+'/hoc-ky/'+$fixture.semesterId)
 Assert-Hsi ($term.Status -eq 200 -and $term.Body.id -ceq $fixture.semesterId -and $term.Body.code -ceq '9810' -and $term.Body.selectable) 'Canonical period read failed'
 $stages.Add('canonical-semester')
 $cat=Invoke-Hsi $cv ($taskBase+'/kkht/pham-vi-nguon?semesterId='+$fixture.semesterId+'&programId='+$fixture.programId) 'GET' @{Accept=$taskMedia}
 Assert-Hsi ($cat.Status -eq 200 -and $cat.Body.formatVersion -eq 4) 'Canonical programme catalogue failed'
 $selected=@($cat.Body.items|Where-Object{$_.programId -ceq $fixture.programId});Assert-Hsi ($selected.Count -eq 1 -and $selected[0].programCode -ceq 'SYN-HB-HSI-20261202-CTDT') 'Wrong programme selection'
 $stages.Add('catalogue-without-roster')
 $command=@{semesterId=$fixture.semesterId;catalogRevision=$cat.Body.catalogRevision;scope=@{mode='groups';groups=@(@{nationalMajorId=$selected[0].nationalMajorId;programId=$fixture.programId})};ruleVersionId=$fixture.ruleVersionId;applyGraduationEligibility=$false;programTypeFilter='KHONG_LOC'}
 $requestFile=Join-Path $taskHome 'hocbong-hsi-request.json'
 if(Test-Path -LiteralPath $requestFile){$saved=Get-Content $requestFile -Raw|ConvertFrom-Json -AsHashtable;if($saved.marker -cne $fixture.marker -or $saved.command.semesterId -cne $fixture.semesterId){throw 'Non-owned request receipt'};$command=$saved.command}
 else{@{marker=$fixture.marker;command=$command}|ConvertTo-Json -Depth 12|Set-Content -LiteralPath $requestFile}
 $lookup=Invoke-Hsi $cv ($taskBase+'/kkht/lenh-tao-dot/'+$fixture.requestId)
 if($lookup.Status -eq 404){$created=Invoke-Hsi $cv ($taskBase+'/kkht/dot-xet') 'POST' @{Accept=$taskMedia;'Idempotency-Key'=$fixture.requestId} $command;Assert-Hsi ($created.Status -eq 201) 'Create failed; inspect receipt before any retry';$id=[string]$created.Body.id}
 else{Assert-Hsi ($lookup.Status -eq 200) 'Unknown receipt lookup result';$id=[string]$lookup.Body.roundId}
 $path=$taskBase+'/kkht/dot-xet/'+$id;$view=Invoke-Hsi $cv $path 'GET' @{Accept=$taskMedia}
 Assert-Hsi ($view.Status -eq 200 -and $view.Body.inputModel -ceq 'FOUNDATION' -and $view.Body.semester.id -ceq $fixture.semesterId -and $view.Body.scope.formatVersion -eq 4) 'Canonical detail mismatch'
 Assert-Hsi ($null -eq $view.Body.scope.membershipRevision -and @($view.Body.scope.groups|Where-Object{$null -ne $_.studentCount}).Count -eq 0) 'Draft unexpectedly bound student membership'
 $stages.Add('create-lookup-detail-unknown-counts')
 $editCat=Invoke-Hsi $cv ($taskBase+'/kkht/pham-vi-nguon?semesterId='+$fixture.semesterId+'&roundId='+$id) 'GET' @{Accept=$taskMedia}
 Assert-Hsi ($editCat.Status -eq 200) 'Edit catalogue unavailable'
 $update=@{catalogRevision=$editCat.Body.catalogRevision;scope=$command.scope;ruleVersionId=$view.Body.ruleVersionId;applyGraduationEligibility=[bool]$view.Body.applyGraduationEligibility;programTypeFilter=$view.Body.programTypeFilter}
 $oldTag=[string]$view.Headers.ETag[0];$same=Invoke-Hsi $cv $path 'PUT' @{Accept=$taskMedia;'If-Match'=$oldTag} $update
 Assert-Hsi ($same.Status -eq 200 -and [string]$same.Headers.ETag[0] -ceq $oldTag -and $same.Body.inputRevision -eq $view.Body.inputRevision) 'No-op changed root'
 $stages.Add('no-op-etag-revision')
 $update.applyGraduationEligibility=-not $update.applyGraduationEligibility
 $changed=Invoke-Hsi $cv $path 'PUT' @{Accept=$taskMedia;'If-Match'=$oldTag} $update
 Assert-Hsi ($changed.Status -eq 200 -and [string]$changed.Headers.ETag[0] -cne $oldTag -and $changed.Body.inputRevision -eq ($view.Body.inputRevision+1)) 'Real update failed'
 $stale=Invoke-Hsi $cv $path 'PUT' @{Accept=$taskMedia;'If-Match'=$oldTag} $update;Assert-Hsi ($stale.Status -eq 412 -and $stale.Body.code -ceq 'VERSION_CONFLICT') 'Stale write not rejected'
 $stages.Add('update-cas-and-stale-rejection')
 $replay=Invoke-Hsi $cv ($taskBase+'/kkht/dot-xet') 'POST' @{Accept=$taskMedia;'Idempotency-Key'=$fixture.requestId} $command
 Assert-Hsi ($replay.Status -eq 200 -and $replay.Body.id -ceq $id -and [string]$replay.Headers.'Idempotency-Replayed'[0] -ceq 'true') 'Committed replay failed'
 $stages.Add('committed-idempotency-replay')
 $list=Invoke-Hsi $cv ($taskBase+'/kkht/dot-xet?semesterId='+$fixture.semesterId) 'GET' @{Accept=$taskMedia};Assert-Hsi ($list.Status -eq 200 -and @($list.Body.items|Where-Object{$_.id -ceq $id}).Count -eq 1) 'Canonical list missing round'
 $stages.Add('list-readback')
 }else{
  $lookup=Invoke-Hsi $cv ($taskBase+'/kkht/lenh-tao-dot/'+$fixture.requestId)
  Assert-Hsi ($lookup.Status -eq 200) 'Cannot resume without committed owned fixture'
  $id=[string]$lookup.Body.roundId;$path=$taskBase+'/kkht/dot-xet/'+$id
  $view=Invoke-Hsi $cv $path 'GET' @{Accept=$taskMedia}
  Assert-Hsi ($view.Status -eq 200 -and $view.Body.inputModel -ceq 'FOUNDATION' -and $view.Body.semester.id -ceq $fixture.semesterId) 'Resume fixture mismatch'
  $saved=Get-Content (Join-Path $taskHome 'hocbong-hsi-request.json') -Raw|ConvertFrom-Json -AsHashtable
  Assert-Hsi ($saved.marker -ceq $fixture.marker -and $saved.command.semesterId -ceq $fixture.semesterId) 'Non-owned resume command'
  $command=$saved.command;$stages.Add('resume-readback-without-repeat-writes')
 }
 $old=Invoke-Hsi $cv $path;Assert-Hsi ($old.Status -eq 409 -and $old.Body.code -ceq 'CONTRACT_UPGRADE_REQUIRED') 'Canonical ID leaked into legacy detail'
 $stages.Add('legacy-domain-guard')
 $forbidden=Invoke-Hsi $actors.student $path 'GET' @{Accept=$taskMedia};Assert-Hsi ($forbidden.Status -eq 403) 'Student reached specialist round'
 $forbiddenCreate=Invoke-Hsi $actors.student ($taskBase+'/kkht/dot-xet') 'POST' @{Accept=$taskMedia;'Idempotency-Key'=[guid]::NewGuid()} @{}
 Assert-Hsi ($forbiddenCreate.Status -eq 403) 'Missing capability did not precede input validation';$stages.Add('student-direct-read-and-write-denied')
 $next=Invoke-Hsi $cv ($taskBase+'/kkht/dot-xet') 'POST' @{Accept=$taskMedia;'Idempotency-Key'=[guid]::NewGuid()} $command
 Assert-Hsi ($next.Status -eq 409 -and $next.Body.code -ceq 'ROUND_SEQUENCE_NOT_READY') 'Round sequence bypassed absent engine proof';$stages.Add('next-round-proof-guard')
 $legacyReceipt=Join-Path $taskHome 'hocbong-t043-fixture.json'
 if(Test-Path -LiteralPath $legacyReceipt){$legacyFixture=Get-Content $legacyReceipt -Raw|ConvertFrom-Json;if($legacyFixture.marker -cne 'SYN-HB-T043-20261201'){throw 'Unknown legacy fixture'};$historical=Invoke-Hsi $cv ($taskBase+'/kkht/dot-xet/'+$legacyFixture.roundId+'/ngu-canh-chuan-bi');Assert-Hsi ($historical.Status -eq 200 -and $historical.Body.round.id -ceq [string]$legacyFixture.roundId) 'Existing legacy context no longer readable';$stages.Add('legacy-context-readback')}
 @{Task='HSI-00-04';Resumed=[bool]$ResumeAfterList;Source='launcher HTTPS/JWT/Tomcat/SQL REAL; no SIS tuition transport or verified roster';Database='ctsv_dev';Origin=$taskOrigin;Marker=$fixture.marker;RoundId=$id;Stages=@($stages)}|ConvertTo-Json -Depth 6|Set-Content (Join-Path $taskHome 'hocbong-hsi-smoke.json')
 "HSI DEV HTTP stages PASS: $($stages.Count)"
}finally{
 foreach($actor in $actors.Values){if($actor.Token){try{$logout=Invoke-WebRequest -Uri ($taskOrigin+'/api/xac-thuc/dang-xuat') -Method Post -WebSession $actor.Session -Headers @{Authorization='Bearer '+$actor.Token;Origin=$taskOrigin;'X-CSRF-Protection'='1'} -SkipHttpErrorCheck -TimeoutSec 30;Assert-Hsi ([int]$logout.StatusCode -eq 204) 'Logout failed'}finally{$actor.Token=$null}}}
 $actors.Clear()
}
