# T08.6 daily read-only desktop smoke; no business/source/grant writes.
#requires -Version 7.0
[CmdletBinding()]param([long]$RoundId=3,[long]$RunId=8)
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot;$config=Read-DevConfig $taskHome
$state=Get-Content (Join-Path $taskHome 'processes.json') -Raw|ConvertFrom-Json
foreach($p in @($state.Backend,$state.Frontend)){if(-not(Test-DevProcessIdentity $p (Get-DevProcess $p.Pid))){throw 'Daily launcher identity mismatch'}}
if((Get-Content (Join-Path $taskHome 'build-source.sha256') -Raw).Trim() -cne (Get-DevSourceHash $taskRoot)){throw 'Source/JAR mismatch'}
$port=(Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
$c=[Data.SqlClient.SqlConnection]::new("Server=tcp:localhost,$port;Initial Catalog=ctsv_dev;Integrated Security=SSPI;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
try{$c.Open();$q=$c.CreateCommand();$q.CommandTimeout=15
 $q.CommandText="SELECT COUNT(*) FROM sys.databases WHERE database_id=DB_ID() AND DB_NAME()=N'ctsv_dev' AND CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND SUSER_SNAME(owner_sid)=ORIGINAL_LOGIN() AND (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner')=N'ctsv-local-dev-v1'"
 if([int]$q.ExecuteScalar() -ne 1){throw 'DEV owner/marker mismatch'}
 $q.CommandText='SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1';if([int]$q.ExecuteScalar() -ne 97){throw 'DEV V97 required'}
 $q.CommandText="SELECT COUNT(*) FROM dbo.kkht_dot_xet d JOIN dbo.kkht_lan_xet r ON r.dot_xet_id=d.id JOIN dbo.hoc_ky h ON h.id=d.hoc_ky_foundation_id WHERE d.id=@round AND r.id=@run AND h.ma=N'9610' AND d.phien_ban_dau_vao=r.input_revision AND d.pham_vi_hien_tai_id=r.pham_vi_id AND r.trang_thai=N'succeeded' AND NOT EXISTS(SELECT 1 FROM dbo.kkht_nhom_pham_vi s JOIN dbo.hb_nhom_ctdt_thanh_vien m ON m.nhom_ctdt_id=s.nhom_ctdt_id JOIN dbo.chuong_trinh_dao_tao ct ON ct.id=m.chuong_trinh_dao_tao_id WHERE s.pham_vi_id=d.pham_vi_hien_tai_id AND(ct.ma IS NULL OR ct.ma NOT LIKE N'SYN-HB-NCTDT-20261212-%')) AND NOT EXISTS(SELECT 1 FROM dbo.kkht_ket_qua_xet k JOIN dbo.sinh_vien sv ON sv.id=k.sinh_vien_id WHERE k.lan_xet_id=r.id AND(sv.mssv IS NULL OR sv.mssv NOT LIKE N'SYN-HB-NCTDT-20261212-%'))"
 [void]$q.Parameters.AddWithValue('@round',$RoundId);[void]$q.Parameters.AddWithValue('@run',$RunId)
 if([int]$q.ExecuteScalar() -ne 1){throw 'Only completed, current, owned all-SYN9610 output is allowed'}
}finally{$c.Dispose()}
$taskEnvironment=@('CTSV_HB_DEV_ACCOUNTS','CTSV_HB_COUNCIL_CONTEXT','CTSV_FRONTEND_ORIGIN','NODE_EXTRA_CA_CERTS','NODE_TLS_REJECT_UNAUTHORIZED','DEBUG','NODE_DEBUG','PWDEBUG');$taskPrevious=@{}
foreach($name in $taskEnvironment){$taskPrevious[$name]=[Environment]::GetEnvironmentVariable($name,'Process')}
$accounts=@{};try{
 $env:NODE_EXTRA_CA_CERTS=Join-Path $taskHome 'https-cert.pem';$env:NODE_TLS_REJECT_UNAUTHORIZED='1';$env:DEBUG=$null;$env:NODE_DEBUG=$null;$env:PWDEBUG=$null
 foreach($role in @('specialist','student')){$a=$config.Accounts.$role;$accounts[$role]=@{username=$a.Username;password=(Open-DevSecret $a.Password)}}
 $env:CTSV_HB_DEV_ACCOUNTS=$accounts|ConvertTo-Json -Compress
 $env:CTSV_HB_COUNCIL_CONTEXT=@{Database='ctsv_dev';Marker='SYN-HB-NCTDT-20261212';RoundId=[string]$RoundId;RunId=[string]$RunId}|ConvertTo-Json -Compress
 $env:CTSV_FRONTEND_ORIGIN='https://127.0.0.1:'+$config.FrontendPort
 Push-Location $taskRoot
 try{node frontend/e2e/hocbong-review-dev.mjs;if($LASTEXITCODE -ne 0){throw 'T08.6 DEV browser failed; see retained context/report'}}finally{Pop-Location}
}finally{foreach($role in $accounts.Keys){$accounts[$role].password=$null};$accounts.Clear();foreach($name in $taskEnvironment){[Environment]::SetEnvironmentVariable($name,$taskPrevious[$name],'Process')}}
