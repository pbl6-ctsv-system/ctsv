#requires -Version 7.0
[CmdletBinding()]
param()
$ErrorActionPreference='Stop'
. "$PSScriptRoot/Authz.Dev.Common.ps1"
try{
 Open-ShcnTarget
 $baseline=Get-Content -LiteralPath (Join-Path $shcnOut 'accounts-before-provisioning.json') -Raw|ConvertFrom-Json -AsHashtable
 if($baseline.package -cne 'ctsv.shcn.sis-accounts'){throw 'Reviewed before-state required.'}
 $oldIds=ConvertTo-Json -InputObject @($baseline.accounts.account_id) -Compress
 $after=@(Read-ShcnRows @'
SELECT LOWER(CONVERT(varchar(36),ID)) account_id,TenDangNhap username,TrangThai active,
CONVERT(varchar(64),HASHBYTES('SHA2_256',MatKhauHash),2) password_fingerprint FROM dbo.TaiKhoan
WHERE EXISTS(SELECT 1 FROM OPENJSON(@p0) x WHERE TRY_CONVERT(uniqueidentifier,x.[value])=ID) ORDER BY ID
'@ @($oldIds))
 if($after.Count -ne $baseline.accounts.Count){throw 'An original account is missing.'}
 foreach($old in $baseline.accounts){
  $match=@($after|Where-Object account_id -CEQ $old.account_id)
  if($match.Count -ne 1 -or $match[0].username -cne $old.username -or $match[0].active -ne $old.active -or $match[0].password_fingerprint -cne $old.password_fingerprint){throw 'An original account/password/status changed.'}
 }
 $state=@(Read-ShcnRows @'
WITH profiles AS (
 SELECT N'staff' tab,id,nguoi_dung_id user_id,ma_dinh_danh_ben_ngoai source_id,ma_cb code FROM dbo.can_bo WHERE he_thong_nguon_id=@p0
 UNION ALL SELECT N'student',id,nguoi_dung_id,ma_dinh_danh_ben_ngoai,mssv FROM dbo.sinh_vien WHERE he_thong_nguon_id=@p0
), linked AS (
 SELECT p.*,a.ID account_id,a.TrangThai account_active,u.dang_hoat_dong user_active,
 CASE WHEN a.ID IS NOT NULL AND a.TenDangNhapChuanHoa COLLATE Latin1_General_100_BIN2=LOWER(p.code) COLLATE Latin1_General_100_BIN2 THEN 1 ELSE 0 END username_matches,
 (SELECT COUNT_BIG(*) FROM dbo.LienKetHoSo k WHERE k.TaiKhoanID=a.ID AND k.HeThongNguon=N'DEV-SIS-SYNC' AND k.LoaiHoSo=p.tab COLLATE Latin1_General_100_BIN2
   AND k.DinhDanhNguon=p.source_id COLLATE Latin1_General_100_BIN2 AND k.KetThucLuc IS NULL AND k.XacMinhLuc IS NOT NULL) verified_links,
 (SELECT COUNT_BIG(*) FROM dbo.TaiKhoan_VaiTro av JOIN dbo.VaiTro r ON r.ID=av.VaiTroID WHERE av.TaiKhoanID=a.ID AND r.MaVaiTro=N'CTSV_USER' AND r.TrangThai=1) portal_roles
 FROM profiles p JOIN dbo.nguoi_dung u ON u.id=p.user_id AND u.thoi_diem_xoa IS NULL
 LEFT JOIN dbo.dinh_danh_dang_nhap d ON d.nguoi_dung_id=u.id AND d.ma_nha_cung_cap=@p1 AND d.thoi_diem_xac_minh IS NOT NULL
 LEFT JOIN dbo.TaiKhoan a ON CONVERT(varchar(36),a.ID)=d.ma_chu_the_dang_nhap
)
SELECT tab,COUNT_BIG(*) linked_profiles,SUM(CASE WHEN account_active=1 AND user_active=1 AND username_matches=1 AND verified_links=1 AND portal_roles=1 THEN 1 ELSE 0 END) valid_accounts
FROM linked GROUP BY tab
'@ @($shcnSourceId,$shcnBase))
 if(@($state|Where-Object {$_.linked_profiles -ne $_.valid_accounts}).Count){throw 'A source profile/account/identity/portal-role link failed verification.'}
 $result=@{status='PASS';originalAccountsUnchanged=$after.Count;sourceAccounts=$state}
 Save-ShcnEvidence 'sis-account-verification' $result
 $result|ConvertTo-Json -Depth 6
}finally{Close-ShcnTask}
