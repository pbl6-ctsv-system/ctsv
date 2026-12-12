#requires -Version 7.0
[CmdletBinding()]param([ValidateSet('T05.1','T05.2-T06.1')][string]$Task='T05.1')
# Backend-only daily HTTPS/Auth/Foundation/SQL REAL. No successful enqueue or business/source writes.
# Historical contract only; never run this journey against the configured-group schema.
throw 'NCTDT07_RETIRED_TOOL: Use NhomCtdt.Smoke.ps1 / NhomCtdtUi.Smoke.ps1. No legacy receipts are remapped or reseeded.'
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot;$config=Read-DevConfig $taskHome
$state=Get-Content (Join-Path $taskHome 'processes.json') -Raw|ConvertFrom-Json
foreach($p in @($state.Backend,$state.Frontend)){if(-not(Test-DevProcessIdentity $p (Get-DevProcess $p.Pid))){throw 'Daily launcher process identity mismatch'}}
if((Get-Content (Join-Path $taskHome 'build-source.sha256') -Raw).Trim() -cne (Get-DevSourceHash $taskRoot)){throw 'DEV source/JAR mismatch'}
& (Join-Path $PSScriptRoot 'QuyNhom.Fixture.ps1') # PLAN only, fixed DEV/SYN guard.
$fixture=Get-Content (Join-Path $taskHome 'hocbong-t035-fixture.json') -Raw|ConvertFrom-Json
if($fixture.Task -cne 'T03.5' -or $fixture.Database -cne 'ctsv_dev' -or $fixture.Marker -cne 'SYN-HB-T035-20261202'){throw 'Wrong owned SYN fund receipt'}
$origin='https://127.0.0.1:'+$config.FrontendPort;$media='application/vnd.ctsv.hocbong.groups-1+json';$actors=@{};$stages=[Collections.Generic.List[string]]::new()
function Assert-Run([bool]$Value,[string]$Message){if(-not $Value){throw $Message}}
function Invoke-Run($Actor,[string]$Path,[string]$Method='GET',[hashtable]$Headers=@{},$Body=$null){
 foreach($key in @('If-Match','Idempotency-Key')){[void]$Actor.Session.Headers.Remove($key)}
 $h=@{Authorization='Bearer '+$Actor.Token;Origin=$origin;'X-CSRF-Protection'='1';Accept=$media};foreach($key in $Headers.Keys){$h[$key]=$Headers[$key]}
 $requestArgs=@{Uri=$origin+$Path;Method=$Method;WebSession=$Actor.Session;Headers=$h;SkipHttpErrorCheck=$true;TimeoutSec=30}
 if($Method -ne 'GET'){$requestArgs.ContentType='application/json;charset=UTF-8';$requestArgs.Body=$Body|ConvertTo-Json -Depth 12 -Compress}
 $r=Invoke-WebRequest @requestArgs;return @{Status=[int]$r.StatusCode;Body=(ConvertFrom-DevResponse $r.Content);Headers=$r.Headers}
}
try{
 foreach($role in @('specialist','student')){
  $account=$config.Accounts.$role;$session=[Microsoft.PowerShell.Commands.WebRequestSession]::new();$password=Open-DevSecret $account.Password
  try{$body=@{username=$account.Username;password=$password}|ConvertTo-Json -Compress;$r=Invoke-WebRequest -Uri ($origin+'/api/xac-thuc/dang-nhap') -Method Post -WebSession $session -Headers @{Origin=$origin;'X-CSRF-Protection'='1'} -ContentType application/json -Body $body -SkipHttpErrorCheck -TimeoutSec 30}finally{$password=$null;$body=$null}
  Assert-Run ([int]$r.StatusCode -eq 200) ('Login failed '+$role);$actors[$role]=@{Session=$session;Token=(ConvertFrom-DevResponse $r.Content).accessToken};$r=$null
 }
 $cv=$actors.specialist;$stages.Add('two-real-roles')
 $lookup=Invoke-Run $cv ('/api/ctsv/hoc-bong/kkht/lenh-tao-dot/'+$fixture.GroupRequestId) 'GET' @{Accept='application/json'}
 Assert-Run ($lookup.Status -eq 200) 'Owned group round absent';$base='/api/ctsv/hoc-bong/kkht/dot-xet/'+$lookup.Body.roundId
 $before=Invoke-Run $cv ($base+'/quy');Assert-Run ($before.Status -eq 200 -and $before.Body.groups[0].fund.rootId -ceq $fixture.RootId) 'Owned fund missing'
 $context=Invoke-Run $cv ($base+'/ngu-canh-chay-xet');$c=$context.Body
 Assert-Run ($context.Status -eq 200 -and -not $c.canStart -and @($c.blockingReasons) -contains 'RUN_ENGINE_UNAVAILABLE' -and $null -ne $c.fundRevision) 'Partial engine was advertised as available or owned fund missing'
 Assert-Run ([string]$context.Headers.'Cache-Control'[0] -ceq 'no-store') 'Context cache policy mismatch';$stages.Add('metadata-engine-unavailable')
 $data=Invoke-Run $cv ($base+'/kiem-tra-du-lieu?page=0&size=20') 'GET' @{'If-Match'=[string]$c.roundEtag}
 Assert-Run ($data.Status -eq 200 -and $data.Body.canUseData -and $data.Body.studentCount -eq 2 -and $data.Body.notAssessedCount -eq 1 -and $data.Body.tuitionTotal -ceq $fixture.ExpectedTuition) 'Existing direct-source consumer changed'
 $stages.Add('existing-source-check-keeps-null-and-full-tuition')
 $list=Invoke-Run $cv ($base+'/lan-xet?page=0&size=20');Assert-Run ($list.Status -eq 200 -and $list.Body.totalElements -eq 0) 'Unexpected SYN run history';$stages.Add('empty-history-no-fake-run')
 $key='a0510000-1203-4200-8200-000000000001';$intent=@{requestId=$key;contextRevision=[string]$c.contextRevision;fundRevision=[string]$c.fundRevision}
 $missing=Invoke-Run $cv ($base+'/yeu-cau-chay-xet/'+$key);Assert-Run ($missing.Status -eq 404) 'Unexpected prior accepted intent';$stages.Add('actor-lookup-not-found')
 $submitted=Invoke-Run $cv ($base+'/lan-xet') 'POST' @{'If-Match'=[string]$c.roundEtag} $intent
 Assert-Run ($submitted.Status -eq 503 -and $submitted.Body.code -ceq 'RUN_ENGINE_UNAVAILABLE') 'Incomplete production pipeline accepted work';$stages.Add('submit-fails-closed')
 $noTag=Invoke-Run $cv ($base+'/lan-xet') 'POST' @{} $intent;Assert-Run ($noTag.Status -eq 428) 'Missing round tag accepted'
 $stale=Invoke-Run $cv ($base+'/lan-xet') 'POST' @{'If-Match'='"staleT051"'} $intent;Assert-Run ($stale.Status -eq 412) 'Stale round tag accepted';$stages.Add('missing-and-stale-preconditions')
 $bad=@{}+$intent;$bad.preparedBatchId='1';$invalid=Invoke-Run $cv ($base+'/lan-xet') 'POST' @{'If-Match'=[string]$c.roundEtag} $bad;Assert-Run ($invalid.Status -eq 400) 'Retired preparedBatchId accepted';$stages.Add('legacy-input-field-rejected')
 $notFound=Invoke-Run $cv ($base+'/lan-xet/9223372036854775807');Assert-Run ($notFound.Status -eq 404) 'Foreign/absent run disclosed';$stages.Add('exact-run-not-found')
 foreach($suffix in @('/ngu-canh-chay-xet','/lan-xet','/lan-xet/9223372036854775807',('/yeu-cau-chay-xet/'+$key))){$denied=Invoke-Run $actors.student ($base+$suffix);Assert-Run ($denied.Status -eq 403) 'Student read not denied'}
 $denied=Invoke-Run $actors.student ($base+'/lan-xet') 'POST' @{} @{bad='request'};Assert-Run ($denied.Status -eq 403) 'Validation preceded authorization';$stages.Add('student-denied-all-five-operations')
 $after=Invoke-Run $cv ($base+'/ngu-canh-chay-xet');$fees=Invoke-Run $cv ($base+'/quy');$history=Invoke-Run $cv ($base+'/lan-xet');$receipt=Invoke-Run $cv ($base+'/yeu-cau-chay-xet/'+$key)
 Assert-Run ($after.Status -eq 200 -and $after.Body.roundEtag -ceq $c.roundEtag -and $fees.Body.groups[0].fundEtag -ceq $before.Body.groups[0].fundEtag -and $history.Body.totalElements -eq 0 -and $receipt.Status -eq 404) 'Readback found unintended receipt/root/fund change';$stages.Add('readback-preserves-round-fund-and-no-receipt')
 $report=if($Task -eq 'T05.1'){'hocbong-t051-smoke.json'}else{'hocbong-t052-t061-smoke.json'}
 @{Task=$Task;Database='ctsv_dev';Origin=$origin;Source='daily HTTPS/Auth/Foundation/SQL REAL, backend only';Marker=$fixture.Marker;Stages=@($stages)}|ConvertTo-Json -Depth 5|Set-Content (Join-Path $taskHome $report)
 "$Task DEV HTTP stages PASS: $($stages.Count)"
}finally{
 foreach($actor in $actors.Values){if($actor.Token){try{[void](Invoke-Run $actor '/api/xac-thuc/dang-xuat' 'POST' @{} @{})}catch{};$actor.Token=$null}}
 $actors.Clear()
}
