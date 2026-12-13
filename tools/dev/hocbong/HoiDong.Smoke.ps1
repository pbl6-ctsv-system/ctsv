#requires -Version 7.0
[CmdletBinding()]param([long]$RoundId=3,[long]$RunId=0,[switch]$PrepareSyntheticRun)
# Daily launcher/Auth/Foundation/SQL REAL, existing SYN9610 only; only SYN9610 run/fund/Council draft; no source/grant writes.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot;$config=Read-DevConfig $taskHome
$taskState=Get-Content (Join-Path $taskHome 'processes.json') -Raw|ConvertFrom-Json
foreach($process in @($taskState.Backend,$taskState.Frontend)){if(-not(Test-DevProcessIdentity $process (Get-DevProcess $process.Pid))){throw 'Daily launcher identity mismatch'}}
if((Get-Content (Join-Path $taskHome 'build-source.sha256') -Raw).Trim() -cne (Get-DevSourceHash $taskRoot)){throw 'DEV source/JAR mismatch'}
$taskPort=(Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
$taskConnection=[Data.SqlClient.SqlConnection]::new("Server=tcp:localhost,$taskPort;Initial Catalog=ctsv_dev;Integrated Security=SSPI;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
try{
 $taskConnection.Open();$cmd=$taskConnection.CreateCommand();$cmd.CommandTimeout=10
 try{
  $cmd.CommandText="SELECT COUNT(*) FROM sys.databases WHERE database_id=DB_ID() AND DB_NAME()=N'ctsv_dev' AND CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND SUSER_SNAME(owner_sid)=ORIGINAL_LOGIN() AND (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner')=N'ctsv-local-dev-v1'"
  if([int]$cmd.ExecuteScalar() -ne 1){throw 'DEV database/owner/marker mismatch'}
  [void]$cmd.Parameters.AddWithValue('@round',$RoundId)
  $cmd.CommandText="SELECT COUNT(*) FROM dbo.kkht_dot_xet d JOIN dbo.hoc_ky h ON h.id=d.hoc_ky_foundation_id WHERE d.id=@round AND h.ma=N'9610' AND d.trang_thai=N'draft' AND NOT EXISTS(SELECT 1 FROM dbo.kkht_nhom_pham_vi s JOIN dbo.hb_nhom_ctdt_thanh_vien m ON m.nhom_ctdt_id=s.nhom_ctdt_id JOIN dbo.chuong_trinh_dao_tao c ON c.id=m.chuong_trinh_dao_tao_id WHERE s.pham_vi_id=d.pham_vi_hien_tai_id AND (c.ma IS NULL OR c.ma NOT LIKE N'SYN-HB-NCTDT-20261212-%')) AND NOT EXISTS(SELECT 1 FROM dbo.kkht_nhom_pham_vi s JOIN dbo.hb_nhom_ctdt_thanh_vien m ON m.nhom_ctdt_id=s.nhom_ctdt_id JOIN dbo.du_lieu_hoc_vu_dong_bo v ON v.chuong_trinh_dao_tao_id=m.chuong_trinh_dao_tao_id AND v.hoc_ky_id=d.hoc_ky_foundation_id JOIN dbo.sinh_vien sv ON sv.id=v.sinh_vien_id WHERE s.pham_vi_id=d.pham_vi_hien_tai_id AND (sv.mssv IS NULL OR sv.mssv NOT LIKE N'SYN-HB-NCTDT-20261212-%'))"
  if([int]$cmd.ExecuteScalar() -ne 1){throw 'Only an owned all-SYN9610 scope may be used; never alter user data'}
  if($RunId -eq 0){$cmd.CommandText="SELECT TOP(1) id FROM dbo.kkht_lan_xet WHERE dot_xet_id=@round AND trang_thai=N'succeeded' AND published_generation IS NOT NULL ORDER BY lan_chay DESC";$RunId=[long]$cmd.ExecuteScalar()}
  $cmd.CommandText="SELECT COUNT(*) FROM dbo.kkht_lan_xet r JOIN dbo.kkht_dot_xet d ON d.id=r.dot_xet_id JOIN dbo.hoc_ky h ON h.id=d.hoc_ky_foundation_id WHERE r.id=@run AND d.id=@round AND h.ma=N'9610' AND r.trang_thai=N'succeeded' AND r.published_generation IS NOT NULL"
  [void]$cmd.Parameters.AddWithValue('@run',$RunId)
  if([int]$cmd.ExecuteScalar() -ne 1){throw 'Existing completed SYN9610 context required; never create or substitute user data'}
 }finally{$cmd.Dispose()}
}finally{$taskConnection.Dispose()}
$origin='https://127.0.0.1:'+$config.FrontendPort;$media='application/vnd.ctsv.hocbong.council-1+json'
$actors=@{};$stages=[Collections.Generic.List[string]]::new();$base='/api/ctsv/hoc-bong/quan-ly/kkht/dot-xet/'+$RoundId+'/lan-xet/'+$RunId+'/hoi-dong'
function Invoke-TaiLieu($Actor,[string]$Path,[string]$Method='GET',[string]$Accept=$media,[string]$Body=$null,[hashtable]$Extra=@{}){
 $headers=@{Authorization='Bearer '+$Actor.Token;Origin=$origin;'X-CSRF-Protection'='1';Accept=$Accept}
 foreach($k in $Extra.Keys){$headers[$k]=$Extra[$k]}
 $args=@{Uri=$origin+$Path;Method=$Method;WebSession=$Actor.Session;Headers=$headers;SkipHttpErrorCheck=$true;TimeoutSec=30}
 if($Method -ne 'GET'){$args.ContentType='application/json';$args.Body=$Body}
 $response=Invoke-WebRequest @args
 return @{Status=[int]$response.StatusCode;Body=(ConvertFrom-DevResponse $response.Content);Headers=$response.Headers}
}
function Require-TaiLieu([bool]$Value,[string]$Message){if(-not $Value){throw $Message}}
try{
 foreach($role in @('specialist','student')){
  $account=$config.Accounts.$role;$session=[Microsoft.PowerShell.Commands.WebRequestSession]::new();$password=Open-DevSecret $account.Password
  try{$body=@{username=$account.Username;password=$password}|ConvertTo-Json -Compress;$r=Invoke-WebRequest -Uri ($origin+'/api/xac-thuc/dang-nhap') -Method Post -WebSession $session -Headers @{Origin=$origin;'X-CSRF-Protection'='1'} -ContentType application/json -Body $body -SkipHttpErrorCheck -TimeoutSec 30}finally{$password=$null;$body=$null}
  Require-TaiLieu ([int]$r.StatusCode -eq 200) ('Login failed '+$role);$actors[$role]=@{Session=$session;Token=(ConvertFrom-DevResponse $r.Content).accessToken};$r=$null;$stages.Add('login-'+$role)
 }
 $cv=$actors.specialist;$sv=$actors.student


 $context=Invoke-TaiLieu $cv $base
 if($context.Status -eq 200 -and -not $context.Body.canSave -and $PrepareSyntheticRun){
  Require-TaiLieu ('PREPARED_DATA_CHANGED' -in $context.Body.blockingReasons) 'Do not repair an unexpected blocking state'
  $stages.Add('old-result-blocked-after-scope-change')
  $roundBase='/api/ctsv/hoc-bong/quan-ly/kkht/dot-xet/'+$RoundId;$groupsMedia='application/vnd.ctsv.hocbong.configured-groups-1+json'
  $funds=Invoke-TaiLieu $cv ($roundBase+'/quy') 'GET' $groupsMedia;Require-TaiLieu ($funds.Status -eq 200) 'SYN fund context unavailable'
  foreach($entry in @($funds.Body.groups)){
   $fundPath=$roundBase+'/quy/'+$entry.group.cohortId+'/'+$entry.group.groupId
   $cmd=@{roundEtag=[string]$funds.Body.roundEtag}|ConvertTo-Json -Compress
   $preview=Invoke-TaiLieu $cv ($fundPath+'/xem-truoc') 'POST' $groupsMedia $cmd;Require-TaiLieu ($preview.Status -eq 200) 'SYN fund preview failed'
   $cmd=@{roundEtag=[string]$funds.Body.roundEtag;previewRevision=[string]$preview.Body.previewRevision}|ConvertTo-Json -Compress
   $confirmed=Invoke-TaiLieu $cv $fundPath 'PUT' $groupsMedia $cmd @{'If-Match'=[string]$preview.Body.fundEtag};Require-TaiLieu ($confirmed.Status -eq 200) 'SYN fund confirm failed'
  }
  $input=Invoke-TaiLieu $cv ($roundBase+'/ngu-canh-chay-xet') 'GET' $groupsMedia;Require-TaiLieu ($input.Status -eq 200 -and $input.Body.canStart) 'SYN run is not ready; never repair source silently'
  $runKey=[guid]::NewGuid().ToString();$cmd=@{requestId=$runKey;contextRevision=[string]$input.Body.contextRevision;fundRevision=[string]$input.Body.fundRevision}|ConvertTo-Json -Compress
  try{$accepted=Invoke-TaiLieu $cv ($roundBase+'/lan-xet') 'POST' $groupsMedia $cmd @{'If-Match'=[string]$input.Body.roundEtag}}catch{$accepted=Invoke-TaiLieu $cv ($roundBase+'/yeu-cau-chay-xet/'+$runKey) 'GET' $groupsMedia}
  Require-TaiLieu ($accepted.Status -in @(200,202)) 'SYN run not accepted; inspect receipt before retry'
  $RunId=[long]$accepted.Body.id;$deadline=[DateTimeOffset]::UtcNow.AddSeconds(45)
  do{$run=Invoke-TaiLieu $cv ($roundBase+'/lan-xet/'+$RunId) 'GET' $groupsMedia;Require-TaiLieu ($run.Status -eq 200) 'SYN run read failed';if($run.Body.status -in @('failed','stale')){throw ('SYN run terminal '+$run.Body.status)};if($run.Body.status -eq 'succeeded'){break};Start-Sleep -Milliseconds 200}while([DateTimeOffset]::UtcNow -lt $deadline)
  Require-TaiLieu ($run.Body.status -eq 'succeeded') 'SYN run not completed in smoke window'
  $base=$roundBase+'/lan-xet/'+$RunId+'/hoi-dong';$context=Invoke-TaiLieu $cv $base;$stages.Add('new-syn-run-current-input')
 }
 Require-TaiLieu ($context.Status -eq 200 -and $context.Body.canSave) ('SYN context not writable: HTTP '+$context.Status+'; use -PrepareSyntheticRun only for confirmed all-SYN scope')
 $stages.Add('real-entry-context')
 Require-TaiLieu ('council.save' -in $context.Body.allowedActions) 'Real effective decision permission missing';$stages.Add('real-decision-allowed-action')
 $parent=if($context.Body.current){$context.Body.current.id}else{$null}
 $payload=@{resultHash=$context.Body.resultHash;baseRevisionId=$parent;selection=@{mode='all'};changes=@();confirmAdjustmentRemoval=$true}|ConvertTo-Json -Depth 5 -Compress
 $preview=Invoke-TaiLieu $cv ($base+'/xem-truoc') 'POST' $media $payload;Require-TaiLieu ($preview.Status -eq 200) 'Preview failed';$stages.Add('preview-real-funds')
 $key=[guid]::NewGuid().ToString();$saved=Invoke-TaiLieu $cv $base 'POST' $media $payload @{'If-Match'=$context.Body.councilEtag;'Idempotency-Key'=$key};Require-TaiLieu ($saved.Status -in @(200,201) -and $saved.Body.grantedCount -eq $preview.Body.grantedCount -and $saved.Body.totalAmount -ceq $preview.Body.totalAmount) 'Save/readback differs from preview';$stages.Add('save-syn-draft')
 $detail=Invoke-TaiLieu $cv ($base+'/phien/'+$saved.Body.id);Require-TaiLieu ($detail.Status -eq 200 -and $detail.Body.datasetHash -cmatch '^[a-f0-9]{64}$') 'Exact revision hash missing';$stages.Add('exact-revision')
 $page=Invoke-TaiLieu $cv ($base+'/phien/'+$saved.Body.id+'/ket-qua?size=1');Require-TaiLieu ($page.Status -eq 200 -and $page.Body.totalElements -eq $saved.Body.eligibleCount) 'Full eligible decision universe missing';$stages.Add('server-page')
 $receipt=Invoke-TaiLieu $cv ($base+'/lenh/'+$key);Require-TaiLieu ($receipt.Status -eq 200 -and $receipt.Body.revisionId -ceq $saved.Body.id) 'Receipt missing';$stages.Add('durable-receipt')
 $again=Invoke-TaiLieu $cv $base 'POST' $media $payload @{'If-Match'='"stale"';'Idempotency-Key'=$key};Require-TaiLieu ($again.Status -eq 200 -and $again.Body.id -ceq $saved.Body.id -and [string]$again.Headers['Idempotency-Replayed'] -eq 'true') 'Lost ACK replay failed';$stages.Add('same-key-replay')
 Require-TaiLieu ((Invoke-TaiLieu $cv ($base.Replace('/quan-ly/','/'))).Status -eq 200) 'Alias read failed';$stages.Add('alias-read')
 Require-TaiLieu ((Invoke-TaiLieu $sv ($base+'?page=invalid')).Status -eq 403) 'Student must be denied before parse';$stages.Add('student-read-denied')
 Require-TaiLieu ((Invoke-TaiLieu $sv $base 'POST' $media '{invalid').Status -eq 403) 'Student write must be denied';$stages.Add('student-write-denied')
 Require-TaiLieu ((Invoke-TaiLieu $cv ($base+'/phien/9223372036854775807')).Status -eq 404) 'Foreign revision visible';$stages.Add('unknown-revision-hidden')
 $record=@{Task='T08.2';Origin=$origin;Database='ctsv_dev';RoundId=$RoundId;RunId=$RunId;Stages=@($stages);Storage='UNCONFIGURED - upload/download REAL NOT VERIFIED';Utc=[DateTimeOffset]::UtcNow.ToString('o')}
 $record|ConvertTo-Json -Depth 5|Set-Content (Join-Path $taskRoot 'target/t08-2-dev-smoke.json')
 "T08.2 DEV smoke PASS: $($stages.Count) stages; Auth/Foundation/SQL REAL; only SYN9610 run/fund/Council draft; no source/grant writes; Cloudinary REAL NOT VERIFIED."
}finally{foreach($actor in $actors.Values){$actor.Token=$null;$actor.Session=$null};$actors.Clear()}
