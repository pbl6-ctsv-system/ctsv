#requires -Version 7.0
[CmdletBinding()]param([switch]$Apply)
# T03.6: reuse the owned SYN9720 group/round; add only its source opening balance for a fresh UI confirmation.
# NCTDT07_RETIRED_TOOL: no config, source query, seed or write is allowed on the retired contract.
throw 'NCTDT07_RETIRED_TOOL: Use tools/dev/hocbong/NhomCtdt.Fixture.ps1 and NhomCtdt.Smoke.ps1 for configured groups. This historical fixture is not compatible with V93.'
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot;$config=Read-DevConfig $taskHome
if([IO.Path]::GetFullPath($config.Root) -cne $taskRoot){throw 'DEV checkout mismatch'}
$group=Get-Content (Join-Path $taskHome 'hocbong-group-fixture.json') -Raw|ConvertFrom-Json
if($group.marker -cne 'SYN-HB-GROUP-20261202' -or $group.database -cne 'ctsv_dev'){throw 'Non-owned SYN receipt'}
$port=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
$c=[Data.SqlClient.SqlConnection]::new("Server=tcp:localhost,$port;Initial Catalog=ctsv_dev;Integrated Security=SSPI;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
$tx=$null;$marker='SYN-HB-T036-20261202'
function Read-Ui([string]$Sql,[hashtable]$Values=@{}){$cmd=$c.CreateCommand();$cmd.Transaction=$script:tx;$cmd.CommandTimeout=30;$cmd.CommandText=$Sql;foreach($key in $Values.Keys){[void]$cmd.Parameters.AddWithValue('@'+$key,$Values[$key])};try{$r=$cmd.ExecuteReader();try{while($r.Read()){$row=@{};for($i=0;$i -lt $r.FieldCount;$i++){$row[$r.GetName($i)]=$r.GetValue($i)};Write-Output $row}}finally{$r.Close()}}finally{$cmd.Dispose()}}
try{
 $c.Open();$guard=@(Read-Ui "SELECT CASE WHEN DB_NAME()=N'ctsv_dev' AND CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND SUSER_SNAME(owner_sid)=ORIGINAL_LOGIN() AND compatibility_level=160 AND collation_name=N'Vietnamese_100_CI_AS_SC' AND (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner')=N'ctsv-local-dev-v1' THEN 1 ELSE 0 END AS ok FROM sys.databases WHERE database_id=DB_ID()")
 if($guard.Count -ne 1 -or $guard[0].ok -ne 1){throw 'Wrong DEV DB/owner/marker/options'}
 $owned=@(Read-Ui "SELECT h.id FROM dbo.hoc_ky h JOIN dbo.chuong_trinh_dao_tao p ON p.hoc_ky_bat_dau_id=h.id JOIN dbo.nganh_noi_bo n ON n.id=p.nganh_noi_bo_id CROSS JOIN dbo.khoa_hoc k WHERE p.id=@p AND p.ma=N'SYN-HB-GROUP-20261202-FUTURE' AND p.he_thong_nguon_id IS NULL AND n.id=@major AND n.ma=N'SYN-HB-GROUP-20261202-NB' AND k.id=@cohort AND k.ma=N'SYN-HB-GROUP-20261202-KHOA97' AND h.ma=N'9720' AND h.ten=N'SYN-HB-GROUP-20261202 future'" @{p=[long]$group.futureProgrammeId;major=[long]$group.internalMajorId;cohort=[long]$group.cohortId})
 if($owned.Count -ne 1){throw 'Owned SYN9720 catalogue absent'};$period=[long]$owned[0].id
 $keys=@{term=$period;cohort=[long]$group.cohortId;major=[long]$group.internalMajorId;marker=$marker}
 $rounds=@(Read-Ui "SELECT d.id FROM dbo.kkht_dot_xet d JOIN dbo.kkht_pham_vi_dot s ON s.id=d.pham_vi_hien_tai_id JOIN dbo.kkht_nhom_pham_vi n ON n.pham_vi_id=s.id WHERE d.hoc_ky_foundation_id=@term AND d.so_dot=1 AND d.trang_thai=N'draft' AND s.dinh_dang_pham_vi=5 AND n.khoa_hoc_id=@cohort AND n.nganh_noi_bo_id=@major" $keys)
 if($rounds.Count -ne 1){throw 'Expected existing owned SYN9720 group draft from HSI07; do not fabricate engine proof'}
 $facts=@(Read-Ui 'SELECT COUNT_BIG(*) AS n FROM dbo.du_lieu_hoc_vu_dong_bo WHERE hoc_ky_id=@term' $keys)
 if($facts[0].n -ne 0){throw 'SYN9720 is no longer the empty-group fixture; inspect before changing test data'}
 if(-not $Apply){'PLAN ONLY: one source balance for existing SYN9720 group; no source academic/tuition/CSV/account writes.';return}
 $script:tx=$c.BeginTransaction([Data.IsolationLevel]::Serializable)
 $rows=@(Read-Ui @'
 DECLARE @id bigint=(SELECT id FROM dbo.kkht_nhom_quy WITH(UPDLOCK,HOLDLOCK) WHERE hoc_ky_id=@term AND khoa_hoc_id=@cohort AND nganh_noi_bo_id=@major);
 IF @id IS NULL BEGIN
  INSERT dbo.kkht_nhom_quy(hoc_ky_id,khoa_hoc_id,nganh_noi_bo_id,so_du_ky_truoc,can_cu_so_du) VALUES(@term,@cohort,@major,CAST(1000.000000000001 AS decimal(37,12)),@marker);
  SET @id=SCOPE_IDENTITY();
 END;
 IF NOT EXISTS(SELECT 1 FROM dbo.kkht_nhom_quy WHERE id=@id AND so_du_ky_truoc=CAST(1000.000000000001 AS decimal(37,12)) AND can_cu_so_du=@marker)
  THROW 51999,'Owned source balance differs; no overwrite.',1;
 SELECT @id AS id;
'@ $keys)
 $tx.Commit()
 @{task='T03.6';marker=$marker;database='ctsv_dev';semesterId=[string]$period;roundId=[string]$rounds[0].id;rootId=[string]$rows[0].id;cohortId=$group.cohortId;internalMajorId=$group.internalMajorId;opening='1000.000000000001'}|ConvertTo-Json|Set-Content (Join-Path $taskHome 'hocbong-t036-fixture.json')
 'T03.6 source balance ready; existing SYN group/round, zero students, no source overwrite.'
}catch{if($tx){try{$tx.Rollback()}catch{}};throw}finally{if($tx){$tx.Dispose()};$c.Dispose()}
