#requires -Version 7.0
[CmdletBinding()]
param([ValidateSet('plan','apply','status')][string]$Action='plan',[datetimeoffset]$Until)
$ErrorActionPreference='Stop'
. "$PSScriptRoot/Authz.Dev.Common.ps1"
. "$PSScriptRoot/SecretaryDev.Plan.ps1"
# Owner-approved 27/12/2026. This script writes configuration only, never DB/account/role data.
$approved=@(
 @{code='11317';faculty='101'},@{code='10222';faculty='102'},@{code='10046';faculty='103'},
 @{code='11280';faculty='105'},@{code='10106';faculty='106'},@{code='10043';faculty='107'},
 @{code='10966';faculty='110'},@{code='10050';faculty='118'},@{code='10045';faculty='121'}
)
$directory=Join-Path $shcnRoot '.local'
$mappingPath=Join-Path $directory 'shcn-secretaries.dev.json'
$settingsPath=Join-Path $shcnHome 'shcn.settings.json'
try {
 Open-ShcnTarget
 $ready=@(Read-ShcnRows "SELECT version FROM dbo.flyway_schema_history WHERE version=N'141' AND script=N'V141__shcn_secretary_authz_permission.sql' AND success=1").Count -eq 1
 $people=@(foreach($spec in $approved){
  $rows=@(Read-ShcnRows @'
SELECT c.id staff_id,c.nguoi_dung_id user_id,c.ma_cb,c.ho_ten,f.id unit_id,f.ma faculty_code,f.ten faculty_name,a.TenDangNhap username
FROM dbo.can_bo c JOIN dbo.nguoi_dung u ON u.id=c.nguoi_dung_id AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL
JOIN dbo.don_vi f ON f.id=c.don_vi_nguon_id AND f.he_thong_nguon_id=c.he_thong_nguon_id AND f.dang_hien_dien_nguon=1 AND TRIM(f.ma_bo_phan_nguon)=N'199'
JOIN dbo.dinh_danh_dang_nhap d ON d.nguoi_dung_id=u.id AND d.ma_nha_cung_cap=@p0 AND d.thoi_diem_xac_minh IS NOT NULL
JOIN dbo.TaiKhoan a ON CONVERT(varchar(36),a.ID)=d.ma_chu_the_dang_nhap AND a.TrangThai=1
WHERE c.he_thong_nguon_id=@p1 AND c.ma_cb=@p2 AND f.ma=@p3 AND a.TenDangNhapChuanHoa=@p2
 AND c.dang_hien_dien_nguon=1 AND COALESCE(TRIM(c.huu_tri_nguon),N'') IN(N'',N'0')
 AND COALESCE(TRIM(c.het_hieu_luc_nguon),N'') IN(N'',N'0') AND COALESCE(TRIM(c.ma_bo_phan_nguon),N'')<>N'990'
 AND COALESCE(c.ma_chuc_vu_nguon,N'') NOT LIKE N'%CV1209%'
'@ @($shcnBase,$shcnSourceId,$spec.code,$spec.faculty))
  if($rows.Count -ne 1){throw "Approved account/faculty identity changed for $($spec.code); no configuration written."}
  $rows[0]
 })
 if(@($people.user_id|Select-Object -Unique).Count -ne 9 -or @($people.unit_id|Select-Object -Unique).Count -ne 9){throw 'Nine distinct approved staff and faculties required.'}
 $summary=[ordered]@{action=$Action;target='localhost\DEV2022/ctsv_dev';migration141Applied=$ready;simulationConfigured=(Test-Path -LiteralPath $mappingPath);accounts=$people;writesDatabase=$false}
 if($Action -eq 'plan' -or $Action -eq 'status'){$summary|ConvertTo-Json -Depth 6;return}
 if(-not $ready){throw 'Owner must first synchronize main and migrate through V141. No migration or configuration was run.'}
 $start=[datetimeoffset]::UtcNow
 if(-not $PSBoundParameters.ContainsKey('Until')){$Until=$start.AddDays(90)}
 if($Until -le $start -or $Until -gt $start.AddDays(366)){throw 'Until must be in the future and at most 366 days away.'}
 if(-not (Test-Path -LiteralPath $settingsPath)){throw 'Existing persistent SHCN DEV settings are required.'}
 $settingsText=Get-Content -Raw -Encoding UTF8 -LiteralPath $settingsPath
 $settings=ConvertFrom-Json -InputObject $settingsText -AsHashtable
 $desired=Get-SecretaryDevSettings $settings $mappingPath
 $mapping=[ordered]@{package='ctsv.shcn.secretary.dev.v1';database='ctsv_dev';sourceCode='DEV-SIS-SYNC';assignments=@($people|ForEach-Object {
  [ordered]@{userId=[string]$_.user_id;staffId=[string]$_.staff_id;unitId=[string]$_.unit_id;validFrom=$start.ToUniversalTime().ToString('o');validUntil=$Until.ToUniversalTime().ToString('o');active=$true}
 })}
 if(Test-Path -LiteralPath $mappingPath){
  $existing=Get-Content -Raw -Encoding UTF8 -LiteralPath $mappingPath|ConvertFrom-Json -AsHashtable
  Assert-SecretaryDevMapping $existing $mapping $start
  if($PSBoundParameters.ContainsKey('Until') -and @($existing.assignments|Where-Object {[datetimeoffset]$_['validUntil'] -ne $Until}).Count){throw 'Existing expiry differs. No automatic renewal.'}
  $mapping=$existing
 }else{
  [void][IO.Directory]::CreateDirectory($directory)
  $temporary=$mappingPath+'.'+[guid]::NewGuid().ToString('N')+'.tmp'
  [IO.File]::WriteAllText($temporary,($mapping|ConvertTo-Json -Depth 8),[Text.UTF8Encoding]::new($false))
  Move-Item -LiteralPath $temporary -Destination $mappingPath
 }
 $currentCanonical=ConvertTo-Json -InputObject $settings -Depth 30 -Compress
 $desiredCanonical=ConvertTo-Json -InputObject $desired -Depth 30 -Compress
 if($desiredCanonical -cne $currentCanonical){
  if((Get-Content -Raw -Encoding UTF8 -LiteralPath $settingsPath) -cne $settingsText){throw 'SHCN settings changed concurrently. No overwrite.'}
  $backupPath=$settingsPath+'.secretary-backup-'+[datetime]::UtcNow.ToString('yyyyMMddHHmmssfffffff')
  Copy-Item -LiteralPath $settingsPath -Destination $backupPath
  $temporarySettings=$settingsPath+'.secretary-'+[guid]::NewGuid().ToString('N')+'.tmp'
  [IO.File]::WriteAllText($temporarySettings,($desired|ConvertTo-Json -Depth 30),[Text.UTF8Encoding]::new($false))
  Move-Item -LiteralPath $temporarySettings -Destination $settingsPath -Force
 }
 [ordered]@{status='CONFIGURED';mapping=$mappingPath;accounts=$people;restartRequired=$true;writesDatabase=$false}|ConvertTo-Json -Depth 6
}finally{Close-ShcnTask}
