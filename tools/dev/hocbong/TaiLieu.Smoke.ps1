#requires -Version 7.0
[CmdletBinding()]param([long]$RoundId=3,[long]$RunId=3)
# Daily launcher/Auth/Foundation/SQL REAL, existing SYN9610 only; no document/source/grant writes.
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
  $cmd.CommandText="SELECT COUNT(*) FROM dbo.kkht_lan_xet r JOIN dbo.kkht_dot_xet d ON d.id=r.dot_xet_id JOIN dbo.hoc_ky h ON h.id=d.hoc_ky_foundation_id WHERE r.id=@run AND d.id=@round AND h.ma=N'9610' AND r.trang_thai=N'succeeded' AND r.published_generation IS NOT NULL"
  [void]$cmd.Parameters.AddWithValue('@run',$RunId);[void]$cmd.Parameters.AddWithValue('@round',$RoundId)
  if([int]$cmd.ExecuteScalar() -ne 1){throw 'Existing completed SYN9610 context required; never create or substitute user data'}
 }finally{$cmd.Dispose()}
}finally{$taskConnection.Dispose()}
$origin='https://127.0.0.1:'+$config.FrontendPort;$media='application/vnd.ctsv.hocbong.documents-1+json'
$actors=@{};$stages=[Collections.Generic.List[string]]::new();$base='/api/ctsv/hoc-bong/quan-ly/kkht/dot-xet/'+$RoundId+'/lan-xet/'+$RunId+'/tai-lieu'
function Invoke-TaiLieu($Actor,[string]$Path,[string]$Method='GET',[string]$Accept=$media,[string]$Body=$null){
 $headers=@{Authorization='Bearer '+$Actor.Token;Origin=$origin;'X-CSRF-Protection'='1';Accept=$Accept}
 $args=@{Uri=$origin+$Path;Method=$Method;WebSession=$Actor.Session;Headers=$headers;SkipHttpErrorCheck=$true;TimeoutSec=30}
 if($Method -ne 'GET'){$args.ContentType='application/json';$args.Body=$Body}
 $response=Invoke-WebRequest @args
 return @{Status=[int]$response.StatusCode;Body=(ConvertFrom-DevResponse $response.Content)}
}
function Require-TaiLieu([bool]$Value,[string]$Message){if(-not $Value){throw $Message}}
try{
 foreach($role in @('specialist','student')){
  $account=$config.Accounts.$role;$session=[Microsoft.PowerShell.Commands.WebRequestSession]::new();$password=Open-DevSecret $account.Password
  try{$body=@{username=$account.Username;password=$password}|ConvertTo-Json -Compress;$r=Invoke-WebRequest -Uri ($origin+'/api/xac-thuc/dang-nhap') -Method Post -WebSession $session -Headers @{Origin=$origin;'X-CSRF-Protection'='1'} -ContentType application/json -Body $body -SkipHttpErrorCheck -TimeoutSec 30}finally{$password=$null;$body=$null}
  Require-TaiLieu ([int]$r.StatusCode -eq 200) ('Login failed '+$role);$actors[$role]=@{Session=$session;Token=(ConvertFrom-DevResponse $r.Content).accessToken};$r=$null;$stages.Add('login-'+$role)
 }
 $cv=$actors.specialist;$sv=$actors.student
 $list=Invoke-TaiLieu $cv ($base+'?page=0&size=1');Require-TaiLieu ($list.Status -eq 200 -and $list.Body.size -eq 1) 'CV metadata list failed';$stages.Add('real-entry-read-list')
 Require-TaiLieu ('document.create' -in $list.Body.allowedActions) 'Real effective decision permission missing';$stages.Add('real-decision-allowed-action')
 Require-TaiLieu ((Invoke-TaiLieu $cv ($base.Replace('/quan-ly/','/')+'?size=1')).Status -eq 200) 'Alias read failed';$stages.Add('alias-read')
 Require-TaiLieu ((Invoke-TaiLieu $sv ($base+'?page=invalid')).Status -eq 403) 'Student must be rejected before query parsing';$stages.Add('student-read-denied-before-parse')
 Require-TaiLieu ((Invoke-TaiLieu $sv $base 'POST' $media '{invalid').Status -eq 403) 'Student must be rejected before body parsing';$stages.Add('student-write-denied-before-parse')
 Require-TaiLieu ((Invoke-TaiLieu $cv ($base+'/9223372036854775807')).Status -eq 404) 'Unknown document must not be visible';$stages.Add('unknown-document-hidden')
 Require-TaiLieu ((Invoke-TaiLieu $cv $base 'GET' 'application/json').Status -eq 400) 'Unsupported metadata negotiation must fail';$stages.Add('strict-media')
 Require-TaiLieu ((Invoke-TaiLieu $cv $base 'POST' $media '{invalid').Status -eq 400) 'Authorized command must enforce strict JSON';$stages.Add('real-decision-validation')
 $record=@{Task='T08.1';Origin=$origin;Database='ctsv_dev';RoundId=$RoundId;RunId=$RunId;Stages=@($stages);Storage='UNCONFIGURED - upload/download REAL NOT VERIFIED';Utc=[DateTimeOffset]::UtcNow.ToString('o')}
 $record|ConvertTo-Json -Depth 5|Set-Content (Join-Path $taskRoot 'target/t08-1-dev-smoke.json')
 "T08.1 DEV smoke PASS: $($stages.Count) stages; Auth/Foundation/SQL REAL; no document/source/grant writes; Cloudinary REAL NOT VERIFIED."
}finally{foreach($actor in $actors.Values){$actor.Token=$null;$actor.Session=$null};$actors.Clear()}
