#requires -Version 7.0
[CmdletBinding()]param([switch]$Apply)
# Opening balance is source data supplied outside the specialist workflow. Only this owned SYN group is seeded.
# NCTDT07_RETIRED_TOOL: no config, source query, seed or write is allowed on the retired contract.
throw 'NCTDT07_RETIRED_TOOL: Use tools/dev/hocbong/NhomCtdt.Fixture.ps1 and NhomCtdt.Smoke.ps1 for configured groups. This historical fixture is not compatible with V93.'
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot;$config=Read-DevConfig $taskHome
if([IO.Path]::GetFullPath($config.Root) -cne $taskRoot){throw 'DEV checkout mismatch'}
$group=Get-Content (Join-Path $taskHome 'hocbong-group-fixture.json') -Raw|ConvertFrom-Json
if($group.marker -cne 'SYN-HB-GROUP-20261202' -or $group.database -cne 'ctsv_dev'){throw 'Non-owned group receipt'}
$port=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
$connection=[Data.SqlClient.SqlConnection]::new("Server=tcp:localhost,$port;Initial Catalog=ctsv_dev;Integrated Security=SSPI;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
$tx=$null;$marker='SYN-HB-T035-20261202';$opening=[decimal]::Parse('1000000.123456789012',[Globalization.CultureInfo]::InvariantCulture)
try{
 $connection.Open();$cmd=$connection.CreateCommand();$cmd.CommandTimeout=30
 $cmd.CommandText="SELECT CASE WHEN DB_NAME()=N'ctsv_dev' AND CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND SUSER_SNAME(owner_sid)=ORIGINAL_LOGIN() AND compatibility_level=160 AND collation_name=N'Vietnamese_100_CI_AS_SC' AND (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner')=N'ctsv-local-dev-v1' THEN 1 ELSE 0 END FROM sys.databases WHERE database_id=DB_ID()"
 if([int]$cmd.ExecuteScalar() -ne 1){throw 'DEV instance/database/owner/marker/options mismatch'}
 $cmd.CommandText="SELECT COUNT(*) FROM dbo.hoc_ky h CROSS JOIN dbo.khoa_hoc k CROSS JOIN dbo.nganh_noi_bo n WHERE h.id=@term AND h.ma=N'9710' AND h.ten=N'SYN-HB-GROUP-20261202' AND k.id=@cohort AND k.ma=N'SYN-HB-GROUP-20261202-KHOA97' AND n.id=@major AND n.ma=N'SYN-HB-GROUP-20261202-NB'"
 [void]$cmd.Parameters.AddWithValue('@term',[long]$group.semesterId);[void]$cmd.Parameters.AddWithValue('@cohort',[long]$group.cohortId);[void]$cmd.Parameters.AddWithValue('@major',[long]$group.internalMajorId)
 if([int]$cmd.ExecuteScalar() -ne 1){throw 'Receipt does not identify the owned SYN catalogue'}
 if(-not $Apply){'PLAN ONLY: owner-source opening balance for SYN9710/cohort/internal major. No specialist input, source CSV/account writes, reset or cleanup.';return}
 $tx=$connection.BeginTransaction([Data.IsolationLevel]::Serializable);$cmd.Transaction=$tx
 [void]$cmd.Parameters.AddWithValue('@marker',$marker);$p=$cmd.Parameters.Add('@opening',[Data.SqlDbType]::Decimal);$p.Precision=37;$p.Scale=12;$p.Value=$opening
 $cmd.CommandText=@'
 DECLARE @id bigint=(SELECT id FROM dbo.kkht_nhom_quy WITH(UPDLOCK,HOLDLOCK) WHERE hoc_ky_id=@term AND khoa_hoc_id=@cohort AND nganh_noi_bo_id=@major);
 IF @id IS NULL BEGIN
  INSERT dbo.kkht_nhom_quy(hoc_ky_id,khoa_hoc_id,nganh_noi_bo_id,so_du_ky_truoc,can_cu_so_du) VALUES(@term,@cohort,@major,@opening,@marker);
  SET @id=SCOPE_IDENTITY();
 END;
 IF NOT EXISTS(SELECT 1 FROM dbo.kkht_nhom_quy WHERE id=@id AND so_du_ky_truoc=@opening AND can_cu_so_du=@marker)
  THROW 51999,'Owned SYN opening balance differs; never overwrite existing source data.',1;
 SELECT @id;
'@
 $id=[long]$cmd.ExecuteScalar();$again=[long]$cmd.ExecuteScalar();if($again -ne $id){throw 'Fixture is not idempotent'}
 $tx.Commit()
 @{Task='T03.5';Marker=$marker;Database='ctsv_dev';RootId=[string]$id;SemesterId=$group.semesterId;CohortId=$group.cohortId;InternalMajorId=$group.internalMajorId;GroupRequestId=$group.requestId;OpeningBalance='1000000.123456789012';ExpectedTuition='30000000.123456789';GeneratedFund='2400000.00987654312';Budget='3400000.133333332132'}|ConvertTo-Json|Set-Content (Join-Path $taskHome 'hocbong-t035-fixture.json')
 'T03.5 owner-source SYN opening balance ready; repeated seed same id, no overwrite.'
}catch{if($tx){try{$tx.Rollback()}catch{}};throw}finally{if($tx){$tx.Dispose()};$connection.Dispose()}
