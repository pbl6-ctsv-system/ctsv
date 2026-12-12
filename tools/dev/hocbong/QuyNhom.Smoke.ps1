#requires -Version 7.0
[CmdletBinding()]param()
# Backend-only real daily HTTPS/JWT/Foundation/SQL. Credentials/session stay in memory.
# Historical contract only; never run this journey against the configured-group schema.
throw 'NCTDT07_RETIRED_TOOL: Use NhomCtdt.Smoke.ps1 / NhomCtdtUi.Smoke.ps1. No legacy receipts are remapped or reseeded.'
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot;$config=Read-DevConfig $taskHome
$state=Get-Content (Join-Path $taskHome 'processes.json') -Raw|ConvertFrom-Json
foreach($p in @($state.Backend,$state.Frontend)){if(-not(Test-DevProcessIdentity $p (Get-DevProcess $p.Pid))){throw 'Daily DEV launcher process mismatch'}}
if((Get-Content (Join-Path $taskHome 'build-source.sha256') -Raw).Trim() -cne (Get-DevSourceHash $taskRoot)){throw 'DEV source/JAR mismatch'}
& (Join-Path $PSScriptRoot 'QuyNhom.Fixture.ps1')
$fixture=Get-Content (Join-Path $taskHome 'hocbong-t035-fixture.json') -Raw|ConvertFrom-Json
if($fixture.Task -cne 'T03.5' -or $fixture.Database -cne 'ctsv_dev' -or $fixture.Marker -cne 'SYN-HB-T035-20261202'){throw 'Wrong SYN fund receipt'}
$origin='https://127.0.0.1:'+$config.FrontendPort;$media='application/vnd.ctsv.hocbong.groups-1+json';$actors=@{};$stages=[Collections.Generic.List[string]]::new()
function Assert-Quy([bool]$Value,[string]$Message){if(-not $Value){throw $Message}}
function Invoke-Quy($Actor,[string]$Path,[string]$Method='GET',[hashtable]$Headers=@{},$Body=$null){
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
  Assert-Quy ([int]$r.StatusCode -eq 200) ('Login failed '+$role);$actors[$role]=@{Session=$session;Token=(ConvertFrom-DevResponse $r.Content).accessToken};$r=$null
 }
 $cv=$actors.specialist;$stages.Add('two-real-roles')
 $lookup=Invoke-Quy $cv ('/api/ctsv/hoc-bong/kkht/lenh-tao-dot/'+$fixture.GroupRequestId) 'GET' @{Accept='application/json'}
 Assert-Quy ($lookup.Status -eq 200) 'Owned group draft absent; run GroupScope smoke first'
 $base='/api/ctsv/hoc-bong/kkht/dot-xet/'+$lookup.Body.roundId+'/quy';$group=$base+'/'+$fixture.CohortId+'/'+$fixture.InternalMajorId
 $list=Invoke-Quy $cv $base;Assert-Quy ($list.Status -eq 200 -and @($list.Body.groups).Count -eq 1) 'Fund metadata list failed';$tag=[string]$list.Body.roundEtag
 Assert-Quy ($list.Body.groups[0].fund.rootId -ceq $fixture.RootId -and $list.Body.groups[0].fund.sourceOpeningBalance -ceq $fixture.OpeningBalance) 'Owner opening balance not read'
 $stages.Add('group-and-owner-source-balance')
 $p=Invoke-Quy $cv ($group+'/xem-truoc') 'POST' @{} @{roundEtag=$tag}
 Assert-Quy ($p.Status -eq 200 -and $p.Body.studentCount -eq 2 -and $p.Body.totalTuition -ceq $fixture.ExpectedTuition -and $p.Body.generatedFund -ceq $fixture.GeneratedFund -and $p.Body.budget -ceq $fixture.Budget) 'Exact full-group fund mismatch'
 $stages.Add('preview-exact-eight-percent-includes-null-average')
 $saved=Invoke-Quy $cv $group 'PUT' @{'If-Match'=[string]$p.Body.fundEtag} @{roundEtag=$tag;previewRevision=[string]$p.Body.previewRevision}
 Assert-Quy ($saved.Status -eq 200 -and $saved.Body.fund.current.budget -ceq $fixture.Budget) 'Fund confirmation failed; read current/history before retrying a write'
 Assert-Quy ([string]$saved.Headers.ETag[0] -ceq [string]$saved.Body.fundEtag) 'Fund header/body tag mismatch';$version=[string]$saved.Body.fund.current.id
 $stages.Add('conditional-confirmation-and-pointer')
 $p2=Invoke-Quy $cv ($group+'/xem-truoc') 'POST' @{} @{roundEtag=$tag}
 $noop=Invoke-Quy $cv $group 'PUT' @{'If-Match'=[string]$p2.Body.fundEtag} @{roundEtag=$tag;previewRevision=[string]$p2.Body.previewRevision}
 Assert-Quy ($noop.Status -eq 200 -and -not $noop.Body.changed -and $noop.Body.fundEtag -ceq $saved.Body.fundEtag -and $noop.Body.fund.current.id -ceq $version) 'No-op changed version/tag'
 $stages.Add('no-op-stable-version-and-tag')
 $history=Invoke-Quy $cv ($group+'/phien?page=0&size=20');$exact=Invoke-Quy $cv ($group+'/phien/'+$version)
 Assert-Quy ($history.Status -eq 200 -and $history.Body.totalElements -eq 1 -and $exact.Status -eq 200 -and $exact.Body.id -ceq $version -and $exact.Body.budget -ceq $fixture.Budget) 'Exact fund history unreadable'
 $stages.Add('history-and-exact-version')
 $missing=Invoke-Quy $cv $group 'PUT' @{} @{roundEtag=$tag;previewRevision=[string]$p2.Body.previewRevision};Assert-Quy ($missing.Status -eq 428) 'Missing fund tag accepted'
 $stale=Invoke-Quy $cv $group 'PUT' @{'If-Match'='"stale-t035"'} @{roundEtag=$tag;previewRevision=[string]$p2.Body.previewRevision};Assert-Quy ($stale.Status -eq 412) 'Stale fund tag accepted'
 $changed=Invoke-Quy $cv $group 'PUT' @{'If-Match'=[string]$p2.Body.fundEtag} @{roundEtag=$tag;previewRevision=('a'*43)};Assert-Quy ($changed.Status -eq 409 -and $changed.Body.code -ceq 'FUND_SOURCE_CHANGED') 'Changed financial quote accepted'
 $stages.Add('missing-stale-and-changed-preconditions')
 $bad=Invoke-Quy $cv ($group+'/xem-truoc') 'POST' @{} @{roundEtag=$tag;openingBalance='0'};Assert-Quy ($bad.Status -eq 400) 'Client supplied balance accepted'
 $stages.Add('client-money-rejected')
 foreach($suffix in @('',('/'+$fixture.CohortId+'/'+$fixture.InternalMajorId+'/phien'))){$denied=Invoke-Quy $actors.student ($base+$suffix);Assert-Quy ($denied.Status -eq 403) ('Expected student403 at '+$suffix+'; actual='+$denied.Status)}
 $denied=Invoke-Quy $actors.student $group 'PUT' @{} @{bad='request'};Assert-Quy ($denied.Status -eq 403) 'Validation preceded capability'
 $stages.Add('student-read-and-write-denied')
 $after=Invoke-Quy $cv $base;Assert-Quy ($after.Status -eq 200 -and $after.Body.roundEtag -ceq $tag -and $after.Body.groups[0].fundEtag -ceq $saved.Body.fundEtag -and $after.Body.groups[0].fund.current.id -ceq $version) 'Round/current fund changed unexpectedly'
 $stages.Add('round-unchanged-and-current-readback')
 @{Task='T03.5';Database='ctsv_dev';Origin=$origin;Source='daily launcher HTTPS/JWT/Auth/Foundation/SQL REAL; backend only';Marker=$fixture.Marker;RootId=$fixture.RootId;VersionId=$version;Stages=@($stages)}|ConvertTo-Json -Depth 5|Set-Content (Join-Path $taskHome 'hocbong-t035-smoke.json')
 "T03.5 DEV HTTP stages PASS: $($stages.Count)"
}finally{
 foreach($actor in $actors.Values){if($actor.Token){try{$logout=Invoke-WebRequest -Uri ($origin+'/api/xac-thuc/dang-xuat') -Method Post -WebSession $actor.Session -Headers @{Authorization='Bearer '+$actor.Token;Origin=$origin;'X-CSRF-Protection'='1'} -SkipHttpErrorCheck -TimeoutSec 30;Assert-Quy ([int]$logout.StatusCode -eq 204) 'Logout failed'}finally{$actor.Token=$null}}};$actors.Clear()
}
