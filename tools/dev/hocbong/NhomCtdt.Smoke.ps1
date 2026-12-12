#requires -Version 7.0
[CmdletBinding()]param()
# Daily launcher/Auth/Foundation/SQL REAL. Owned SYN9610 only, no source/CSV changes or saved workbook/token.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot;$config=Read-DevConfig $taskHome
$taskState=Get-Content (Join-Path $taskHome 'processes.json') -Raw|ConvertFrom-Json
foreach($process in @($taskState.Backend,$taskState.Frontend)){if(-not(Test-DevProcessIdentity $process (Get-DevProcess $process.Pid))){throw 'Daily launcher identity mismatch'}}
if((Get-Content (Join-Path $taskHome 'build-source.sha256') -Raw).Trim() -cne (Get-DevSourceHash $taskRoot)){throw 'DEV source/JAR mismatch'}
& (Join-Path $PSScriptRoot 'NhomCtdt.Fixture.ps1') # plan/guard only, never Apply
$fixture=Get-Content (Join-Path $taskHome 'hocbong-nctdt-fixture.json') -Raw|ConvertFrom-Json
if($fixture.Database -cne 'ctsv_dev' -or $fixture.Marker -cne 'SYN-HB-NCTDT-20261212'){throw 'Owned SYN marker mismatch'}
$origin='https://127.0.0.1:'+$config.FrontendPort;$media='application/vnd.ctsv.hocbong.configured-groups-1+json';$xlsx='application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
$actors=@{};$stages=[Collections.Generic.List[string]]::new()
function Assert-Export([bool]$Value,[string]$Message){if(-not $Value){throw $Message}}
function Invoke-Export($Actor,[string]$Path,[string]$Method='GET',[hashtable]$Headers=@{},$Body=$null,[switch]$Binary){
 foreach($key in @('If-Match','Idempotency-Key')){[void]$Actor.Session.Headers.Remove($key)}
 $h=@{Authorization='Bearer '+$Actor.Token;Origin=$origin;'X-CSRF-Protection'='1';Accept=$media};foreach($k in $Headers.Keys){$h[$k]=$Headers[$k]}
 $a=@{Uri=$origin+$Path;Method=$Method;WebSession=$Actor.Session;Headers=$h;SkipHttpErrorCheck=$true;TimeoutSec=30}
 if($Method -ne 'GET'){$a.ContentType='application/json;charset=UTF-8';$a.Body=$Body|ConvertTo-Json -Depth 12 -Compress}
 $r=Invoke-WebRequest @a
 if($Binary -and [int]$r.StatusCode -eq 200){$bytes=$r.RawContentStream.ToArray();return @{Status=[int]$r.StatusCode;Bytes=$bytes;Headers=$r.Headers}}
 return @{Status=[int]$r.StatusCode;Body=(ConvertFrom-DevResponse $r.Content);Headers=$r.Headers}
}
try{
 foreach($role in @('specialist','student')){
  $account=$config.Accounts.$role;$session=[Microsoft.PowerShell.Commands.WebRequestSession]::new();$password=Open-DevSecret $account.Password
  try{$body=@{username=$account.Username;password=$password}|ConvertTo-Json -Compress;$r=Invoke-WebRequest -Uri ($origin+'/api/xac-thuc/dang-nhap') -Method Post -WebSession $session -Headers @{Origin=$origin;'X-CSRF-Protection'='1'} -ContentType application/json -Body $body -SkipHttpErrorCheck -TimeoutSec 30}finally{$password=$null;$body=$null}
  Assert-Export ([int]$r.StatusCode -eq 200) ('Login failed '+$role);$actors[$role]=@{Session=$session;Token=(ConvertFrom-DevResponse $r.Content).accessToken};$r=$null
 }
 $cv=$actors.specialist;$stages.Add('two-real-roles')
 $groupIds=@()
 foreach($g in @(@{Name='Nhóm A SYN NCTDT';Key=$fixture.GroupARequestId;Members=@($fixture.ProgrammeIds[0],$fixture.ProgrammeIds[1]);Balance='30000000'},@{Name='Nhóm B SYN NCTDT';Key=$fixture.GroupBRequestId;Members=@($fixture.ProgrammeIds[2]);Balance='20000000'})){
  $receipt=Invoke-Export $cv ('/api/ctsv/hoc-bong/quan-ly/kkht/nhom-ctdt/lenh/'+$g.Key) 'GET' @{Accept='application/json'}
  if($receipt.Status -eq 404){$source=Invoke-Export $cv ('/api/ctsv/hoc-bong/quan-ly/kkht/nhom-ctdt/nguon?cohortId='+$fixture.CohortId+'&facultyId='+$fixture.FacultyId+'&nationalMajorId='+$fixture.NationalMajorId) 'GET' @{Accept='application/json'};Assert-Export ($source.Status -eq 200) 'Configured metadata unavailable';$cmd=@{name=$g.Name;cohortId=$fixture.CohortId;facultyId=$fixture.FacultyId;nationalMajorId=$fixture.NationalMajorId;programmeIds=$g.Members;semesterId=$fixture.SemesterId;openingBalance=$g.Balance;catalogRevision=$source.Body.catalogRevision};$made=Invoke-Export $cv '/api/ctsv/hoc-bong/quan-ly/kkht/nhom-ctdt' 'POST' @{Accept='application/json';'Idempotency-Key'=$g.Key} $cmd;Assert-Export ($made.Status -in @(200,201)) ('Configured group create failed '+$made.Status);$groupIds+=[string]$made.Body.id}
  else{Assert-Export ($receipt.Status -eq 200) 'Group receipt unavailable';$groupIds+=[string]$receipt.Body.groupId}
 }
 $source=Invoke-Export $cv ('/api/ctsv/hoc-bong/quan-ly/kkht/nhom-ctdt/nguon?cohortId='+$fixture.CohortId+'&facultyId='+$fixture.FacultyId+'&nationalMajorId='+$fixture.NationalMajorId) 'GET' @{Accept='application/json'}
 Assert-Export (@($source.Body.programmes).Count -eq 3 -and @($source.Body.programmes|Where-Object{$_.selectable -or -not $_.ownerGroupName}).Count -eq 0) 'Owned choices must remain visible and disabled'
 $stages.Add('configured-two-groups-and-owned-choices')
 $lookup=Invoke-Export $cv ('/api/ctsv/hoc-bong/quan-ly/kkht/lenh-tao-dot/'+$fixture.RoundRequestId) 'GET' @{Accept='application/json'}
 if($lookup.Status -eq 404){
  $catalog=Invoke-Export $cv ('/api/ctsv/hoc-bong/quan-ly/kkht/pham-vi-nguon?semesterId='+$fixture.SemesterId+'&cohortId='+$fixture.CohortId+'&facultyId='+$fixture.FacultyId+'&nationalMajorId='+$fixture.NationalMajorId)
  Assert-Export ($catalog.Status -eq 200 -and @($catalog.Body.items).Count -eq 2 -and @($catalog.Body.items|Where-Object{-not $_.selectable}).Count -eq 0) 'Owned group not selectable'
  $create=@{semesterId=$fixture.SemesterId;catalogRevision=$catalog.Body.catalogRevision;scope=@{mode='groups';groups=@(@{groupId=$groupIds[0];membershipRevision=1},@{groupId=$groupIds[1];membershipRevision=1})};ruleVersionId=$fixture.RuleVersionId;applyGraduationEligibility=$false;programTypeFilter='KHONG_LOC'}
  $round=Invoke-Export $cv '/api/ctsv/hoc-bong/quan-ly/kkht/dot-xet' 'POST' @{'Idempotency-Key'=$fixture.RoundRequestId} $create
  Assert-Export ($round.Status -in @(200,201)) 'Owned round creation failed; lookup receipt before any retry';$roundId=[string]$round.Body.id
 }else{Assert-Export ($lookup.Status -eq 200) 'Round receipt lookup failed';$roundId=[string]$lookup.Body.roundId}
 $base='/api/ctsv/hoc-bong/quan-ly/kkht/dot-xet/'+$roundId;$view=Invoke-Export $cv $base
 Assert-Export ($view.Status -eq 200 -and $view.Body.semester.id -ceq $fixture.SemesterId) 'Owned round scope mismatch'
 $funds=Invoke-Export $cv ($base+'/quy');Assert-Export ($funds.Status -eq 200 -and @($funds.Body.groups).Count -eq 2) 'Fund read failed'
 foreach($id in $groupIds){
  $fundPath=$base+'/quy/'+$fixture.CohortId+'/'+$id;$entry=@($funds.Body.groups|Where-Object{$_.group.groupId -ceq $id})[0]
  $expected=if($id -ceq $groupIds[0]){@('13000000','31040000')}else{@('5000000','20400000')}
  if($null -eq $entry.fund.current){$preview=Invoke-Export $cv ($fundPath+'/xem-truoc') 'POST' @{} @{roundEtag=[string]$funds.Body.roundEtag};Assert-Export ($preview.Status -eq 200 -and $preview.Body.totalTuition -ceq $expected[0] -and $preview.Body.budget -ceq $expected[1]) ('SYN financial input differs '+$preview.Status);$fund=Invoke-Export $cv $fundPath 'PUT' @{'If-Match'=[string]$preview.Body.fundEtag} @{roundEtag=[string]$funds.Body.roundEtag;previewRevision=[string]$preview.Body.previewRevision};Assert-Export ($fund.Status -eq 200) 'Fund confirm failed'}
  else{Assert-Export ($entry.fund.current.budget -ceq $expected[1]) 'Existing SYN fund changed; never overwrite'}
 }
 $stages.Add('owned-round-and-fund')
 $runKey='a0890001-1212-4000-8000-000000000001';$saved=Invoke-Export $cv ($base+'/yeu-cau-chay-xet/'+$runKey)
 if($saved.Status -eq 404){
  $context=Invoke-Export $cv ($base+'/ngu-canh-chay-xet');Assert-Export ($context.Status -eq 200 -and $context.Body.canStart) 'SYN run context not ready; never repair source silently'
  $intentPath=Join-Path $taskHome 'hocbong-nctdt-run-intent.json'
  if(Test-Path $intentPath){$intent=Get-Content $intentPath -Raw|ConvertFrom-Json;Assert-Export ($intent.Task -ceq 'NCTDT' -and $intent.Database -ceq 'ctsv_dev' -and $intent.Body.requestId -ceq $runKey) 'Unexpected run intent'}
  else{$intent=@{Task='NCTDT';Database='ctsv_dev';RoundEtag=[string]$context.Body.roundEtag;Body=@{requestId=$runKey;contextRevision=[string]$context.Body.contextRevision;fundRevision=[string]$context.Body.fundRevision}};$intent|ConvertTo-Json -Depth 6|Set-Content $intentPath}
  try{$saved=Invoke-Export $cv ($base+'/lan-xet') 'POST' @{'If-Match'=[string]$intent.RoundEtag} $intent.Body;Assert-Export ($saved.Status -in @(200,202)) 'SYN run not accepted'}catch{$saved=Invoke-Export $cv ($base+'/yeu-cau-chay-xet/'+$runKey);if($saved.Status -ne 200){throw}}
 }else{Assert-Export ($saved.Status -eq 200) 'Run receipt lookup failed'}
 $runPath=$base+'/lan-xet/'+$saved.Body.id;$deadline=[DateTimeOffset]::UtcNow.AddSeconds(45)
 do{$run=Invoke-Export $cv $runPath;Assert-Export ($run.Status -eq 200) 'Run read failed';if($run.Body.status -in @('failed','stale')){throw ('SYN run terminal '+$run.Body.status)};if($run.Body.status -eq 'succeeded'){break};Start-Sleep -Milliseconds 200}while([DateTimeOffset]::UtcNow -lt $deadline)
 Assert-Export ($run.Body.status -ceq 'succeeded' -and $run.Body.resultAvailable) 'SYN publication unavailable';$stages.Add('owned-full-publication')
 $rows=Invoke-Export $cv ($runPath+'/ket-qua?size=200');Assert-Export ($rows.Status -eq 200 -and $rows.Body.totalElements -eq 4 -and @($rows.Body.items|Where-Object{$_.studentNumber -notlike 'SYN-HB-NCTDT-20261212-*'}).Count -eq 0) 'Unexpected source membership; do not alter source'
 Assert-Export ($run.Body.context.pipelineVersion -ceq 'KKHT-GROUPS-FULL-2') 'NCTDT engine not pinned'
 $a=@($rows.Body.items|Where-Object{$_.studentNumber -ceq ($fixture.Marker+'-A')})[0]
 Assert-Export ($a.tuition -ceq '6000000' -and $a.automaticAmount -ceq '15000000') 'Paid/due scholarship basis mixed'
 $basis=Invoke-Export $cv ($runPath+'/ket-qua/'+$a.id)
 Assert-Export ($basis.Status -eq 200 -and $basis.Body.amountBasis.formula -ceq 'TUITION_DUE' -and $basis.Body.amountBasis.tuition -ceq '10000000') 'Wrong stored due basis'
 $stages.Add('distinct-paid-due-basis')
 $selectionKey='a0890002-1212-4000-8000-000000000001';$selection=Invoke-Export $cv ($runPath+'/lua-chon-xuat') 'POST' @{'If-Match'=('"'+$rows.Body.resultHash+'"')} @{requestId=$selectionKey;resultHash=[string]$rows.Body.resultHash;selection=@{mode='all'}}
 Assert-Export ($selection.Status -in @(200,201) -and $selection.Body.selectedCount -eq $fixture.ExpectedSelectedCount) 'Selection failed';Assert-Export ($selection.Body.totalAmount -ceq $fixture.ExpectedAmount) 'Selection amount must use due';$stages.Add('immutable-selection')
 $exportKey='a0890003-1212-4000-8000-000000000001';$exportBase=$runPath+'/ban-xuat';$command=@{requestId=$exportKey;selectionId=[string]$selection.Body.id;templateVersion='KKHT-PRE-COUNCIL-1'}
 $prior=Invoke-Export $cv ($exportBase+'/lenh/'+$exportKey)
 if($prior.Status -eq 404){try{$export=Invoke-Export $cv $exportBase 'POST' @{'If-Match'=('"'+$rows.Body.resultHash+'"')} $command;Assert-Export ($export.Status -in @(200,201)) 'Confirm failed'}catch{$export=Invoke-Export $cv ($exportBase+'/lenh/'+$exportKey);if($export.Status -ne 200){throw}}}else{Assert-Export ($prior.Status -eq 200) 'Export lookup failed';$export=$prior}
 Assert-Export ([string]$export.Body.selectionId -ceq [string]$selection.Body.id -and ((@($export.Body.PSObject.Properties.Name|Sort-Object) -join ',') -ceq 'allowedActions,createdAt,createdBy,id,runId,selectionId,templateVersion')) 'Reference whitelist mismatch';$stages.Add('confirm-reference-only')
 $replay=Invoke-Export $cv $exportBase 'POST' @{'If-Match'='"stale-but-well-formed"'} $command
 Assert-Export ($replay.Status -eq 200 -and [string]$replay.Body.id -ceq [string]$export.Body.id) 'Replay duplicated export';$stages.Add('replay-before-current-etag')
 $exact=Invoke-Export $cv ($exportBase+'/'+$export.Body.id);$lookup=Invoke-Export $cv ($exportBase+'/lenh/'+$exportKey);$history=Invoke-Export $cv ($exportBase+'?size=200')
 Assert-Export ($exact.Status -eq 200 -and $lookup.Status -eq 200 -and $history.Status -eq 200 -and @($history.Body.items|Where-Object{$_.id -ceq $export.Body.id}).Count -eq 1) 'History/lookup mismatch';$stages.Add('exact-history-and-request-lookup')
 $download=Invoke-Export $cv ($exportBase+'/'+$export.Body.id+'/noi-dung') 'GET' @{Accept=$xlsx} $null -Binary
 $cache=@(($download.Headers.'Cache-Control' -join ',') -split ','|ForEach-Object{$_.Trim().ToLowerInvariant()})
 Assert-Export ($download.Status -eq 200 -and 'no-store' -in $cache -and 'public' -notin $cache) ("Download failed status="+$download.Status+" cache="+($cache -join ','))
 $memory=[IO.MemoryStream]::new([byte[]]$download.Bytes,$false);$zip=[IO.Compression.ZipArchive]::new($memory,[IO.Compression.ZipArchiveMode]::Read,$false)
 try{$entry=$zip.GetEntry('xl/worksheets/sheet1.xml');Assert-Export ($null -ne $entry -and $null -ne $zip.GetEntry('xl/worksheets/sheet2.xml')) 'Two sheets required';$reader=[IO.StreamReader]::new($entry.Open());try{[xml]$sheet=$reader.ReadToEnd()}finally{$reader.Dispose()};Assert-Export ($sheet.SelectNodes('//*[local-name()="row"]').Count -eq [int]$selection.Body.selectedCount+1) 'Export membership count differs'}finally{$zip.Dispose();$memory.Dispose()}
 # Verify exact scholarship amounts and paid fund totals inside the generated workbook.
 $memory=[IO.MemoryStream]::new([byte[]]$download.Bytes,$false);$zip=[IO.Compression.ZipArchive]::new($memory,[IO.Compression.ZipArchiveMode]::Read,$false)
 try{$sheets=@();foreach($name in @('xl/worksheets/sheet1.xml','xl/worksheets/sheet2.xml')){$r=[IO.StreamReader]::new($zip.GetEntry($name).Open());try{$sheets+=([xml]$r.ReadToEnd())}finally{$r.Dispose()}};$amounts=@($sheets[0].SelectNodes('//*[local-name()="c" and starts-with(@r,"K") and @r!="K1"]/*[local-name()="v"]')|ForEach-Object{[decimal]::Parse($_.InnerText,[Globalization.NumberStyles]::Float,[Globalization.CultureInfo]::InvariantCulture)});$fundValues=@($sheets[1].SelectNodes('//*[local-name()="v"]')|ForEach-Object{[decimal]::Parse($_.InnerText,[Globalization.NumberStyles]::Float,[Globalization.CultureInfo]::InvariantCulture)});Assert-Export ($amounts.Count -eq 3 -and @($amounts|Where-Object{$_ -eq 15000000}).Count -eq 1 -and @($amounts|Where-Object{$_ -eq 12000000}).Count -eq 2 -and 13000000 -in $fundValues -and 27000000 -in $fundValues) 'Workbook owed/paid snapshots differ'}finally{$zip.Dispose();$memory.Dispose()}
 $stages.Add('xlsx-recreated-in-memory-storage-off')
 $again=Invoke-Export $cv ($exportBase+'/'+$export.Body.id+'/noi-dung') 'GET' @{Accept=$xlsx} $null -Binary;Assert-Export ($again.Status -eq 200) 'Repeat download failed'
 $denied=Invoke-Export $actors.student ($exportBase+'/'+$export.Body.id+'/noi-dung') 'GET' @{Accept=$xlsx};Assert-Export ($denied.Status -eq 403) 'Student must not download';$stages.Add('repeat-download-and-direct-student-denial')
 @{Task='NCTDT';Database='ctsv_dev';Origin=$origin;Mode='Auth/Foundation/SQL/HTTP REAL; storage OFF; no UI';Marker=$fixture.Marker;RoundId=$roundId;GroupIds=$groupIds;RunId=$saved.Body.id;SelectionId=$selection.Body.id;ExportId=$export.Body.id;SelectedCount=$selection.Body.selectedCount;Stages=@($stages)}|ConvertTo-Json -Depth 6|Set-Content (Join-Path $taskHome 'hocbong-nctdt-smoke.json')
 "NCTDT DEV HTTP stages PASS: $($stages.Count); selected=$($selection.Body.selectedCount); Excel only in memory"
}finally{
 foreach($actor in $actors.Values){if($actor.Token){try{[void](Invoke-Export $actor '/api/xac-thuc/dang-xuat' 'POST' @{} @{})}catch{};$actor.Token=$null}};$actors.Clear()
}
