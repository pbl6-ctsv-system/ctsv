#requires -Version 7.0
[CmdletBinding()]
param(
 [ValidateSet('plan','seed','status')][string]$Action='plan',
 [ValidatePattern('^[0-9]{4}-[0-9]{4}$')][string]$AcademicYear='2026-2027',
 [string]$ProjectRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
)
$ErrorActionPreference='Stop'
Set-StrictMode -Version Latest
$taskRoot=[IO.Path]::GetFullPath($ProjectRoot)
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskDevHome=Get-DevHome $taskRoot
$taskConfig=Read-DevConfig $taskDevHome
if($taskConfig.Root -cne $taskRoot){throw 'DEV checkout mismatch'}
$taskSettings=Get-Content -LiteralPath (Join-Path $taskDevHome 'shcn.settings.json') -Raw|ConvertFrom-Json -AsHashtable
$taskSource=$taskSettings['ctsv.shcn.phan-cong-khoa.source-code']
if($taskSource -cne 'DEV-SIS-SYNC'){throw 'Reviewed DEV-SIS-SYNC source required'}
$taskPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
if($taskPort -lt 1 -or $taskPort -gt 65535){throw 'Verified DEV2022 SQL port required'}
$taskPackage='ctsv.shcn.dev.consolidated-coverage';$taskVersion='1.0.0'
$taskMarker='shcn_dev_full_coverage_'+$AcademicYear.Replace('-','_')+'_v1'
$taskReason='SYNTHETIC DEV - Mô phỏng Khoa đã gửi đủ phân công để xem giao diện tổng hợp; không phải kết quả xử lý nghiệp vụ thật.'
$taskActor='DEV-SHCN-FULL-COVERAGE'
$taskDb=[Data.SqlClient.SqlConnection]::new("Server=127.0.0.1,$taskPort;Database=ctsv_dev;Integrated Security=true;Encrypt=true;TrustServerCertificate=true;Connect Timeout=5")
$script:taskTx=$null
function Rows([string]$sql,[object[]]$parameters=@()){
 $command=$taskDb.CreateCommand();$command.CommandText=$sql;$command.CommandTimeout=20
 if($script:taskTx){$command.Transaction=$script:taskTx}
 for($i=0;$i -lt $parameters.Count;$i++){[void]$command.Parameters.AddWithValue("@p$i",$(if($null -eq $parameters[$i]){[DBNull]::Value}else{$parameters[$i]}))}
 try{$reader=$command.ExecuteReader();try{while($reader.Read()){$row=[ordered]@{};for($i=0;$i -lt $reader.FieldCount;$i++){$row[$reader.GetName($i)]=if($reader.IsDBNull($i)){$null}else{$reader.GetValue($i)}};[pscustomobject]$row}}finally{$reader.Dispose()}}finally{$command.Dispose()}
}
function Ledger([string]$name){$rows=@(Rows 'SELECT CONVERT(nvarchar(4000),value) value FROM sys.extended_properties WHERE class=0 AND name=@p0' @($name));if($rows.Count){return ($rows[0].value|ConvertFrom-Json -AsHashtable)};return $null}
function Fingerprint($value){$json=ConvertTo-Json -InputObject $value -Depth 8 -Compress;[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($json)))}
function DraftFingerprint {
 $rows=@(Rows @'
SELECT r.id,r.ma_khoa,r.nam_hoc,r.phien_ban,r.ma_nguoi_lap,r.ly_do_dieu_chinh,CONVERT(varchar(18),r.phien_ban_ghi,1) version,
 d.id line_id,d.ma_lop,d.ma_giao_vien,d.ghi_chu
FROM shcn.shcn_danh_sach_phan_cong_khoa r
LEFT JOIN shcn.shcn_phan_cong_gvcn_khoa d ON d.ma_danh_sach_khoa=r.id
WHERE r.nam_hoc=@p0 AND r.trang_thai='NHAP' ORDER BY r.id,d.id
'@ @($AcademicYear));Fingerprint $rows
}
function Coverage([long]$sourceId){
 @(Rows @'
SELECT d.id faculty_id,d.ma,d.ten,COUNT_BIG(*) active_classes,k.id submitted_list,k.phien_ban,
 SUM(CASE WHEN p.id IS NOT NULL THEN 1 ELSE 0 END) covered
FROM dbo.don_vi d WITH(HOLDLOCK)
JOIN dbo.lop_sinh_hoat l WITH(HOLDLOCK) ON l.khoa_quan_ly_id=d.id AND l.he_thong_nguon_id=d.he_thong_nguon_id AND l.dang_hien_dien_nguon=1
LEFT JOIN shcn.shcn_danh_sach_phan_cong_khoa k WITH(HOLDLOCK) ON k.ma_khoa=d.ma AND k.nam_hoc=@p1 AND k.trang_thai='DA_GUI_CHUYEN_VIEN'
LEFT JOIN shcn.shcn_phan_cong_gvcn_khoa p WITH(HOLDLOCK) ON p.ma_danh_sach_khoa=k.id AND p.ma_lop=l.ma
WHERE d.he_thong_nguon_id=@p0 AND d.dang_hien_dien_nguon=1
GROUP BY d.id,d.ma,d.ten,k.id,k.phien_ban ORDER BY d.ma
'@ @($sourceId,$AcademicYear))
}
try{
 $taskDb.Open()
 $meta=@(Rows "SELECT DB_NAME() dbname,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance_name,CASE WHEN SUSER_SNAME(owner_sid)=SUSER_SNAME() THEN 1 ELSE 0 END owned,compatibility_level,collation_name FROM sys.databases WHERE database_id=DB_ID()")
 if($meta.Count -ne 1 -or $meta[0].dbname -cne 'ctsv_dev' -or $meta[0].instance_name -cne 'DEV2022' -or $meta[0].owned -ne 1 -or $meta[0].compatibility_level -ne 160 -or $meta[0].collation_name -cne 'Vietnamese_100_CI_AS_SC'){throw 'DEV target/owner/compatibility/collation mismatch'}
 $migrations=@(Rows "SELECT version FROM dbo.flyway_schema_history WHERE version IN ('68','70','71','84') AND success=1")
 if($migrations.Count -ne 4){throw 'Existing V68/V70/V71/V84 required; this tool never migrates'}
 $catalog=Ledger 'shcn_dev_catalog_v1';if(-not $catalog){throw 'Existing owned SHCN catalog ledger required'}
 $source=@(Rows 'SELECT id FROM dbo.he_thong_ngoai WHERE id=@p0 AND ma=@p1 AND dang_hoat_dong=1' @($catalog.Source,$taskSource))
 if($source.Count -ne 1){throw 'Owned source mismatch'};$sourceId=[long]$source[0].id
 if(@(Rows 'SELECT id FROM dbo.hoc_ky WHERE he_thong_nguon_id=@p0 AND nam_hoc_nguon=@p1 AND dang_hien_dien_nguon=1' @($sourceId,$AcademicYear)).Count -eq 0){throw 'Existing academic year in the reviewed source required'}
 $existing=Ledger $taskMarker
 if($existing -and ($existing.PackageId -cne $taskPackage -or $existing.Version -cne $taskVersion -or $existing.Year -cne $AcademicYear -or $existing.Source -ne $sourceId)){throw 'Fixture ledger mismatch; no adoption/replacement'}
 $created=[Collections.Generic.List[object]]::new();$linked=0
 if($Action -eq 'seed'){
  $script:taskTx=$taskDb.BeginTransaction([Data.IsolationLevel]::Serializable)
  try{
   [void](Rows @'
SET XACT_ABORT ON;SET ANSI_NULLS ON;SET QUOTED_IDENTIFIER ON;SET ANSI_PADDING ON;SET ANSI_WARNINGS ON;
SET ARITHABORT ON;SET CONCAT_NULL_YIELDS_NULL ON;SET NUMERIC_ROUNDABORT OFF;
SELECT id FROM shcn.shcn_danh_sach_phan_cong_tong_hop WITH(UPDLOCK,HOLDLOCK,INDEX(uq_shcn_pc_tong_hop_nhap)) WHERE nam_hoc=@p0 AND trang_thai='NHAP';
DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=@p1,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;
IF @r<0 THROW 51901,'SHCN DEV coverage fixture lock unavailable',1;
'@ @($AcademicYear,$taskPackage+':'+$AcademicYear))
   $draftBefore=DraftFingerprint
   $plan=@(Coverage $sourceId)
   foreach($faculty in $plan){
    if([long]$faculty.faculty_id -notin @([long]$catalog.FacultyA,[long]$catalog.FacultyB)){throw 'Active faculty outside the owned SHCN catalog; preserve it and review separately'}
    if($null -ne $faculty.submitted_list){if($faculty.covered -ne $faculty.active_classes){throw 'An existing submitted faculty version has missing classes; do not overwrite it'};continue}
    [void](Rows 'SELECT id FROM shcn.shcn_danh_sach_phan_cong_khoa WITH(UPDLOCK,HOLDLOCK) WHERE ma_khoa=@p0 AND nam_hoc=@p1' @($faculty.ma,$AcademicYear))
    if(@(Rows "SELECT id FROM shcn.shcn_danh_sach_phan_cong_khoa WHERE ma_khoa=@p0 AND nam_hoc=@p1 AND trang_thai='NHAP'" @($faculty.ma,$AcademicYear)).Count){throw 'Existing faculty draft must be preserved; no automatic editing or replacement'}
    $teacherId=if($faculty.faculty_id -eq $catalog.FacultyB){[long]$catalog.StaffOther}else{[long]$catalog.StaffGV}
    $teacherCode=if($faculty.faculty_id -eq $catalog.FacultyB){'DEV-SHCN-GV-B'}else{'DEV-SHCN-GV-001'}
    $staff=@(Rows @'
SELECT c.id,c.ma_cb FROM dbo.can_bo c WHERE c.id=@p0 AND c.ma_cb=@p1 AND c.he_thong_nguon_id=@p2
AND EXISTS(SELECT 1 FROM dbo.qua_trinh_cong_tac w WHERE w.can_bo_id=c.id AND w.don_vi_id=@p3 AND w.trang_thai_cong_tac=N'DEV_ACTIVE' AND (w.hieu_luc_tu IS NULL OR w.hieu_luc_tu<=CONVERT(date,SYSDATETIMEOFFSET())) AND (w.hieu_luc_den IS NULL OR w.hieu_luc_den>=CONVERT(date,SYSDATETIMEOFFSET())))
'@ @($teacherId,$teacherCode,$sourceId,$faculty.faculty_id))
    if($staff.Count -ne 1){throw 'Owned synthetic teacher/employment mapping missing'}
    $new=@(Rows @'
DECLARE @version int=(SELECT COALESCE(MAX(phien_ban),0)+1 FROM shcn.shcn_danh_sach_phan_cong_khoa WITH(UPDLOCK,HOLDLOCK) WHERE ma_khoa=@p0 AND nam_hoc=@p1);
DECLARE @now datetimeoffset(7)=SYSDATETIMEOFFSET();
INSERT shcn.shcn_danh_sach_phan_cong_khoa(ma_khoa,nam_hoc,phien_ban,trang_thai,hieu_luc_tu,ma_nguoi_lap,ly_do_dieu_chinh,ngay_tao,ngay_cap_nhat)
VALUES(@p0,@p1,@version,'NHAP',@now,@p2,@p3,@now,@now);
SELECT CAST(SCOPE_IDENTITY() AS bigint) id,@version version;
'@ @($faculty.ma,$AcademicYear,$taskActor,$taskReason))
    if($new.Count -ne 1){throw 'Unexpected synthetic faculty insert result'};$newId=[long]$new[0].id
    [void](Rows @'
INSERT shcn.shcn_phan_cong_gvcn_khoa(ma_danh_sach_khoa,ma_lop,ma_giao_vien,ghi_chu,ngay_tao,ngay_cap_nhat)
SELECT @p0,l.ma,@p1,@p2,SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET() FROM dbo.lop_sinh_hoat l
WHERE l.he_thong_nguon_id=@p3 AND l.khoa_quan_ly_id=@p4 AND l.dang_hien_dien_nguon=1;
DECLARE @now datetimeoffset(7)=SYSDATETIMEOFFSET();
UPDATE shcn.shcn_danh_sach_phan_cong_khoa SET trang_thai='DA_GUI_CHUYEN_VIEN',hieu_luc_tu=@now,ngay_gui_chuyen_vien=@now,ngay_cap_nhat=@now WHERE id=@p0 AND trang_thai='NHAP';
INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,hanh_dong,loai_doi_tuong,doi_tuong_id,ly_do,thoi_diem_tao)
VALUES(NEWID(),N'dev_seed',N'SHCN_DEV_FULL_COVERAGE_SEEDED',N'shcn_danh_sach_phan_cong_khoa',CONVERT(varchar(20),@p0),@p2,@now);
'@ @($newId,$teacherCode,$taskReason,$sourceId,$faculty.faculty_id))
    $created.Add([ordered]@{Id=$newId;Faculty=$faculty.ma;Version=[int]$new[0].version;Classes=[long]$faculty.active_classes})
   }
   # Add missing links only; do not replace user-selected sources, notes, semester or any faculty draft.
   $links=@(Rows @'
SELECT r.id aggregate_id,k.id faculty_list,k.ma_khoa
FROM shcn.shcn_danh_sach_phan_cong_tong_hop r
JOIN shcn.shcn_danh_sach_phan_cong_khoa k ON k.nam_hoc=r.nam_hoc AND k.trang_thai='DA_GUI_CHUYEN_VIEN'
JOIN dbo.don_vi d ON d.ma=k.ma_khoa AND d.he_thong_nguon_id=@p0 AND d.dang_hien_dien_nguon=1
WHERE r.nam_hoc=@p1 AND r.trang_thai='NHAP' AND EXISTS(SELECT 1 FROM dbo.lop_sinh_hoat l WHERE l.khoa_quan_ly_id=d.id AND l.he_thong_nguon_id=@p0 AND l.dang_hien_dien_nguon=1)
AND NOT EXISTS(SELECT 1 FROM shcn.shcn_tong_hop_nguon_khoa n WHERE n.ma_danh_sach_tong_hop=r.id AND n.ma_khoa=k.ma_khoa)
ORDER BY r.id,k.ma_khoa
'@ @($sourceId,$AcademicYear))
   foreach($link in $links){
    [void](Rows 'INSERT shcn.shcn_tong_hop_nguon_khoa(ma_danh_sach_tong_hop,ma_danh_sach_khoa,ma_khoa) VALUES(@p0,@p1,@p2)' @($link.aggregate_id,$link.faculty_list,$link.ma_khoa));$linked++
    [void](Rows "INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,hanh_dong,loai_doi_tuong,doi_tuong_id,ly_do,thoi_diem_tao) VALUES(NEWID(),N'dev_seed',N'SHCN_DEV_COVERAGE_SOURCE_LINKED',N'shcn_danh_sach_phan_cong_tong_hop',@p0,@p1,SYSDATETIMEOFFSET())" @([string]$link.aggregate_id,$taskReason))
   }
   if((DraftFingerprint) -cne $draftBefore){throw 'An existing faculty draft changed; rollback fixture'}
   $after=@(Coverage $sourceId);if(-not $after.Count -or @($after|Where-Object{$_.covered -ne $_.active_classes -or $null -eq $_.submitted_list}).Count){throw 'Full faculty/class coverage not reached; rollback fixture'}
   if(-not $existing){$data=[ordered]@{PackageId=$taskPackage;Version=$taskVersion;Year=$AcademicYear;Source=$sourceId;Created=@($created.ToArray());CreatedAtUtc=[datetime]::UtcNow.ToString('o')};$encoded=$data|ConvertTo-Json -Depth 6 -Compress;if($encoded.Length -gt 3500){throw 'Fixture ledger too large'};[void](Rows 'EXEC sys.sp_addextendedproperty @name=@p0,@value=@p1' @($taskMarker,$encoded))}
   $script:taskTx.Commit()
  }catch{$script:taskTx.Rollback();throw}finally{$script:taskTx.Dispose();$script:taskTx=$null}
 }
 $coverage=@(Coverage $sourceId)
 $total=@(Rows 'SELECT COUNT_BIG(*) total FROM dbo.lop_sinh_hoat WHERE he_thong_nguon_id=@p0 AND dang_hien_dien_nguon=1' @($sourceId))[0].total
 $managed=($coverage|Measure-Object -Property active_classes -Sum).Sum
 $semesters=@(Rows @'
SELECT r.id aggregate_id,r.ma_hoc_ky,h.ten semester_name,h.nam_hoc_nguon academic_year
FROM shcn.shcn_danh_sach_phan_cong_tong_hop r
LEFT JOIN dbo.hoc_ky h ON h.ma=r.ma_hoc_ky AND h.he_thong_nguon_id=@p0 AND h.dang_hien_dien_nguon=1
WHERE r.nam_hoc=@p1 ORDER BY r.id
'@ @($sourceId,$AcademicYear))
 [ordered]@{Package=$taskPackage;Version=$taskVersion;Action=$Action;Database='ctsv_dev';Instance='DEV2022';Source=$taskSource;AcademicYear=$AcademicYear;Synthetic=$true;Created=@($created.ToArray());AddedAggregateLinks=$linked;FacultyCount=$coverage.Count;SubmittedFacultyCount=@($coverage|Where-Object{$null -ne $_.submitted_list}).Count;ActiveClasses=$total;ClassesWithManagingFaculty=$managed;ClassesWithoutManagingFaculty=([long]$total-[long]$managed);CoveredClasses=($coverage|Measure-Object -Property covered -Sum).Sum;Faculties=$coverage;AggregateSemesters=$semesters;ExistingFacultyDraftsPreserved=$true;UnmanagedClassesPreserved=$true;SchemaChanges=$false;Migrations=$false}|ConvertTo-Json -Depth 6
}finally{$taskDb.Dispose()}
