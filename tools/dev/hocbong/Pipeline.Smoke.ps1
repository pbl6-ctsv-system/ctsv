#requires -Version 7.0
[CmdletBinding()]param()
# T06.2/T05.1.4 daily REAL backend smoke; writes only owned SYN9710 run/output/selection. No source/CSV writes.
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
 Assert-Run ($lookup.Status -eq 200 -and [string]$lookup.Body.roundId -ceq '6') 'Owned SYN9710 round absent';$base='/api/ctsv/hoc-bong/kkht/dot-xet/'+$lookup.Body.roundId
 $fundBefore=Invoke-Run $cv ($base+'/quy');Assert-Run ($fundBefore.Status -eq 200 -and $fundBefore.Body.groups[0].fund.rootId -ceq $fixture.RootId) 'Owned fund missing'
 $key='a0620514-1203-4200-8200-000000000001';$saved=Invoke-Run $cv ($base+'/yeu-cau-chay-xet/'+$key)
 $context=Invoke-Run $cv ($base+'/ngu-canh-chay-xet');Assert-Run ($context.Status -eq 200) 'Context unavailable'
 if($saved.Status -eq 404){
  Assert-Run ($context.Body.canStart -and @($context.Body.blockingReasons).Count -eq 0) 'Complete pipeline not available';$stages.Add('full-pipeline-capability')
  $data=Invoke-Run $cv ($base+'/kiem-tra-du-lieu?page=0&size=20') 'GET' @{'If-Match'=[string]$context.Body.roundEtag}
  Assert-Run ($data.Status -eq 200 -and $data.Body.canUseData -and $data.Body.studentCount -eq 2 -and $data.Body.notAssessedCount -eq 1 -and $data.Body.tuitionTotal -ceq $fixture.ExpectedTuition) 'SYN source changed; do not repair source for smoke'
  $intentPath=Join-Path $taskHome 'hocbong-t062-run-intent.json'
  if(Test-Path -LiteralPath $intentPath){$intent=Get-Content $intentPath -Raw|ConvertFrom-Json;Assert-Run ($intent.Task -ceq 'T06.2-T05.1.4' -and $intent.Database -ceq 'ctsv_dev' -and $intent.RoundId -ceq '6' -and $intent.Body.requestId -ceq $key) 'Unexpected persisted intent'}
  else{$intent=@{Task='T06.2-T05.1.4';Database='ctsv_dev';RoundId='6';RoundEtag=[string]$context.Body.roundEtag;Body=@{requestId=$key;contextRevision=[string]$context.Body.contextRevision;fundRevision=[string]$context.Body.fundRevision}};$intent|ConvertTo-Json -Depth 5|Set-Content $intentPath}
  try{$accepted=Invoke-Run $cv ($base+'/lan-xet') 'POST' @{'If-Match'=[string]$intent.RoundEtag} $intent.Body;Assert-Run ($accepted.Status -in @(200,202)) 'Run not committed'}catch{
   $recovery=Invoke-Run $cv ($base+'/yeu-cau-chay-xet/'+$key);if($recovery.Status -ne 200){throw};$accepted=$recovery
  }
  $ack=$accepted.Body;$stages.Add('durable-enqueue-and-lookup-before-retry')
 }else{Assert-Run ($saved.Status -eq 200) 'Receipt lookup failed';$ack=$saved.Body;$stages.Add('reused-committed-receipt')}
 $runPath=$base+'/lan-xet/'+$ack.id;$deadline=[DateTimeOffset]::UtcNow.AddSeconds(45)
 do{$run=Invoke-Run $cv $runPath;Assert-Run ($run.Status -eq 200) 'Run read failed';if($run.Body.status -in @('failed','stale')){throw ('Run terminal '+$run.Body.status+' / '+$run.Body.error.code)};if($run.Body.status -eq 'succeeded'){break};Start-Sleep -Milliseconds 200}while([DateTimeOffset]::UtcNow -lt $deadline)
 Assert-Run ($run.Body.status -ceq 'succeeded' -and $run.Body.resultAvailable -and $null -ne $run.Body.completedAt -and $run.Body.progress.processed -eq 2 -and $run.Body.phase -ceq 'finished') 'Full publication not visible';$stages.Add('worker-full-publish')
 $rows=Invoke-Run $cv ($runPath+'/ket-qua?size=200');Assert-Run ($rows.Status -eq 200 -and $rows.Body.totalElements -eq 2 -and @($rows.Body.items).Count -eq 2 -and $rows.Body.groups[0].studentCount -eq 2) 'Published membership changed'
 Assert-Run (@($rows.Body.items|Where-Object{$_.studentNumber -notlike 'SYN-*'}).Count -eq 0) 'Unexpected non-owned source student'
 $nullRows=@($rows.Body.items|Where-Object{$_.status -ceq 'KHONG_XET'});Assert-Run ($nullRows.Count -eq 1 -and $nullRows[0].reason -ceq 'Không xét: chưa có điểm trung bình học bổng' -and $null -eq $nullRows[0].automaticAmount) 'NULL exception lost'
 Assert-Run ($rows.Body.groups[0].eligibleCount -eq 0 -and $rows.Body.groups[0].totalTuition -ceq $fixture.ExpectedTuition -and $rows.Body.groups[0].group.programmes.Count -eq 2) 'Owned retake/full tuition/group snapshot changed';$stages.Add('published-null-retake-and-full-tuition')
 $detail=Invoke-Run $cv ($runPath+'/ket-qua/'+$rows.Body.items[0].id);Assert-Run ($detail.Status -eq 200 -and $detail.Body.resultHash -ceq $rows.Body.resultHash) 'Exact result detail missing';$stages.Add('historical-values-and-evidence')
 $choose=@{resultHash=[string]$rows.Body.resultHash;selection=@{mode='all'}};$preview=Invoke-Run $cv ($runPath+'/lua-chon-xuat/xem-truoc') 'POST' @{} $choose
 Assert-Run ($preview.Status -eq 200 -and $preview.Body.selectedCount -eq 0 -and $preview.Body.totalAmount -ceq '0') 'Preview invented eligible money';$stages.Add('read-only-selection-preview')
 $selectionKey='a0620514-1203-4200-8200-000000000002';$command=@{requestId=$selectionKey;resultHash=[string]$rows.Body.resultHash;selection=@{mode='all'}}
 $save=Invoke-Run $cv ($runPath+'/lua-chon-xuat') 'POST' @{'If-Match'=('"'+$rows.Body.resultHash+'"')} $command;Assert-Run ($save.Status -in @(200,201) -and $save.Body.selectedCount -eq 0) 'Selection not committed'
 $replay=Invoke-Run $cv ($runPath+'/lua-chon-xuat') 'POST' @{'If-Match'='"stale-but-well-formed"'} $command;Assert-Run ($replay.Status -eq 200 -and $replay.Body.id -ceq $save.Body.id) 'Selection replay duplicated version';$stages.Add('versioned-selection-and-replay')
 $exact=Invoke-Run $cv ($runPath+'/lua-chon-xuat/'+$save.Body.id);$history=Invoke-Run $cv ($runPath+'/lua-chon-xuat');Assert-Run ($exact.Status -eq 200 -and $exact.Body.id -ceq $save.Body.id -and $history.Status -eq 200 -and $history.Body.totalElements -eq 1) 'Exact selection/history changed';$stages.Add('exact-saved-selection-history')
 $newContext=Invoke-Run $cv ($base+'/ngu-canh-chay-xet');$again=@{requestId=$key;contextRevision=[string]$run.Body.context.contextRevision;fundRevision=[string]$run.Body.context.fundRevision}
 $runReplay=Invoke-Run $cv ($base+'/lan-xet') 'POST' @{'If-Match'=[string]$newContext.Body.roundEtag} $again;Assert-Run ($runReplay.Status -eq 200 -and $runReplay.Body.id -ceq $ack.id) 'Run replay created another run';$stages.Add('committed-run-replay')
 foreach($suffix in @('/ket-qua',('/ket-qua/'+$rows.Body.items[0].id),'/lua-chon-xuat',('/lua-chon-xuat/'+$save.Body.id))){$denied=Invoke-Run $actors.student ($runPath+$suffix);Assert-Run ($denied.Status -eq 403) 'Student read accepted'}
 foreach($suffix in @('/lua-chon-xuat','/lua-chon-xuat/xem-truoc')){$denied=Invoke-Run $actors.student ($runPath+$suffix) 'POST' @{} @{bad='request'};Assert-Run ($denied.Status -eq 403) 'Student write validation preceded role'};$stages.Add('student-denied-six-operations')
 $fundAfter=Invoke-Run $cv ($base+'/quy');$againRows=Invoke-Run $cv ($runPath+'/ket-qua');Assert-Run ($fundAfter.Body.groups[0].fundEtag -ceq $fundBefore.Body.groups[0].fundEtag -and $againRows.Body.resultHash -ceq $rows.Body.resultHash -and $againRows.Body.totalElements -eq 2) 'Result selection changed fund/auto output';$stages.Add('readback-retains-fund-and-auto-history')
 $schema=@(@{name='real-result-page';schema='ResultPage';valid=$true;data=$rows.Body},@{name='real-result-detail';schema='ResultDetail';valid=$true;data=$detail.Body},@{name='real-preview';schema='Preview';valid=$true;data=$preview.Body},@{name='real-selection';schema='SavedSelection';valid=$true;data=$save.Body},@{name='real-selection-history';schema='SelectionPage';valid=$true;data=$history.Body})
 $schema|ConvertTo-Json -Depth 30|Set-Content (Join-Path $taskRoot 'target/t062-http-schema-samples.json')
 @{Task='T06.2-T05.1.4';Database='ctsv_dev';Origin=$origin;Source='daily HTTPS/Auth/Foundation/SQL/worker REAL; no UI';Marker=$fixture.Marker;RunId=$ack.id;SelectionId=$save.Body.id;Stages=@($stages)}|ConvertTo-Json -Depth 5|Set-Content (Join-Path $taskHome 'hocbong-t062-smoke.json')
 "T06.2/T05.1.4 DEV HTTP stages PASS: $($stages.Count)"
}finally{
 foreach($actor in $actors.Values){if($actor.Token){try{[void](Invoke-Run $actor '/api/xac-thuc/dang-xuat' 'POST' @{} @{})}catch{};$actor.Token=$null}};$actors.Clear()
}
