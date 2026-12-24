#requires -Version 7.0
[CmdletBinding()]
param(
 [ValidateSet('plan','status','grant-management')][string]$Action='plan',
 [ValidateSet('dev.chuyenvien','dev.phophong','dev.bgh')][string[]]$AccountNames=@('dev.chuyenvien','dev.phophong','dev.bgh'),
 [switch]$AllEligibleSis
)
# v1.0.0. Owner-authorized rollout after V127; no migration, seed or SQL writes.
# Uses public grant APIs, preserves existing DENY/expired grants, never resets passwords.
$ErrorActionPreference='Stop'
. "$PSScriptRoot/Authz.Dev.Common.ps1"
$roleByName=@{'dev.chuyenvien'='cv_ctsv';'dev.phophong'='pho_truong_phong';'dev.bgh'='pho_hieu_truong'}
$selectedAccountNames=$AccountNames
$reason='Owner requested completion of SHCN Authz on DEV after migration; existing data and permissions preserved.'
function Get-ManagementPlan {
 foreach($username in $selectedAccountNames){
  $account=Get-ShcnAccount $username
  $profiles=@(Read-ShcnRows 'SELECT id,he_thong_nguon_id,ma_cb FROM dbo.can_bo WHERE nguoi_dung_id=@p0' @($account.user_id))
  $grants=@(Read-ShcnRows @'
SELECT p.id,p.hieu_luc_tu,p.hieu_luc_den,
CASE WHEN p.hieu_luc_tu<=SYSUTCDATETIME() AND (p.hieu_luc_den IS NULL OR p.hieu_luc_den>SYSUTCDATETIME()) THEN 1 ELSE 0 END active,
(SELECT COUNT_BIG(*) FROM dbo.phan_quyen_nguoi_dung_tu_choi d WHERE d.grant_id=p.id) denied_count
FROM dbo.phan_quyen_nguoi_dung p JOIN dbo.vai_tro r ON r.id=p.vai_tro_id
WHERE p.nguoi_dung_id=@p0 AND r.ma=@p1 AND p.ma_phan_he=N'SHCN' AND p.la_grant_chuan=1 ORDER BY p.id
'@ @($account.user_id,$roleByName[$username]))
  [pscustomobject]@{username=$username;accountId=$account.account_id;userId=$account.user_id;roleCode=$roleByName[$username];moduleCode='SHCN';staffProfiles=$profiles;existingGrants=$grants;readyToGrant=($profiles.Count -eq 1 -and $grants.Count -eq 0);reuseActive=($grants.Count -eq 1 -and $grants[0].active -eq 1)}
 }
}
try{
 Open-ShcnTarget
 if($AllEligibleSis){
  $sisCandidates=@(Read-ShcnRows @'
WITH candidates AS (
 SELECT c.id profile_id,c.ma_cb username,c.nguoi_dung_id user_id,c.ma_dinh_danh_ben_ngoai source_profile_id,
        u.ma unit_code,c.ma_chuc_vu_nguon source_title,
 CASE WHEN u.ma=N'120' AND c.ma_chuc_vu_nguon=N'CV1204' THEN N'pho_truong_phong'
      WHEN u.ma=N'120' AND NULLIF(TRIM(c.ma_chuc_vu_nguon),N'') IS NULL THEN N'cv_ctsv'
      WHEN u.ma=N'113' AND c.ma_chuc_vu_nguon=N'CV1202' THEN N'pho_hieu_truong' END role_code
 FROM dbo.can_bo c JOIN dbo.don_vi u ON u.id=c.don_vi_nguon_id AND u.he_thong_nguon_id=c.he_thong_nguon_id AND u.dang_hien_dien_nguon=1
 WHERE c.he_thong_nguon_id=@p0 AND c.dang_hien_dien_nguon=1
 AND TRIM(c.huu_tri_nguon)=N'0' AND COALESCE(TRIM(c.het_hieu_luc_nguon),N'') IN(N'',N'0')
 AND COALESCE(TRIM(c.ma_bo_phan_nguon),N'')<>N'990'
)
SELECT c.*,LOWER(CONVERT(varchar(36),a.ID)) account_id
FROM candidates c LEFT JOIN dbo.dinh_danh_dang_nhap d ON d.nguoi_dung_id=c.user_id AND d.ma_nha_cung_cap=@p1 AND d.thoi_diem_xac_minh IS NOT NULL
LEFT JOIN dbo.TaiKhoan a ON CONVERT(varchar(36),a.ID)=d.ma_chu_the_dang_nhap AND a.TrangThai=1
WHERE c.role_code IS NOT NULL ORDER BY c.role_code,c.username
'@ @($shcnSourceId,$shcnBase))
  Save-ShcnEvidence 'sis-management-candidates' $sisCandidates
  # Owner explicitly approved these nine source identities and SHCN-only roles.
  # A future source change must not silently enlarge this authorization.
  $approved=@{'11088'='cv_ctsv';'11281'='cv_ctsv';'11303'='cv_ctsv';'10355'='pho_truong_phong';'10972'='pho_truong_phong';'10130'='pho_hieu_truong';'10182'='pho_hieu_truong';'10326'='pho_hieu_truong';'10661'='pho_hieu_truong'}
  if($sisCandidates.Count -ne $approved.Count -or @($sisCandidates|Where-Object {-not $approved.ContainsKey([string]$_.username) -or $approved[[string]$_.username] -cne $_.role_code}).Count){throw 'SIS role mapping differs from the nine identities expressly approved by the owner. No expanded grant.'}
  if(@($sisCandidates|Where-Object {$null -eq $_.user_id -or $null -eq $_.account_id}).Count){throw 'Some SIS management profiles are not provisioned yet. Finish staff provisioning first; no partial grant batch.'}
  $roleByName=@{}
  $selectedAccountNames=@($sisCandidates|ForEach-Object {[string]$_.username})
  foreach($candidate in $sisCandidates){$roleByName[[string]$candidate.username]=[string]$candidate.role_code}
 }
 $plan=@(Get-ManagementPlan)
 Save-ShcnEvidence 'management-plan' $plan
 if($Action -ne 'grant-management'){
  $plan|ForEach-Object {[pscustomobject]@{username=$_.username;role=$_.roleCode;staffProfiles=$_.staffProfiles.Count;canonicalGrants=$_.existingGrants.Count;readyToGrant=$_.readyToGrant;reuseActive=$_.reuseActive}}|ConvertTo-Json
  return
 }
 foreach($item in $plan){
  if(-not $item.reuseActive -and -not $item.readyToGrant){throw "Missing staff link or earlier/revoked/ambiguous canonical grant for $($item.username). No automatic repair/regrant."}
 }
 $admin=Get-ShcnToken 'dev.admin'
 $results=@()
 foreach($item in $plan){
  if($item.reuseActive){$results+=@{username=$item.username;status='REUSED_WITH_EXISTING_DENY';grantId=$item.existingGrants[0].id};continue}
  $intentPath=Join-Path $shcnOut ('grant-intent-'+$item.username.Replace('.','-')+'.json')
  if(Test-Path -LiteralPath $intentPath){
   $intent=Get-Content -LiteralPath $intentPath -Raw|ConvertFrom-Json -AsHashtable
   if($intent.package -cne 'ctsv.shcn.authz.dev' -or $intent.userId -ne $item.userId -or $intent.body.roleCode -cne $item.roleCode -or $intent.body.moduleCode -cne 'SHCN'){throw 'Existing operation intent does not match.'}
  }else{
   $intent=@{package='ctsv.shcn.authz.dev';version='1.0.0';userId=$item.userId;key=[guid]::NewGuid().ToString();body=@{userId=[string]$item.userId;roleCode=$item.roleCode;moduleCode='SHCN';effectiveFrom=[DateTime]::UtcNow.AddMinutes(-1).ToString('o');effectiveTo=$null;deniedPermissionCodes=@();reason=$reason}}
   [IO.File]::WriteAllText($intentPath,($intent|ConvertTo-Json -Depth 10),[Text.UTF8Encoding]::new($false))
  }
  $r=Invoke-ShcnApi POST '/api/ctsv/nen-tang/quan-tri/phan-quyen/cap-quyen' $admin $intent.body @{'Idempotency-Key'=$intent.key}
  Assert-ShcnResponse $r @(200,201) "Grant SHCN $($item.roleCode)"
  $results+=@{username=$item.username;status='CREATED_OR_IDEMPOTENT_REPLAY';response=$r.Body}
  Save-ShcnEvidence ('grant-result-'+$item.username.Replace('.','-')) $r.Body
 }
 $after=@(Get-ManagementPlan)
 if(@($after|Where-Object {-not $_.reuseActive}).Count){throw 'Canonical grant readback failed.'}
 Save-ShcnEvidence 'management-result' @{results=$results;readback=$after}
 $results|ForEach-Object {[pscustomobject]@{username=$_.username;status=$_.status}}|ConvertTo-Json
}finally{Close-ShcnTask}
