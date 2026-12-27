#requires -Version 7.0
[CmdletBinding()]
param([ValidateSet('plan','apply')][string]$Action='plan')
# Owner 27/12/2026 requested the seeded 2520 faculty lists in the specialist inbox.
# Use native submit/sync APIs with current verified identities and rowversions.
$ErrorActionPreference='Stop'
. "$PSScriptRoot/Authz.Dev.Common.ps1"
. "$PSScriptRoot/SisAssignments.Plan.ps1"
$taskOut=Join-Path $shcnRoot 'target/shcn-seed-current-2520-20261227'
$state=Get-Content -LiteralPath (Join-Path $taskOut 'state.json') -Raw -Encoding utf8|ConvertFrom-Json -AsHashtable
if($state.package -cne 'ctsv.shcn.seed-current-semester2520.v1' -or $state.faculty.Count -ne 9){throw 'Nine reviewed seed faculties required'}
$prepared=[Collections.Generic.List[object]]::new()
$results=[Collections.Generic.List[object]]::new()
function Get-Submit2520Protected {
 $out=[ordered]@{}
 foreach($table in @('phan_cong_co_van_lop','can_bo','hoc_ky','lop_sinh_hoat','du_lieu_hoc_vu_dong_bo','phan_lop_ren_luyen','phan_quyen_nguoi_dung','quyen','vai_tro_quyen','vai_tro_tran_quyen')){
  $keys=@(Read-ShcnRows 'SELECT c.name FROM sys.indexes i JOIN sys.index_columns x ON x.object_id=i.object_id AND x.index_id=i.index_id JOIN sys.columns c ON c.object_id=x.object_id AND c.column_id=x.column_id WHERE i.is_primary_key=1 AND i.object_id=OBJECT_ID(@p0) ORDER BY x.key_ordinal' @('dbo.'+$table))
  if(-not $keys.Count){throw 'Stable primary key required'}
  $order=($keys|ForEach-Object {'['+$_.name+']'}) -join ','
  $out[$table]=[string](@(Read-ShcnRows "SELECT CONVERT(varchar(64),HASHBYTES('SHA2_256',CONVERT(varbinary(max),(SELECT * FROM dbo.[$table] ORDER BY $order FOR JSON PATH,INCLUDE_NULL_VALUES))),2) value")[0].value)
 }
 foreach($sql in @(
  @{key='otherYears';text="SELECT r.*,p.id line_id,p.ma_lop,p.ma_giao_vien,p.ghi_chu FROM shcn.shcn_danh_sach_phan_cong_khoa r LEFT JOIN shcn.shcn_phan_cong_gvcn_khoa p ON p.ma_danh_sach_khoa=r.id WHERE r.nam_hoc<>N'2025-2026' ORDER BY r.id,p.id"},
  @{key='sourceLines';text="SELECT p.* FROM shcn.shcn_phan_cong_gvcn_khoa p JOIN shcn.shcn_danh_sach_phan_cong_khoa r ON r.id=p.ma_danh_sach_khoa WHERE r.nam_hoc=N'2025-2026' ORDER BY p.id"},
  @{key='passwords';text="SELECT ID,MatKhauHash FROM dbo.TaiKhoan ORDER BY ID"}
 )){
  $out[$sql.key]=[string](@(Read-ShcnRows ("SELECT CONVERT(varchar(64),HASHBYTES('SHA2_256',CONVERT(varbinary(max),("+$sql.text+" FOR JSON PATH,INCLUDE_NULL_VALUES))),2) value"))[0].value)
 }
 $out
}
try{
 Open-ShcnTarget
 foreach($faculty in @($state.faculty.Keys|Sort-Object)){
  $entry=$state.faculty[$faculty]
  $owners=@(Read-ShcnRows @'
SELECT r.id,r.ma_nguoi_lap,a.TenDangNhap username,LOWER(CONVERT(varchar(36),a.ID)) account_id
FROM shcn.shcn_danh_sach_phan_cong_khoa r
JOIN dbo.TaiKhoan a ON CONVERT(varchar(36),a.ID)=r.ma_nguoi_lap AND a.TrangThai=1
WHERE r.id=@p0 AND r.ma_khoa=@p1 AND r.nam_hoc=N'2025-2026' AND r.ly_do_dieu_chinh=@p2
'@ @([long]$entry.id,$faculty,$entry.reason))
  if($owners.Count -ne 1){throw "Reviewed faculty owner changed for $faculty"}
  $token=Get-ShcnToken $owners[0].username
  $response=Invoke-ShcnApi GET ('/api/shcn/khoa/phan-cong/'+$entry.id) $token
  Assert-ShcnResponse $response @(200) "Read reviewed faculty $faculty"
  $detail=$response.Body
  if($detail.maKhoa -cne $faculty -or $detail.namHoc -cne '2025-2026' -or $detail.lyDoDieuChinh -cne $entry.reason -or (Get-SisAssignmentHash @($detail.cacPhanCong)) -cne $entry.hash){throw "Faculty $faculty differs from reviewed seed"}
  if($detail.trangThai -notin @('NHAP','DA_GUI_CHUYEN_VIEN')){throw "Faculty $faculty is in another workflow state"}
  if($detail.lopChuaPhanCong.Count -or @($detail.cacPhanCong|Where-Object {-not $_.lopHienTai.coTheChon -or -not $_.giangVienHienTai.coTheChon}).Count){throw "Faculty $faculty is incomplete"}
  $prepared.Add(@{faculty=$faculty;entry=$entry;detail=$detail;token=$token})
 }
 if($Action -eq 'plan'){
  $prepared|ForEach-Object {[pscustomobject]@{faculty=$_.faculty;id=$_.entry.id;state=$_.detail.trangThai;classes=$_.detail.cacPhanCong.Count}}|Format-Table -AutoSize|Out-String|Write-Output
  return
 }
 $before=Get-Submit2520Protected
 foreach($item in $prepared){
  $detail=$item.detail
  if($detail.trangThai -ceq 'NHAP'){
   $sent=Invoke-ShcnApi POST ('/api/shcn/khoa/phan-cong/'+$item.entry.id+'/gui-chuyen-vien') $item.token @{expectedVersion=$detail.version}
   Assert-ShcnResponse $sent @(200) "Submit faculty $($item.faculty)"
   $detail=$sent.Body
  }
  if($detail.trangThai -cne 'DA_GUI_CHUYEN_VIEN' -or (Get-SisAssignmentHash @($detail.cacPhanCong)) -cne $item.entry.hash){throw 'Submission failed or changed assignments'}
  $item.entry.version=$detail.version;$item.entry.step='SUBMITTED'
  $state|ConvertTo-Json -Depth 12|Set-Content -LiteralPath (Join-Path $taskOut 'state.json.tmp') -Encoding utf8
  Move-Item -LiteralPath (Join-Path $taskOut 'state.json.tmp') -Destination (Join-Path $taskOut 'state.json') -Force
  $results.Add([ordered]@{faculty=$item.faculty;id=$item.entry.id;state=$detail.trangThai;classes=$detail.cacPhanCong.Count})
 }
 $specialist=Get-ShcnToken '11088'
 $coverage=Invoke-ShcnApi GET '/api/shcn/phan-cong-tong-hop/tinh-hinh-khoa?namHoc=2025-2026&maHocKy=2520' $specialist
 Assert-ShcnResponse $coverage @(200) 'Verify specialist intake'
 if($coverage.Body.soKhoaDaGui -ne 9 -or $coverage.Body.soLopDaPhanCong -ne 396 -or $coverage.Body.tongSoLopToanTruong -ne 396){throw 'Specialist inbox must contain all nine faculties and 396 classes'}
 $summaries=[Collections.Generic.List[object]]::new()
 $drafts=@(Read-ShcnRows "SELECT CONVERT(varchar(32),id) id FROM shcn.shcn_danh_sach_phan_cong_tong_hop WHERE nam_hoc=N'2025-2026' AND ma_hoc_ky=N'2520' AND trang_thai=N'NHAP' ORDER BY id")
 foreach($draft in $drafts){
  $read=Invoke-ShcnApi GET ('/api/shcn/phan-cong-tong-hop/'+$draft.id) $specialist
  Assert-ShcnResponse $read @(200) 'Read specialist draft'
  $d=$read.Body
  $original=[ordered]@{namHoc=$d.namHoc;maHocKy=$d.maHocKy;ghiChu=$d.ghiChu;maNguoiTongHop=$d.maNguoiTongHop}
  if($d.soKhoaDaGom -ne 9 -or $d.soLopDaPhanCong -ne 396){
   $sync=Invoke-ShcnApi POST ('/api/shcn/phan-cong-tong-hop/'+$draft.id+'/dong-bo-khoa') $specialist @{expectedVersion=$d.version}
   Assert-ShcnResponse $sync @(200) 'Sync received faculties into existing specialist draft'
   $d=$sync.Body
  }
  if($d.soKhoaDaGom -ne 9 -or $d.soLopDaPhanCong -ne 396 -or $d.tongSoLopToanTruong -ne 396 -or $d.trangThai -cne 'NHAP' -or -not $d.duDieuKienTrinh){throw 'Specialist draft does not have complete intake'}
  $current=[ordered]@{namHoc=$d.namHoc;maHocKy=$d.maHocKy;ghiChu=$d.ghiChu;maNguoiTongHop=$d.maNguoiTongHop}
  if(($original|ConvertTo-Json -Compress) -cne ($current|ConvertTo-Json -Compress)){throw 'Specialist draft fields changed unexpectedly'}
  $summaries.Add(@{id=$draft.id;semester=$d.maHocKy;state=$d.trangThai;faculties=$d.soKhoaDaGom;assigned=$d.soLopDaPhanCong;classes=$d.tongSoLopToanTruong;ready=$d.duDieuKienTrinh})
 }
 $after=Get-Submit2520Protected
 if(($before|ConvertTo-Json -Depth 4 -Compress) -cne ($after|ConvertTo-Json -Depth 4 -Compress)){throw 'Protected data changed'}
 $writes=@($script:shcnHttpEvents|Where-Object {$_.path.StartsWith('/api/shcn/') -and $_.method -cne 'GET'}).Count
 $report=[ordered]@{status='SUBMITTED_TO_SPECIALIST';semester='2520';year='2025-2026';facultyLists=$results.ToArray();specialistDrafts=$summaries.ToArray();receivedFaculties=$coverage.Body.soKhoaDaGui;assigned=$coverage.Body.soLopDaPhanCong;classes=$coverage.Body.tongSoLopToanTruong;protectedGroups=$before.Count;nativeWrites=$writes;checkedAtUtc=[datetime]::UtcNow.ToString('o');httpEvents=$script:shcnHttpEvents.ToArray()}
 $report|ConvertTo-Json -Depth 16|Set-Content -LiteralPath (Join-Path $taskOut 'submitted-result.json') -Encoding utf8
 $results.ToArray()|ForEach-Object {[pscustomobject]$_}|Format-Table -AutoSize|Out-String|Write-Output
 $summaries.ToArray()|ForEach-Object {[pscustomobject]$_}|Format-Table -AutoSize|Out-String|Write-Output
 Write-Output "9/9 faculties received, 396/396 classes. Native writes this run $writes."
}finally{$prepared.Clear();Close-ShcnTask}
