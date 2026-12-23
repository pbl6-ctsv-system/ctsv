#requires -Version 7.0
[CmdletBinding()]
param([ValidateSet('management','heads','participants','all')][string]$Group='all')
# Real HTTPS + SQL evidence; no HTTP interception and no business-data writes.
$ErrorActionPreference='Stop'
. "$PSScriptRoot/Authz.Dev.Common.ps1"
$checks=[Collections.Generic.List[object]]::new()
function Check([bool]$Ok,[string]$Label){
 $checks.Add(@{name=$Label;passed=$Ok})
 if(-not $Ok){throw "Real DEV assertion failed: $Label"}
}
function Get-Checked([string]$Path,[string]$Token,[int]$Expected,[string]$Label){
 $r=Invoke-ShcnApi GET $Path $Token
 Check ($r.Status -eq $Expected) "$Label HTTP $Expected"
 return $r.Body
}
try{
 Open-ShcnTarget
 if($Group -in @('management','all')){
  $items=@{cv_ctsv=@('11088','11281','11303');pho_truong_phong=@('10355','10972');pho_hieu_truong=@('10130','10182','10326','10661')}
  foreach($role in $items.Keys){foreach($username in $items[$role]){
   $token=Get-ShcnToken $username
   $bootstrap=Get-Checked '/api/ctsv/nen-tang/toi/quyen-han' $token 200 "$username bootstrap"
   $expected=if($role -eq 'cv_ctsv'){6}elseif($role -eq 'pho_truong_phong'){2}else{1}
   Check (@($bootstrap.managementPermissions['SHCN']).Count -eq $expected) "$username exact SHCN permission count $expected"
   $menu=Get-Checked '/api/shcn/lich-cua-toi/quyen' $token 200 "$username SHCN menu"
   Check ([bool]$menu.phanCongTongHop -and -not $menu.bienBanLop -and -not $menu.phanCongKhoa) "$username management without class/faculty powers"
   Check ([bool]$menu.dotSinhHoat -eq ($role -ne 'pho_hieu_truong')) "$username round-menu policy"
   $null=Get-Checked '/api/shcn/phan-cong-tong-hop' $token 200 "$username consolidated list"
   $null=Get-Checked '/api/shcn/dot-sinh-hoat' $token $(if($role -eq 'pho_hieu_truong'){403}else{200}) "$username round list scope"
   $null=Get-Checked '/api/shcn/bien-ban-lop' $token 403 "$username cannot read class minutes"
   $null=Get-Checked '/api/shcn/khoa/pham-vi' $token 403 "$username has no faculty-head duty"
  }}
 }
 if($Group -in @('heads','all')){
  $heads=@(Read-ShcnRows @'
SELECT c.ma_cb username,u.ma faculty_code FROM dbo.can_bo c
JOIN dbo.don_vi u ON u.id=c.don_vi_nguon_id AND u.he_thong_nguon_id=c.he_thong_nguon_id AND u.dang_hien_dien_nguon=1
WHERE c.he_thong_nguon_id=@p0 AND c.dang_hien_dien_nguon=1 AND c.ma_chuc_vu_nguon=N'CV1209'
AND COALESCE(TRIM(c.huu_tri_nguon),N'') IN(N'',N'0') AND COALESCE(TRIM(c.het_hieu_luc_nguon),N'') IN(N'',N'0')
AND COALESCE(TRIM(c.ma_bo_phan_nguon),N'')<>N'990' AND u.ma_bo_phan_nguon=N'199' AND c.nguoi_dung_id IS NOT NULL ORDER BY u.ma
'@ @($shcnSourceId))
  Check ($heads.Count -eq 9) 'All nine eligible faculty heads have source-linked accounts'
  foreach($head in $heads){
   $username=[string]$head.username;$token=Get-ShcnToken $username
   $bootstrap=Get-Checked '/api/ctsv/nen-tang/toi/quyen-han' $token 200 "$username head bootstrap"
   $scope=$bootstrap.contextualAreas['SHCN']['DON_VI']
   Check (@($scope.navPermissions).Count -eq 2) "$username has two dynamic faculty permissions"
   $menu=Get-Checked '/api/shcn/lich-cua-toi/quyen' $token 200 "$username head menu"
   Check ([bool]$menu.phanCongKhoa -and [bool]$menu.kyBaoCaoKhoa -and -not $menu.dotSinhHoat -and -not $menu.phanCongTongHop) "$username head actions only"
   $faculties=Get-Checked '/api/shcn/khoa/pham-vi' $token 200 "$username faculty scope"
   $allowed=@($faculties.khoa|Where-Object duocDoc)
   Check ($allowed.Count -eq 1 -and $allowed[0].maKhoa -ceq $head.faculty_code) "$username exactly its current faculty"
   $null=Get-Checked ('/api/shcn/khoa/lop?maKhoa='+$head.faculty_code+'&page=0&size=1') $token 200 "$username own faculty classes"
   $other=if($head.faculty_code -ceq '101'){'102'}else{'101'}
   # Existing contract: out-of-scope and absent objects share 404/NOT_FOUND.
   # See PhanCongKhoaWorkflowHttpIT.scopeAndCapabilitiesComeFromExplicitRbac.
   $null=Get-Checked ('/api/shcn/khoa/lop?maKhoa='+$other+'&page=0&size=1') $token 404 "$username other faculty denied"
   $null=Get-Checked '/api/shcn/dot-sinh-hoat' $token 403 "$username management denied"
  }
 }
 if($Group -in @('participants','all')){
  foreach($entry in @(@{username='123230213';president=$true},@{username='123230108';president=$false})){
   $token=Get-ShcnToken $entry.username
   $bootstrap=Get-Checked '/api/ctsv/nen-tang/toi/quyen-han' $token 200 "$($entry.username) student bootstrap"
   $menu=Get-Checked '/api/shcn/lich-cua-toi/quyen' $token 200 "$($entry.username) student menu"
   Check ([bool]$menu.xemLich -and [bool]$menu.bienBanLop -eq $entry.president) "$($entry.username) own schedule and class-president distinction"
   $null=Get-Checked '/api/shcn/lich-cua-toi?maHocKy=2520' $token 200 "$($entry.username) schedule list"
   $null=Get-Checked '/api/shcn/dot-sinh-hoat' $token 403 "$($entry.username) management denied"
   $null=Get-Checked '/api/shcn/bien-ban-lop' $token $(if($entry.president){200}else{403}) "$($entry.username) minute list policy"
  }
  # Raw SIS GVCN data alone cannot replace an effective SHCN assignment.
  $teacher=Get-ShcnToken '10125'
  $null=Get-Checked '/api/ctsv/nen-tang/toi/quyen-han' $teacher 200 'Source teacher bootstrap before effective SHCN assignment'
  $menu=Get-Checked '/api/shcn/lich-cua-toi/quyen' $teacher 200 'Source teacher menu before effective SHCN assignment'
  Check (-not $menu.bienBanLop -and -not $menu.xemLich -and -not $menu.phanCongKhoa) 'Source teacher has no invented class/faculty duty'
  $null=Get-Checked '/api/shcn/bien-ban-lop' $teacher 403 'Source teacher without SHCN assignment cannot read minutes'
  $null=Get-Checked '/api/shcn/khoa/pham-vi' $teacher 403 'Same faculty does not establish faculty-head responsibility'
  $null=Get-Checked '/api/shcn/dot-sinh-hoat' $teacher 403 'Source teacher cannot manage rounds'
 }
 Write-Output ("PASS real DEV $Group : "+$checks.Count+' checks')
}finally{
 Save-ShcnEvidence ('http-smoke-'+$Group) @{kind='REAL_SQL_HTTPS';group=$Group;checks=$checks.ToArray();passed=@($checks|Where-Object passed).Count;failed=@($checks|Where-Object {-not $_.passed}).Count}
 Close-ShcnTask
}
