#requires -Version 7.0
[CmdletBinding()]
param()
# Live, reversible SHCN DENY check on the newly provisioned and owner-approved 11088 account.
# Restoration is permitted only with the exact ETag returned by this test's own DENY write.
$ErrorActionPreference='Stop'
. "$PSScriptRoot/Authz.Dev.Common.ps1"
$ours=$null;$restored=$false;$grantPath=$null;$admin=$null
$probePath='/api/shcn/tra-cuu/nhom-lop?maHocKy=2520'
$checks=[Collections.Generic.List[object]]::new()
function Require-Live($Response,[int]$Status,[string]$Label){
 $checks.Add(@{name=$Label;status=$Response.Status;expected=$Status;passed=($Response.Status -eq $Status)})
 Assert-ShcnResponse $Response @($Status) $Label
}
function Restore-OwnedDeny {
 $current=Invoke-ShcnApi GET $grantPath $admin
 Require-Live $current 200 'Read current grant before guarded restoration'
 if($current.ETag -cne $script:ours){throw 'Grant changed outside this test; no automatic restoration over another administrator change.'}
 $response=Invoke-ShcnApi PUT ($grantPath+'/ngoai-le-chan') $admin @{deniedPermissionCodes=@();reason='Restore exactly the owner-approved state after this test-owned temporary SHCN DENY.'} @{'If-Match'=$script:ours}
 Require-Live $response 200 'Restore the test-owned DENY with exact ETag'
 $script:restored=$true
}
try{
 Open-ShcnTarget
 $account=Get-ShcnAccount '11088'
 $grants=@(Read-ShcnRows @'
SELECT p.id FROM dbo.phan_quyen_nguoi_dung p JOIN dbo.vai_tro r ON r.id=p.vai_tro_id
WHERE p.nguoi_dung_id=@p0 AND r.ma=N'cv_ctsv' AND p.ma_phan_he=N'SHCN' AND p.la_grant_chuan=1
 AND p.hieu_luc_tu<=SYSUTCDATETIME() AND (p.hieu_luc_den IS NULL OR p.hieu_luc_den>SYSUTCDATETIME())
'@ @($account.user_id))
 if($grants.Count -ne 1){throw 'Exactly one active reviewed grant required.'}
 $grantPath='/api/ctsv/nen-tang/quan-tri/phan-quyen/cap-quyen/'+$grants[0].id
 $admin=Get-ShcnToken 'dev.admin'
 $actor=Get-ShcnToken '11088'
 $before=Invoke-ShcnApi GET $grantPath $admin
 Require-Live $before 200 'Read original approved grant'
 if(@($before.Body.effectiveBreakdown.deniedPermissions).Count -or @($before.Body.effectiveBreakdown.inactiveDeniedPermissions).Count){throw 'Existing administrator DENY found; this test will not modify or restore it.'}
 $allowed=Invoke-ShcnApi GET $probePath $actor
 Require-Live $allowed 200 'Group lookup allowed before DENY'
 Save-ShcnEvidence 'live-revocation-intent' @{username='11088';grantId=$grants[0].id;before=$before.Body;permission='shcn.dot.manage'}
 $changed=Invoke-ShcnApi PUT ($grantPath+'/ngoai-le-chan') $admin @{deniedPermissionCodes=@('shcn.dot.manage');reason='Owner-authorized live SHCN verification: temporary test-owned DENY on a newly provisioned account; restore only with this write ETag.'} @{'If-Match'=$before.ETag}
 Require-Live $changed 200 'Apply one test-owned SHCN DENY'
 $ours=$changed.ETag
 $denied=Invoke-ShcnApi GET $probePath $actor
 Require-Live $denied 403 'The same access token is immediately denied after the grant changes'
 Restore-OwnedDeny
 $allowedAgain=Invoke-ShcnApi GET $probePath $actor
 Require-Live $allowedAgain 200 'The same access token follows the restored approved permission'
 Write-Output 'PASS REAL live authorization: 200 -> 403 -> 200 with the same token; original DENY state restored.'
}finally{
 try{
  if($ours -and -not $restored){Restore-OwnedDeny}
  Save-ShcnEvidence 'live-revocation-result' @{kind='REAL_HTTPS_SQL';checks=$checks.ToArray();restored=$restored;failed=@($checks|Where-Object {-not $_.passed}).Count}
 }finally{Close-ShcnTask}
}
