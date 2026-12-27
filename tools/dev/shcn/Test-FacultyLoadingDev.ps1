#requires -Version 7.0
[CmdletBinding()]
param([switch]$Discover)
$ErrorActionPreference='Stop'
. "$PSScriptRoot/Authz.Dev.Common.ps1"
$taskOldCredentials=[Environment]::GetEnvironmentVariable('SHCN_FACULTY_DEV_ACCOUNTS','Process')
$taskOldDraft=[Environment]::GetEnvironmentVariable('SHCN_FACULTY_DEV_DRAFT','Process')
$taskOldCertificate=[Environment]::GetEnvironmentVariable('NODE_EXTRA_CA_CERTS','Process')
try {
 Open-ShcnTarget
 $taskUsers=if($Discover){@('11333')}else{@('11333','123230108','dev.admin','11088','10355','10130','10125','123230213')}
 $taskAccounts=@{}
 foreach($taskUser in $taskUsers){
  $taskAccount=Get-ShcnAccount $taskUser
  $taskName=@(Read-ShcnRows "SELECT COALESCE(NULLIF(LTRIM(RTRIM(u.ho_ten)),N''),(SELECT MIN(NULLIF(LTRIM(RTRIM(s.ho_ten)),N'')) FROM dbo.sinh_vien s WHERE s.nguoi_dung_id=u.id AND s.thoi_diem_xoa IS NULL),(SELECT MIN(NULLIF(LTRIM(RTRIM(c.ho_ten)),N'')) FROM dbo.can_bo c WHERE c.nguoi_dung_id=u.id)) ho_ten FROM dbo.nguoi_dung u WHERE u.id=@p0" @([long]$taskAccount.user_id))
  $taskAccounts[$taskUser]=@{password=(Open-DevSecret (Get-ShcnEncryptedPassword $taskUser));fullName=[string]$taskName[0].ho_ten}
 }
 $taskDrafts=@(Read-ShcnRows "SELECT TOP(1) id FROM shcn.shcn_danh_sach_phan_cong_khoa WHERE ma_khoa=N'102' AND trang_thai=N'NHAP' ORDER BY id DESC")
 if($taskDrafts.Count -ne 1){throw 'Existing CNTT draft required; this smoke never creates business fixtures'}
 $env:SHCN_FACULTY_DEV_DRAFT=[string]$taskDrafts[0].id
 $env:SHCN_FACULTY_DEV_ACCOUNTS=$taskAccounts|ConvertTo-Json -Depth 4 -Compress
 $env:NODE_EXTRA_CA_CERTS=Join-Path $shcnHome 'https-cert.pem'
 $taskArguments=@((Join-Path $shcnRoot 'frontend/e2e/shcn-faculty-loading-real.mjs'))
 if($Discover){$taskArguments+='--discover'}
 Push-Location $shcnRoot
 try {& node.exe @taskArguments;if($LASTEXITCODE -ne 0){throw 'Real desktop faculty loading smoke failed; inspect its redacted report'}}finally{Pop-Location}
} finally {
 if(Get-Variable taskAccounts -ErrorAction SilentlyContinue){$taskAccounts.Clear()}
 [Environment]::SetEnvironmentVariable('SHCN_FACULTY_DEV_ACCOUNTS',$taskOldCredentials,'Process')
 [Environment]::SetEnvironmentVariable('SHCN_FACULTY_DEV_DRAFT',$taskOldDraft,'Process')
 [Environment]::SetEnvironmentVariable('NODE_EXTRA_CA_CERTS',$taskOldCertificate,'Process')
 Close-ShcnTask
}
