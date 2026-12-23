#requires -Version 7.0
[CmdletBinding()]
param([ValidateSet('plan','status','apply')][string]$Action='plan',[ValidateSet('staff','student')][string[]]$ProfileTypes=@('staff','student'),[ValidateRange(1,8)][int]$Concurrency=4,[ValidateRange(0,25000)][int]$MaxNewAccounts=0)
# v1.0.0. Owner chose all eligible SIS staff/students, not a one-person DEV mapping.
$ErrorActionPreference='Stop'
. "$PSScriptRoot/Authz.Dev.Common.ps1"
$vaultDirectory=Join-Path $shcnHome 'shcn-sis-accounts-v1'
$resultDirectory=Join-Path $shcnOut 'sis-account-results'
$script:provisionCount=0
$script:loginAt=[DateTime]::UtcNow
$script:provisionMutex=$null
$script:mutexTaken=$false
function Write-PrivateJson([string]$Path,$Value){
 $temporary=$Path+'.writing'
 [IO.File]::WriteAllText($temporary,($Value|ConvertTo-Json -Depth 20),[Text.UTF8Encoding]::new($false))
 [IO.File]::Move($temporary,$Path,$true)
}
function Get-ProvisionToken {
 if(([DateTime]::UtcNow-$script:loginAt).TotalMinutes -gt 8){$script:shcnTokens.Remove('dev.admin');$script:loginAt=[DateTime]::UtcNow}
 Get-ShcnToken 'dev.admin'
}
function Invoke-ProvisionIntent([string]$IntentPath){
 $intent=Get-Content -LiteralPath $IntentPath -Raw|ConvertFrom-Json -AsHashtable
 if($intent.package -cne 'ctsv.shcn.sis-accounts' -or $intent.version -cne '1.0.0' -or [IO.Path]::GetFullPath($intent.root) -cne $shcnRoot -or $intent.sourceEpoch -cne '8d562d07-9e01-433e-819c-f811e843857b' -or $intent.tab -notin @('staff','student')){throw 'Foreign account-provisioning intent.'}
 $fileKey=[IO.Path]::GetFileNameWithoutExtension([IO.Path]::GetFileNameWithoutExtension($IntentPath))
 $resultPath=Join-Path $resultDirectory ($fileKey+'.result.json')
 if(Test-Path -LiteralPath $resultPath){
  $prior=Get-Content -LiteralPath $resultPath -Raw|ConvertFrom-Json -AsHashtable
  if($prior.package -cne 'ctsv.shcn.sis-accounts' -or $prior.intent -cne $fileKey){throw 'Foreign account-provisioning result.'}
  if($prior.state -ceq 'COMPLETE'){return}
 }
 $token=Get-ProvisionToken
 # A crash or timeout is reconciled against native per-profile receipts before replay.
 $check=Invoke-ShcnApi POST '/api/ctsv/nen-tang/quan-tri/nguoi-dung/hang-loat/doi-chieu' $token @{tab=$intent.tab;items=@($intent.items|ForEach-Object {@{requestId=$_.requestId;profileId=$_.profileId}})}
 Assert-ShcnResponse $check @(200) 'Reconcile account-provisioning intent'
 $recorded=@{}
 foreach($row in $check.Body.results){if($row.state -ceq 'RECORDED'){$recorded[[string]$row.profileId]=$row}}
 $pending=@($intent.items|Where-Object {-not $recorded.ContainsKey([string]$_.profileId)})
 $nativeToken=$token
 $nativeTab=[string]$intent.tab
 $nativeReason=[string]$intent.reason
 $outcomes=@($pending|ForEach-Object -ThrottleLimit $Concurrency -Parallel {
  $item=$_
  $status=0
  try{
   $secret=ConvertTo-SecureString ([string]$item.protectedPassword)
   $password=[Net.NetworkCredential]::new('local',$secret).Password
   try{
    # Native SHARED mode receives exactly ONE profile, so every account gets its own random password.
    $body=@{tab=$using:nativeTab;passwordMode='SHARED';sharedPassword=$password;reason=$using:nativeReason;items=@(@{requestId=[string]$item.requestId;profileId=[string]$item.profileId;etag=[string]$item.etag})}|ConvertTo-Json -Depth 12 -Compress
    $response=Invoke-WebRequest -Uri 'https://127.0.0.1:8443/api/ctsv/nen-tang/quan-tri/nguoi-dung/hang-loat' -Method POST -Headers @{Origin='https://127.0.0.1:5173';'X-CSRF-Protection'='1';Authorization=('Bearer '+$using:nativeToken)} -ContentType 'application/json' -Body ([Text.Encoding]::UTF8.GetBytes($body)) -SkipHttpErrorCheck -TimeoutSec 60
   }finally{$password=$null;$body=$null;$secret=$null}
   $status=[int]$response.StatusCode
   $text=if($response.Content -is [byte[]]){[Text.Encoding]::UTF8.GetString($response.Content)}else{[string]$response.Content}
   $data=$text|ConvertFrom-Json -AsHashtable
   if($status -eq 200 -and $data.results.Count -eq 1){
    $r=$data.results[0]
    @{profileId=[string]$item.profileId;requestId=[string]$item.requestId;httpStatus=$status;outcome=$r.outcome;code=$r['code'];accountId=$r['accountId'];replayed=$r['replayed']}
   }else{
    @{profileId=[string]$item.profileId;requestId=[string]$item.requestId;httpStatus=$status;outcome='UNKNOWN';code=$data['errorCode'];accountId=$null}
   }
  }catch{
   # Never persist exception text, HTTP headers, request body, tokens or passwords.
   @{profileId=[string]$item.profileId;requestId=[string]$item.requestId;httpStatus=$status;outcome='UNKNOWN';code='TRANSPORT_OR_PARSE_ERROR';accountId=$null}
  }
 })
 foreach($row in $recorded.Values){$outcomes+=@{profileId=[string]$row.profileId;requestId=[string]$row.requestId;httpStatus=200;outcome=$row.outcome;code=$row['code'];replayed=$true}}
 $complete=$outcomes.Count -eq $intent.items.Count -and @($outcomes|Where-Object {$_.outcome -cne 'CREATED'}).Count -eq 0
 $result=@{package='ctsv.shcn.sis-accounts';version='1.0.0';intent=$fileKey;tab=$intent.tab;state=$(if($complete){'COMPLETE'}else{'NEEDS_RECONCILIATION'});completedAtUtc=[DateTime]::UtcNow.ToString('o');results=$outcomes}
 Write-PrivateJson $resultPath $result
 if(-not $complete){throw "Provisioning $fileKey has incomplete outcomes; inspect the redacted result and reconcile before continuing. No blind retry or password reset."}
 $script:provisionCount+=$pending.Count
 Write-Output ("Provisioned {0}: {1} item(s), new this run={2}" -f $fileKey,$outcomes.Count,$script:provisionCount)
}
try{
 Open-ShcnTarget
 if($Action -eq 'apply'){
  $script:provisionMutex=[Threading.Mutex]::new($false,'Local\ctsv.shcn.sis-accounts.v1')
  $script:mutexTaken=$script:provisionMutex.WaitOne(0)
  if(-not $script:mutexTaken){throw 'An SIS-account provisioning run is already active.'}
  [void][IO.Directory]::CreateDirectory($vaultDirectory)
  [void][IO.Directory]::CreateDirectory($resultDirectory)
  $baselinePath=Join-Path $shcnOut 'accounts-before-provisioning.json'
  if(-not (Test-Path -LiteralPath $baselinePath)){
   $baseline=@(Read-ShcnRows "SELECT LOWER(CONVERT(varchar(36),ID)) account_id,TenDangNhap username,TrangThai active,CONVERT(varchar(64),HASHBYTES('SHA2_256',MatKhauHash),2) password_fingerprint FROM dbo.TaiKhoan ORDER BY ID")
   Write-PrivateJson $baselinePath @{package='ctsv.shcn.sis-accounts';recordedAtUtc=[DateTime]::UtcNow.ToString('o');accounts=$baseline}
  }
  foreach($pendingFile in @(Get-ChildItem -LiteralPath $vaultDirectory -Filter '*.intent.json'|Sort-Object Name)){
   if(($pendingFile.Name.Split('-')[0]) -notin $ProfileTypes){continue}
   Invoke-ProvisionIntent $pendingFile.FullName
   if($MaxNewAccounts -gt 0 -and $script:provisionCount -ge $MaxNewAccounts){return}
  }
 }
 $admin=Get-ShcnToken 'dev.admin'
 $summary=@()
 foreach($tab in $ProfileTypes){
  $r=Invoke-ShcnApi POST '/api/ctsv/nen-tang/quan-tri/nguoi-dung/hang-loat/xem-truoc' $admin @{tab=$tab;passwordMode='SHARED';selection=@{filters=@{}};format='compact'}
  Assert-ShcnResponse $r @(200) "Preview all SIS $tab profiles"
  Save-ShcnEvidence ('sis-preview-'+$tab) $r.Body
  $summary+=@{tab=$tab;total=$r.Body.total;counts=$r.Body.counts;eligible=@($r.Body.eligible).Count}
  if($Action -eq 'apply'){
   $table=if($tab -eq 'staff'){'can_bo'}else{'sinh_vien'}
   $column=if($tab -eq 'staff'){'ma_cb'}else{'mssv'}
   $fields=if($tab -eq 'staff'){',ma_chuc_vu_nguon title,don_vi_nguon_id unit_id'}else{''}
   $profiles=@(Read-ShcnRows ("SELECT id profile_id,$column code,ma_dinh_danh_ben_ngoai source_profile_id,nguoi_dung_id user_id$fields FROM dbo.$table WHERE he_thong_nguon_id=@p0 AND dang_hien_dien_nguon=1") @($shcnSourceId))
   $byId=@{}
   foreach($p in $profiles){$byId[[string]$p.profile_id]=$p}
   $eligible=@($r.Body.eligible|Sort-Object @{Expression={if($tab -eq 'staff' -and $byId[[string]$_.profileId].title -in @('CV1202','CV1204','CV1209')){0}else{1}}},@{Expression={[long]$_.profileId}})
   foreach($e in $eligible){if(-not $byId.ContainsKey([string]$e.profileId) -or $null -ne $byId[[string]$e.profileId].user_id){throw 'Native preview no longer matches an unbound profile in the reviewed SIS source.'}}
   $priorFiles=@(Get-ChildItem -LiteralPath $vaultDirectory -Filter ($tab+'-*.intent.json'))
   [int]$sequence=if($priorFiles.Count){1+[int]($priorFiles|ForEach-Object {[int]($_.BaseName.Split('-')[1].Split('.')[0])}|Measure-Object -Maximum).Maximum}else{1}
   for($offset=0;$offset -lt $eligible.Count;$offset+=20){
    if($MaxNewAccounts -gt 0 -and $script:provisionCount -ge $MaxNewAccounts){return}
    $limit=[Math]::Min(20,$eligible.Count-$offset)
    if($MaxNewAccounts -gt 0){$limit=[Math]::Min($limit,$MaxNewAccounts-$script:provisionCount)}
    $items=@()
    for($i=$offset;$i -lt $offset+$limit;$i++){
     $e=$eligible[$i];$p=$byId[[string]$e.profileId]
     $plain='Sis!a1'+[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(24))
     try{$encrypted=Protect-DevSecret $plain}finally{$plain=$null}
     $items+=@{profileId=[string]$e.profileId;sourceId=[string]$p.source_profile_id;username=[string]$p.code;etag=[string]$e.etag;requestId=[guid]::NewGuid().ToString();protectedPassword=$encrypted}
    }
    $intent=@{package='ctsv.shcn.sis-accounts';version='1.0.0';root=$shcnRoot;sourceCode='DEV-SIS-SYNC';sourceEpoch='8d562d07-9e01-433e-819c-f811e843857b';tab=$tab;createdAtUtc=[DateTime]::UtcNow.ToString('o');reason='Owner selected all eligible SIS staff/students for account provisioning and SHCN authorization; preserve existing accounts.';items=$items}
    $intentPath=Join-Path $vaultDirectory ('{0}-{1:D5}.intent.json' -f $tab,$sequence)
    if(Test-Path -LiteralPath $intentPath){throw 'Existing intent must never be overwritten.'}
    Write-PrivateJson $intentPath $intent
    Invoke-ProvisionIntent $intentPath
    $sequence++
   }
  }
 }
 Save-ShcnEvidence 'sis-provisioning-plan' $summary
 $summary|ConvertTo-Json -Depth 8
}finally{
 if($script:mutexTaken){$script:provisionMutex.ReleaseMutex()}
 if($script:provisionMutex){$script:provisionMutex.Dispose()}
 Close-ShcnTask
}
