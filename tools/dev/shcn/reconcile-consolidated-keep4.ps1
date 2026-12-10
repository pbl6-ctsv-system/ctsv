#requires -Version 7.0
[CmdletBinding()]
param([ValidateSet('plan','apply','status')][string]$Action='plan')
# Owner decision 09/12/2026: retain ID 4; return synthetic duplicates 2/5 with provenance.
# No schema changes, migration/history writes, deletes, role grants or CA calls.
$ErrorActionPreference='Stop'
Set-StrictMode -Version Latest
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot
$taskConfig=Read-DevConfig $taskHome
if($taskConfig.Root -cne $taskRoot){throw 'DEV checkout mismatch'}
$taskIssuer='https://127.0.0.1:'+$taskConfig.BackendPort
$taskPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
if($taskPort -lt 1 -or $taskPort -gt 65535){throw 'Invalid verified DEV SQL port'}
$taskConnection=[Data.SqlClient.SqlConnection]::new("Server=127.0.0.1,$taskPort;Database=ctsv_dev;Integrated Security=true;Encrypt=true;TrustServerCertificate=true;Connect Timeout=5")
$taskTx=$null
$taskOperation=[guid]'350263a7-2df6-4d27-bcc1-d9e3856e2247'
$taskReason='DEV maintenance theo quyết định owner 09/12/2026: giữ bản tổng hợp ID 4 chờ BGH ký; trả lại bản thử nghiệm trùng ID 2 và ID 5 để giải quyết điều kiện V77. Không xóa lịch sử hoặc sửa nội dung PDF/nguồn Khoa.'
$taskEvidence=Join-Path $taskRoot 'target/shcn-v77-keep4'

function Rows([string]$sql,[object[]]$values=@(),[int]$timeout=20){
 $command=$taskConnection.CreateCommand();$command.CommandText=$sql;$command.CommandTimeout=$timeout
 if($null -ne $taskTx){$command.Transaction=$taskTx}
 for($i=0;$i -lt $values.Count;$i++){[void]$command.Parameters.AddWithValue("@p$i",$values[$i])}
 try{$reader=$command.ExecuteReader();try{while($reader.Read()){$row=[ordered]@{};for($i=0;$i -lt $reader.FieldCount;$i++){$name=$reader.GetName($i);if([string]::IsNullOrEmpty($name)){$name="column$i"};$row[$name]=if($reader.IsDBNull($i)){$null}else{$value=$reader.GetValue($i);if($value -is [byte[]]){[Convert]::ToHexString($value)}else{$value}}};[pscustomobject]$row}}finally{$reader.Dispose()}}finally{$command.Dispose()}
}
function Scalar([string]$sql,[object[]]$values=@(),[int]$timeout=20){$result=@(Rows $sql $values $timeout);if($result.Count -ne 1){throw 'Expected one scalar row'};($result[0].PSObject.Properties|Select-Object -First 1).Value}
function Assert-Target {
 $meta=@(Rows "SELECT DB_NAME() dbname,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance_name,CASE WHEN SUSER_SNAME(owner_sid)=SUSER_SNAME() THEN 1 ELSE 0 END owned,compatibility_level,collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner') marker FROM sys.databases WHERE database_id=DB_ID()")
 if($meta.Count -ne 1 -or $meta[0].dbname -cne 'ctsv_dev' -or $meta[0].instance_name -cne 'DEV2022' -or $meta[0].owned -ne 1 -or $meta[0].compatibility_level -ne 160 -or $meta[0].collation_name -cne 'Vietnamese_100_CI_AS_SC' -or $meta[0].marker -cne 'ctsv-local-dev-v1'){throw 'Exact DEV target/owner guard failed'}
 if([int](Scalar "SELECT COUNT(*) FROM sys.extended_properties WHERE class=0 AND name=N'shcn_dev_seed_package_v1'") -ne 1){throw 'Owned synthetic SHCN DEV package required'}
 if([int](Scalar "SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE success=0") -ne 0){throw 'Failed migration history requires separate inspection; no repair'}
 if([int](Scalar "SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE version='76' AND script=N'V76__hoc_bong_exact_selection_reference.sql' AND success=1") -ne 1){throw 'Expected applied V76 baseline'}
}
function Snapshot {
 [ordered]@{
  Roots=[string](Scalar "SELECT (SELECT *,CONVERT(varchar(16),CONVERT(binary(8),phien_ban_ghi),2) token_hex FROM shcn.shcn_danh_sach_phan_cong_tong_hop WHERE id IN (2,4,5) ORDER BY id FOR JSON PATH) value")
  Keep=[string](Scalar "SELECT (SELECT * FROM shcn.shcn_danh_sach_phan_cong_tong_hop WHERE id=4 FOR JSON PATH,WITHOUT_ARRAY_WRAPPER) value")
  Sources=[string](Scalar "SELECT (SELECT * FROM shcn.shcn_tong_hop_nguon_khoa WHERE ma_danh_sach_tong_hop IN (2,4,5) ORDER BY id FOR JSON PATH) value")
  History=[string](Scalar "SELECT (SELECT * FROM dbo.flyway_schema_history ORDER BY installed_rank FOR JSON PATH) value")
  Signing=[string](Scalar @'
SELECT (SELECT q.* FROM dbo.yeu_cau_ky q JOIN dbo.phien_ban_van_ban p ON p.id=q.phien_ban_van_ban_id
 JOIN dbo.van_ban v ON v.id=p.van_ban_id JOIN shcn.shcn_danh_sach_phan_cong_tong_hop r ON r.ma_ho_so_tai_lieu=CONVERT(varchar(36),v.ma_van_ban)
 WHERE r.id=4 AND q.phien_ban_adapter=N'ctsv-shcn-bgh-pc-v1' ORDER BY q.id FOR JSON PATH) value
'@)
 }
}
function Plan {
 $records=@(Rows "SELECT id,nam_hoc,phien_ban,trang_thai,ma_hoc_ky,phien_ban_ghi token FROM shcn.shcn_danh_sach_phan_cong_tong_hop WHERE id IN(2,4,5) ORDER BY id")
 if($records.Count -ne 3 -or @($records|Where-Object nam_hoc -CNE '2026-2027').Count -ne 0){throw 'Exact three synthetic academic-year records required'}
 foreach($record in $records){if($record.token -cnotmatch '^[0-9A-F]{16}$'){throw 'Canonical eight-byte rowversion required'}}
 if($records[0].id -ne 2 -or $records[0].phien_ban -ne 1 -or $records[1].id -ne 4 -or $records[1].phien_ban -ne 2 -or $records[2].id -ne 5 -or $records[2].phien_ban -ne 3 -or $records[1].trang_thai -cne 'CHO_BGH_KY'){throw 'Expected version/keeper states changed; do not overwrite'}
 $applied=[int](Scalar "SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE ma_lien_ket_yeu_cau=@p0 AND hanh_dong=N'SHCN_DEV_CONSOLIDATED_RECONCILE_RETURN' AND doi_tuong_id IN(N'2',N'5')" @($taskOperation))
 $already=$records[0].trang_thai -ceq 'BI_TRA_LAI' -and $records[2].trang_thai -ceq 'BI_TRA_LAI' -and $applied -eq 2
 if(-not $already -and ($records[0].trang_thai -cne 'CHO_PHO_PHONG_XAC_NHAN' -or $records[2].trang_thai -cne 'CHO_PHO_PHONG_XAC_NHAN' -or $applied -ne 0)){throw 'Target states/audit changed; inspect before retry'}
 [ordered]@{Package='ctsv.shcn.dev.keep4';Version='1.0.0';Database='DEV2022/ctsv_dev';KeepId=4;ReturnIds=@(2,5);AlreadyApplied=$already;Records=$records;Reason=$taskReason;MigrationExecuted=$false}
}
try{
 $taskConnection.Open();Assert-Target
 $plan=Plan
 if($Action -ne 'apply' -or $plan.AlreadyApplied){$plan|ConvertTo-Json -Depth 5;return}
 if(@(Get-NetTCPConnection -LocalPort ([int]$taskConfig.BackendPort) -State Listen -ErrorAction SilentlyContinue).Count){throw 'Stop the DEV backend through its launcher before maintenance; no process was killed'}
 $pending=@(Rows "SELECT id FROM shcn.shcn_danh_sach_phan_cong_tong_hop WHERE nam_hoc='2026-2027' AND trang_thai IN('NHAP','CHO_PHO_PHONG_XAC_NHAN','CHO_BGH_KY') ORDER BY id")
 if(($pending.id -join ',') -cne '2,4,5'){throw 'In-progress set changed; no write'}
 # COPY_ONLY never resets the normal backup chain; a unique filename never overwrites a backup.
 $directory=[IO.Path]::GetFullPath([string](Scalar "SELECT CONVERT(nvarchar(1024),SERVERPROPERTY('InstanceDefaultBackupPath'))"))
 $backup=Join-Path $directory ('ctsv_dev_pre_shcn_keep4_'+(Get-Date -Format yyyyMMdd_HHmmss)+'_'+[guid]::NewGuid().ToString('N').Substring(0,8)+'.bak')
 [void](Rows 'BACKUP DATABASE [ctsv_dev] TO DISK=@p0 WITH COPY_ONLY,CHECKSUM' @($backup) 180)
 [void](Rows 'RESTORE VERIFYONLY FROM DISK=@p0 WITH CHECKSUM' @($backup) 180)
 [void](New-Item -ItemType Directory -Path $taskEvidence -Force)
 @{Database='DEV2022/ctsv_dev';Path=$backup;CopyOnly=$true;Checksum=$true;VerifyOnly=$true}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $taskEvidence 'backup.json') -Encoding utf8
 $taskTx=$taskConnection.BeginTransaction([Data.IsolationLevel]::Serializable)
 try{
  [void](Rows "SET XACT_ABORT ON;SET ANSI_NULLS ON;SET QUOTED_IDENTIFIER ON;SET ANSI_PADDING ON;SET ANSI_WARNINGS ON;SET ARITHABORT ON;SET CONCAT_NULL_YIELDS_NULL ON;SET NUMERIC_ROUNDABORT OFF;DECLARE @lock int;EXEC @lock=sys.sp_getapplock @Resource=N'shcn.dev.keep4.v1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;IF @lock<0 THROW 51778,'SHCN maintenance lock unavailable',1;")
  [void](Rows "SELECT id FROM shcn.shcn_danh_sach_phan_cong_tong_hop WITH(UPDLOCK,HOLDLOCK) WHERE nam_hoc='2026-2027' ORDER BY id")
  $locked=Plan
  if($locked.AlreadyApplied){throw 'Another maintenance run applied the change; read status'}
  for($i=0;$i -lt 3;$i++){if($locked.Records[$i].token -cne $plan.Records[$i].token){throw 'Rowversion changed since planning; no write'}}
  $before=Snapshot
  $before|Export-Clixml -LiteralPath (Join-Path $taskEvidence 'before.clixml')
  # Use the existing owned synthetic deputy as responsible reviewer. Audit explicitly identifies
  # DEV maintenance under the owner's decision, not an authenticated browser/API action.
  $ledger=([string](Scalar "SELECT CONVERT(nvarchar(max),value) FROM sys.extended_properties WHERE class=0 AND name=N'shcn_dev_leader_accounts_v1'"))|ConvertFrom-Json
  if($ledger.Package -cne 'ctsv.shcn.dev.leader-accounts' -or $ledger.Version -cne '1.0.0' -or $ledger.Issuer -cne $taskIssuer){throw 'Owned leader package/version/issuer mismatch'}
  $owned=$ledger.Accounts.'dev.phophong'
  $reviewers=@(Rows @'
SELECT CONVERT(varchar(36),a.ID) account_id,u.id user_id
 FROM dbo.TaiKhoan a WITH(UPDLOCK,HOLDLOCK)
 JOIN dbo.dinh_danh_dang_nhap d WITH(UPDLOCK,HOLDLOCK) ON d.ma_chu_the_dang_nhap=CONVERT(varchar(36),a.ID) AND d.ma_nha_cung_cap=@p0
 JOIN dbo.nguoi_dung u WITH(UPDLOCK,HOLDLOCK) ON u.id=d.nguoi_dung_id
 WHERE a.TenDangNhapChuanHoa=N'dev.phophong' AND a.TrangThai=1 AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL AND d.thoi_diem_xac_minh IS NOT NULL
 AND EXISTS(SELECT 1 FROM dbo.phan_quyen_nguoi_dung g WITH(UPDLOCK,HOLDLOCK) JOIN dbo.vai_tro v WITH(UPDLOCK,HOLDLOCK) ON v.id=g.vai_tro_id
  WHERE g.nguoi_dung_id=u.id AND g.ma_phan_he=N'SHCN' AND g.don_vi_id IS NULL AND v.ma=N'shcn_pho_phong' AND v.dang_hoat_dong=1
  AND(g.hieu_luc_tu IS NULL OR g.hieu_luc_tu<=SYSUTCDATETIME()) AND(g.hieu_luc_den IS NULL OR g.hieu_luc_den>SYSUTCDATETIME()))
 AND EXISTS(SELECT 1 FROM dbo.TaiKhoan_VaiTro av WITH(UPDLOCK,HOLDLOCK) JOIN dbo.VaiTro v WITH(UPDLOCK,HOLDLOCK) ON v.ID=av.VaiTroID
  JOIN dbo.VaiTro_ChucNang vc WITH(UPDLOCK,HOLDLOCK) ON vc.VaiTroID=v.ID JOIN dbo.ChucNang c WITH(UPDLOCK,HOLDLOCK) ON c.ID=vc.ChucNangID
  WHERE av.TaiKhoanID=a.ID AND v.TrangThai=1 AND c.TrangThai=1 AND c.MaChucNang=N'shcn.phanCongTongHop.confirm')
'@ @($taskIssuer))
  if($reviewers.Count -ne 1 -or [guid]$reviewers[0].account_id -ne [guid]$owned.AccountId -or $reviewers[0].user_id -ne $owned.UserId){throw 'Owned synthetic deputy identity/permission guard failed; no grants added'}
  $actor=$reviewers[0]
  $actor.account_id=([guid]$actor.account_id).ToString()
  foreach($row in @($locked.Records[0],$locked.Records[2])){
   $versions=@(Rows @'
SELECT TOP(1) p.id FROM shcn.shcn_danh_sach_phan_cong_tong_hop r
 JOIN dbo.van_ban v WITH(HOLDLOCK) ON CONVERT(varchar(36),v.ma_van_ban)=r.ma_ho_so_tai_lieu AND v.ma_phan_he=N'SHCN' AND v.loai_van_ban=N'phan_cong_gvcn_tong_hop'
 JOIN dbo.phien_ban_van_ban p WITH(HOLDLOCK) ON p.van_ban_id=v.id AND p.ma_tham_chieu_nghiep_vu=CONCAT(N'shcn_danh_sach_phan_cong_tong_hop:',r.id) AND p.trang_thai_noi_dung=N'locked'
 WHERE r.id=@p0 ORDER BY p.so_phien_ban DESC,p.id DESC
'@ @([long]$row.id))
   if($versions.Count -ne 1){throw 'Expected locked PDF document for returned version'}
   if([int](Scalar 'SELECT COUNT(*) FROM dbo.yeu_cau_ky WITH(UPDLOCK,HOLDLOCK) WHERE phien_ban_van_ban_id=@p0' @([long]$versions[0].id)) -ne 0){throw 'Duplicate version already has a signing request; do not change it'}
   [void](Rows @'
DECLARE @now datetimeoffset(7)=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00');
INSERT dbo.ghi_nhan_xem_van_ban(phien_ban_van_ban_id,nguoi_nhan_xet_id,loai_nhan_xet,ket_qua_nhan_xet,ghi_chu,thoi_diem_nhan_xet)
 VALUES(@p0,@p1,N'shcn_dev_reconcile_return',N'returned',@p2,@now);
UPDATE shcn.shcn_danh_sach_phan_cong_tong_hop SET trang_thai='BI_TRA_LAI',ma_nguoi_xac_nhan=@p3,ngay_xac_nhan=@now,ly_do_tra_lai=@p2,ngay_cap_nhat=@now
 WHERE id=@p4 AND nam_hoc='2026-2027' AND trang_thai='CHO_PHO_PHONG_XAC_NHAN' AND phien_ban_ghi=CONVERT(binary(8),@p5,2);
IF @@ROWCOUNT<>1 THROW 51778,'Maintenance rowversion conflict',1;
INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,nguoi_dung_id,hanh_dong,loai_doi_tuong,doi_tuong_id,ma_lien_ket_yeu_cau,ly_do,thoi_diem_tao)
 VALUES(NEWID(),N'dev_maintenance',@p1,N'SHCN_DEV_CONSOLIDATED_RECONCILE_RETURN',N'shcn_danh_sach_phan_cong_tong_hop',CONVERT(nvarchar(20),@p4),@p6,@p2,@now);
'@ @([long]$versions[0].id,[long]$actor.user_id,$taskReason,[string]$actor.account_id,[long]$row.id,[string]$row.token,$taskOperation))
  }
  $after=Snapshot
  foreach($field in @('Keep','Sources','History','Signing')){if($before[$field] -cne $after[$field]){throw "Protected snapshot changed: $field"}}
  $remaining=@(Rows "SELECT id FROM shcn.shcn_danh_sach_phan_cong_tong_hop WHERE nam_hoc='2026-2027' AND trang_thai IN('NHAP','CHO_PHO_PHONG_XAC_NHAN','CHO_BGH_KY') ORDER BY id")
  if($remaining.Count -ne 1 -or $remaining[0].id -ne 4){throw 'Keeper must be the only in-progress version'}
  if([int](Scalar "SELECT COUNT(*) FROM (SELECT nam_hoc FROM shcn.shcn_danh_sach_phan_cong_tong_hop WHERE trang_thai IN('NHAP','CHO_PHO_PHONG_XAC_NHAN','CHO_BGH_KY') GROUP BY nam_hoc HAVING COUNT_BIG(*)>1) d") -ne 0){throw 'Another academic year still violates the V77 data guard'}
  if(-not (Plan).AlreadyApplied){throw 'Return/audit verification failed'}
  $after|Export-Clixml -LiteralPath (Join-Path $taskEvidence 'after.clixml')
  $taskTx.Commit()
 }catch{if($taskTx.Connection){$taskTx.Rollback()};throw}finally{$taskTx.Dispose();$taskTx=$null}
 $result=Plan
 $result['Backup']=$backup;$result['ProtectedSnapshotsUnchanged']=@('ID 4','faculty sources','Flyway history','ID 4 signing request');$result['Status']='APPLIED'
 $result|ConvertTo-Json -Depth 6|Set-Content -LiteralPath (Join-Path $taskEvidence 'result.json') -Encoding utf8
 $result|ConvertTo-Json -Depth 6
}finally{$taskConnection.Dispose()}
