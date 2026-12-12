#requires -Version 7.0
# T03.7 daily launcher API smoke; reuse owned sample, no scholarship/source writes.
# Historical contract only; never run this journey against the configured-group schema.
throw 'NCTDT07_RETIRED_TOOL: Use NhomCtdt.Smoke.ps1 / NhomCtdtUi.Smoke.ps1. No legacy receipts are remapped or reseeded.'
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot
$taskConfig=Read-DevConfig $taskHome
$taskState=Get-Content (Join-Path $taskHome 'processes.json') -Raw|ConvertFrom-Json
foreach($saved in @($taskState.Backend,$taskState.Frontend)){
 if(-not(Test-DevProcessIdentity $saved (Get-DevProcess $saved.Pid))){throw 'Expected owned daily launcher processes'}
}
if((Get-Content (Join-Path $taskHome 'build-source.sha256') -Raw).Trim() -ne (Get-DevSourceHash $taskRoot)){throw 'DEV source/JAR mismatch'}
& (Join-Path $PSScriptRoot 'KkhtV05.Fixture.ps1') # PLAN ONLY: verifies exact DEV DB/owner/marker, never applies seed.
$taskOrigin='https://127.0.0.1:'+$taskConfig.FrontendPort
$taskApi='/api/ctsv/hoc-bong'
$taskActors=@{}
$taskPassed=[Collections.Generic.List[string]]::new()
$taskFailure=$false
function Get-HbPreparationResponse($Actor,[string]$Path){
 $response=Invoke-WebRequest -Uri ($taskOrigin+$Path) -WebSession $Actor.Session -Headers @{Authorization='Bearer '+$Actor.Token} -SkipHttpErrorCheck
 # PowerShell may expose application/problem+json as bytes, while application/json is text.
 $content=if($response.Content -is [byte[]]){[Text.Encoding]::UTF8.GetString($response.Content)}else{[string]$response.Content}
 return @{Status=[int]$response.StatusCode;Headers=$response.Headers;Body=($content|ConvertFrom-Json)}
}
function Assert-HbPreparation([bool]$Condition,[string]$Description){if(-not $Condition){throw $Description}}
try{
 foreach($role in @('specialist','student')){
  $account=$taskConfig.Accounts.$role
  $session=[Microsoft.PowerShell.Commands.WebRequestSession]::new()
  $password=Open-DevSecret $account.Password
  try{
   $body=@{username=$account.Username;password=$password}|ConvertTo-Json -Compress
   $login=Invoke-WebRequest -Uri ($taskOrigin+'/api/xac-thuc/dang-nhap') -Method Post -WebSession $session -Headers @{Origin=$taskOrigin;'X-CSRF-Protection'='1'} -ContentType application/json -Body $body -SkipHttpErrorCheck
  }finally{$password=$null;$body=$null}
  Assert-HbPreparation ([int]$login.StatusCode -eq 200) ('Login failed for '+$role)
  $token=($login.Content|ConvertFrom-Json).accessToken
  Assert-HbPreparation (-not[string]::IsNullOrEmpty($token)) 'Missing access token'
  $taskActors[$role]=@{Session=$session;Token=$token};$login=$null;$token=$null
 }
 $taskPassed.Add('login-both-roles')
 $cv=$taskActors.specialist
 $terms=Get-HbPreparationResponse $cv ($taskApi+'/hoc-ky-nguon?q=8810&page=0&size=20')
 Assert-HbPreparation ($terms.Status -eq 200) 'Semester lookup failed'
 $owned=@($terms.Body.items|Where-Object{$_.code -eq '8810' -and $_.name -ceq 'SYN HB 0.5 · kỳ thực hành'})
 Assert-HbPreparation ($owned.Count -eq 1) 'Expected one existing owned SYN semester; do not create sample automatically'
 $rounds=Get-HbPreparationResponse $cv ($taskApi+'/kkht/dot-xet?sourceSemesterId='+$owned[0].sourceSemesterId+'&page=0&size=20')
 Assert-HbPreparation ($rounds.Status -eq 200) 'Round lookup failed'
 $drafts=@($rounds.Body.items|Where-Object{$_.status -eq 'draft' -and $_.number -eq 1})
 Assert-HbPreparation ($drafts.Count -eq 1) 'Expected one existing owned first draft'
 $id=[string]$drafts[0].id;$path=$taskApi+'/kkht/dot-xet/'+$id
 $round=Get-HbPreparationResponse $cv $path
 $scope=Get-HbPreparationResponse $cv ($path+'/pham-vi')
 $view=Get-HbPreparationResponse $cv ($path+'/ngu-canh-chuan-bi')
 Assert-HbPreparation ($round.Status -eq 200 -and $scope.Status -eq 200 -and $view.Status -eq 200) 'Context/detail/scope lookup failed'
 Assert-HbPreparation (@($scope.Body.scope.groups).Count -gt 0) 'Expected existing owned sample programmes'
 foreach($group in $scope.Body.scope.groups){Assert-HbPreparation ($group.programCode.StartsWith('SYN-HB-V05-20261130-') -and $group.nationalMajorCode -ceq 'SYN-HB-V05-20261130') 'Sample scope ownership marker mismatch'}
 Assert-HbPreparation (($round.Body|ConvertTo-Json -Depth 30 -Compress) -ceq ($view.Body.round|ConvertTo-Json -Depth 30 -Compress)) 'Round representation differs'
 Assert-HbPreparation (($scope.Body.scope|ConvertTo-Json -Depth 30 -Compress) -ceq ($view.Body.scope|ConvertTo-Json -Depth 30 -Compress)) 'Saved scope differs'
 Assert-HbPreparation ($view.Body.roundEtag -ceq [string]$round.Headers.ETag[0]) 'Round tag mismatch'
 Assert-HbPreparation ([string]$view.Headers.ETag[0] -cne $view.Body.roundEtag) 'Context tag must differ from round tag'
 Assert-HbPreparation ([string]$view.Headers.'Cache-Control'[0] -eq 'no-store') 'Context must not be cached'
 $taskPassed.Add('saved-context-readback')
 $again=Get-HbPreparationResponse $cv ($path+'/ngu-canh-chuan-bi')
 Assert-HbPreparation ($again.Status -eq 200 -and [string]$again.Headers.ETag[0] -ceq [string]$view.Headers.ETag[0] -and $again.Body.roundEtag -ceq $view.Body.roundEtag) 'Repeated context changed'
 $taskPassed.Add('repeat-keeps-tags')
 $denied=Get-HbPreparationResponse $taskActors.student ($path+'/ngu-canh-chuan-bi')
 $codeProperty=$denied.Body.PSObject.Properties['code']
 Assert-HbPreparation ($denied.Status -eq 403 -and $null -ne $codeProperty -and $codeProperty.Value -eq 'FORBIDDEN') 'Student must not read context; expected flat ProblemDetail.code'
 $taskPassed.Add('student-denied')
 $anonymous=Invoke-WebRequest -Uri ($taskOrigin+$path+'/ngu-canh-chuan-bi') -SkipHttpErrorCheck
 Assert-HbPreparation ([int]$anonymous.StatusCode -eq 401) 'Anonymous must not read context'
 $taskPassed.Add('anonymous-denied')
}catch{$taskFailure=$true;throw}
finally{
 foreach($role in @($taskActors.Keys)){
  try{
   $logout=Invoke-WebRequest -Uri ($taskOrigin+'/api/xac-thuc/dang-xuat') -Method Post -WebSession $taskActors[$role].Session -Headers @{Origin=$taskOrigin;'X-CSRF-Protection'='1'} -SkipHttpErrorCheck
   if([int]$logout.StatusCode -ne 204){$taskFailure=$true;Write-Warning ('Logout failed for '+$role)}
  }catch{$taskFailure=$true;Write-Warning ('Logout request failed for '+$role)}
  $taskActors[$role].Token=$null
 }
 $taskActors.Clear()
}
if($taskFailure){throw 'T03.7 DEV smoke did not complete, including logout'}
$taskPassed.Add('logout-both-roles')
[pscustomobject]@{At=[DateTime]::UtcNow.ToString('o');Origin=$taskOrigin;Database='ctsv_dev';RoundId=$id;Passed=@($taskPassed)}|
 ConvertTo-Json|Set-Content -LiteralPath (Join-Path $taskHome 'hocbong-t037-smoke.json')
Write-Output ('T03.7 DEV API smoke PASS: '+$taskPassed.Count+' stages, round '+$id+', HTTPS/JWT/SQL real; no scholarship/source writes.')
