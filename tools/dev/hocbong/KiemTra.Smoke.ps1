#requires -Version 7.0
[CmdletBinding()]param([long]$RoundId=3,[long]$RunId=8)
# Daily launcher/Auth/Foundation/SQL REAL. Read/invalid/denied requests only; no synthetic PDF metadata on DEV.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot;$config=Read-DevConfig $taskHome
$state=Get-Content (Join-Path $taskHome 'processes.json') -Raw|ConvertFrom-Json
foreach($p in @($state.Backend,$state.Frontend)){if(-not(Test-DevProcessIdentity $p (Get-DevProcess $p.Pid))){throw 'Daily launcher identity mismatch'}}
if((Get-Content (Join-Path $taskHome 'build-source.sha256') -Raw).Trim() -cne (Get-DevSourceHash $taskRoot)){throw 'Source/JAR mismatch'}
$port=(Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
$connection=[Data.SqlClient.SqlConnection]::new("Server=tcp:localhost,$port;Initial Catalog=ctsv_dev;Integrated Security=SSPI;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
try{
 $connection.Open();$q=$connection.CreateCommand();$q.CommandTimeout=15
 $q.CommandText="SELECT COUNT(*) FROM sys.databases WHERE database_id=DB_ID() AND DB_NAME()=N'ctsv_dev' AND CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND SUSER_SNAME(owner_sid)=ORIGINAL_LOGIN() AND (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner')=N'ctsv-local-dev-v1'"
 if([int]$q.ExecuteScalar() -ne 1){throw 'DEV database/owner/marker mismatch'}
 $q.CommandText='SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1';if([int]$q.ExecuteScalar() -ne 97){throw 'DEV V97 required'}
 $q.CommandText="SELECT COUNT(*) FROM dbo.kkht_dot_xet d JOIN dbo.kkht_lan_xet r ON r.dot_xet_id=d.id JOIN dbo.hoc_ky h ON h.id=d.hoc_ky_foundation_id WHERE d.id=@round AND r.id=@run AND h.ma=N'9610' AND d.trang_thai=N'draft' AND d.phien_ban_dau_vao=r.input_revision AND d.pham_vi_hien_tai_id=r.pham_vi_id AND r.trang_thai=N'succeeded' AND NOT EXISTS(SELECT 1 FROM dbo.kkht_ket_qua_xet k JOIN dbo.sinh_vien sv ON sv.id=k.sinh_vien_id WHERE k.lan_xet_id=r.id AND(sv.mssv IS NULL OR sv.mssv NOT LIKE N'SYN-HB-NCTDT-20261212-%'))"
 [void]$q.Parameters.AddWithValue('@round',$RoundId);[void]$q.Parameters.AddWithValue('@run',$RunId)
 if([int]$q.ExecuteScalar() -ne 1){throw 'Owned current SYN9610 context required; no seed or repair is performed'}
}finally{$connection.Dispose()}
$origin='https://127.0.0.1:'+$config.FrontendPort;$media='application/vnd.ctsv.hocbong.review-1+json'
$actors=@{};$stages=[Collections.Generic.List[string]]::new();$prefix='/api/ctsv/hoc-bong/quan-ly/kkht';$context=$prefix+'/dot-xet/'+$RoundId+'/lan-xet/'+$RunId+'/hoi-dong/kiem-tra'
function Invoke-Review($Actor,[string]$Path,[string]$Method='GET',[string]$Body=$null,[hashtable]$Extra=@{}){
 $headers=@{Authorization='Bearer '+$Actor.Token;Origin=$origin;'X-CSRF-Protection'='1';Accept=$media};foreach($k in $Extra.Keys){$headers[$k]=$Extra[$k]}
 $args=@{Uri=$origin+$Path;Method=$Method;WebSession=$Actor.Session;Headers=$headers;SkipHttpErrorCheck=$true;TimeoutSec=30}
 if($Method -ne 'GET'){$args.ContentType='application/json';$args.Body=$Body}
 $r=Invoke-WebRequest @args
 return @{Status=[int]$r.StatusCode;Body=(ConvertFrom-DevResponse $r.Content);Headers=$r.Headers}
}
function Require-Review([bool]$Value,[string]$Message){if(-not $Value){throw $Message}}
try{
 foreach($role in @('specialist','student')){
  $account=$config.Accounts.$role;$session=[Microsoft.PowerShell.Commands.WebRequestSession]::new();$password=Open-DevSecret $account.Password
  try{$body=@{username=$account.Username;password=$password}|ConvertTo-Json -Compress;$r=Invoke-WebRequest -Uri ($origin+'/api/xac-thuc/dang-nhap') -Method Post -WebSession $session -Headers @{Origin=$origin;'X-CSRF-Protection'='1'} -ContentType application/json -Body $body -SkipHttpErrorCheck -TimeoutSec 30}finally{$password=$null;$body=$null}
  Require-Review ([int]$r.StatusCode -eq 200) ('Login failed '+$role);$actors[$role]=@{Session=$session;Token=(ConvertFrom-DevResponse $r.Content).accessToken};$r=$null;$stages.Add('login-'+$role)
 }
 $cv=$actors.specialist;$sv=$actors.student
 $value=Invoke-Review $cv $context
 Require-Review ($value.Status -eq 200 -and $value.Body.roundId -eq [string]$RoundId -and $value.Body.runId -eq [string]$RunId -and $value.Body.canSubmit -eq $true -and $value.Body.revisionId -match '^[1-9][0-9]*$') 'Exact submission context failed'
 Require-Review ($value.Body.allowedActions -contains 'review.submit') 'Submission action missing';$stages.Add('exact-context-allowed-actions')
 $list=Invoke-Review $cv ($prefix+'/kiem-tra?page=0&size=20');Require-Review ($list.Status -eq 200 -and $list.Body.page -eq 0 -and $list.Body.size -eq 20) 'Review server paging failed';$stages.Add('review-list-server-page')
 $key=[guid]::NewGuid().ToString();$tag=[string]$value.Headers.ETag[0]
 $invalid=Invoke-Review $cv $context 'POST' '{"reviewerId":"1"}' @{ 'If-Match'=$tag;'Idempotency-Key'=$key }
 Require-Review ($invalid.Status -eq 400) 'Undeclared reviewer field was accepted'
 $missing=Invoke-Review $cv ($prefix+'/kiem-tra/lenh/'+$key);Require-Review ($missing.Status -eq 404) 'Rejected command created a receipt';$stages.Add('invalid-command-no-receipt')
 $denied=Invoke-Review $cv ($prefix+'/kiem-tra/BAD/xac-nhan') 'POST' '{bad';Require-Review ($denied.Status -eq 403) 'CV-only must not confirm';$stages.Add('cv-cannot-confirm-before-parse')
 foreach($path in @(($prefix+'/kiem-tra'),($prefix+'/dot-xet/BAD/lan-xet/BAD/hoi-dong/kiem-tra'))){$denied=Invoke-Review $sv $path;Require-Review ($denied.Status -eq 403) ('Student direct read expected403; actual='+$denied.Status+' path='+$path)};$stages.Add('student-direct-read-denied')
 $denied=Invoke-Review $sv ($prefix+'/kiem-tra/BAD/xac-nhan') 'POST' '{bad';Require-Review ($denied.Status -eq 403) 'Student command must be denied before parse';$stages.Add('student-command-denied-before-parse')
 $record=@{Task='T08.4-5';Database='ctsv_dev';Version=97;RoundId=[string]$RoundId;RunId=[string]$RunId;Origin=$origin;Stages=@($stages);Real='Auth/Foundation/HB/SQL';NotVerified='Cloudinary REAL and full PP workflow on DEV require configured storage and an authorized PP account; no fake PDF/grant was seeded';Utc=[DateTimeOffset]::UtcNow.ToString('o')}
 $record|ConvertTo-Json -Depth 8|Set-Content -LiteralPath (Join-Path $taskRoot 'target/t08-45-dev-smoke.json')
 "T08.4/5 DEV PASS $($stages.Count) stages; Auth/Foundation/HB/SQL REAL; no business/source/CSV/grant writes; Cloudinary REAL NOT VERIFIED"
}finally{
 foreach($a in $actors.Values){try{Invoke-WebRequest -Uri ($origin+'/api/xac-thuc/dang-xuat') -Method Post -WebSession $a.Session -Headers @{Origin=$origin;'X-CSRF-Protection'='1'} -SkipHttpErrorCheck -TimeoutSec 10|Out-Null}catch{};$a.Token=$null};$actors.Clear()
}
