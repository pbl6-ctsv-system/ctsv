#requires -Version 7.0
[CmdletBinding()]
param(
 [ValidateSet('plan','complete','status')][string]$Action='plan',
 [long]$RoundId=0,
 [string]$RoundName='DEV - Chưa ký - Xem giao diện ghép Phụ lục - 12/12/2026',
 [switch]$VerifyPdf
)
# v1.0.0. Complete ONLY the existing synthetic ClassB GVCN step through the real business API.
# No direct state/artifact updates, new roles, migration, password reset, or faculty-report creation.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskConfig=Read-DevConfig (Get-DevHome $taskRoot)
if($taskConfig.Root -cne $taskRoot -or $taskConfig.BackendPort -ne 8443 -or $taskConfig.FrontendPort -ne 5173){throw 'Exact existing CTSV DEV checkout and ports required.'}
$taskBase='https://127.0.0.1:8443';$taskOrigin='https://127.0.0.1:5173'
$taskFaculty='DEV-SHCN-KHOA-B';$taskClass='DEV-SHCN-LOP-B';$taskUser='dev.thukykhoa'
$taskDirectory=Join-Path $taskRoot 'target/shcn-faculty-report-fixture'
$script:taskToken=$null;$taskConnection=$null;$taskPassword=$null
function Api([string]$method,[string]$path,$body=$null){
 if(-not $path.StartsWith('/api/')){throw 'Only local CTSV API paths allowed.'}
 $headers=@{Origin=$taskOrigin;'X-CSRF-Protection'='1'};if($script:taskToken){$headers.Authorization='Bearer '+$script:taskToken}
 $arguments=@{Uri=$taskBase+$path;Method=$method;Headers=$headers;SkipHttpErrorCheck=$true;TimeoutSec=30}
 if($null -ne $body){$arguments.ContentType='application/json';$arguments.Body=[Text.Encoding]::UTF8.GetBytes(($body|ConvertTo-Json -Depth 8 -Compress))}
 $response=Invoke-WebRequest @arguments
 $value=if($response.RawContentLength -gt 0){ConvertFrom-DevResponse $response.Content}else{$null}
 if([int]$response.StatusCode -notin @(200,202)){
  $code=if($value -and $value.PSObject.Properties['code']){$value.code}else{'UNEXPECTED'}
  throw "HTTP $([int]$response.StatusCode) $code for $method $path; credentials/body omitted."
 }
 return $value
}
function Sql([string]$sql,[object[]]$values=@()){
 $cmd=$taskConnection.CreateCommand();$cmd.CommandText=$sql;$cmd.CommandTimeout=20
 for($i=0;$i -lt $values.Count;$i++){[void]$cmd.Parameters.AddWithValue("@p$i",$values[$i])}
 try{$reader=$cmd.ExecuteReader();try{while($reader.Read()){$row=[ordered]@{};for($i=0;$i -lt $reader.FieldCount;$i++){$row[$reader.GetName($i)]=if($reader.IsDBNull($i)){$null}else{$reader.GetValue($i)}};[pscustomobject]$row}}finally{$reader.Dispose()}}finally{$cmd.Dispose()}
}
function Dossier([string]$id){Api GET "/api/shcn/bien-ban-lop/$id/ho-so-ky"}
function VerifyCompletedPdf($dossier){
 if($dossier.trangThai -cne 'HOAN_TAT' -or -not $dossier.tepSauBuoc1 -or -not $dossier.tepHoanTat){throw 'Completed minutes and both PDFs required for download verification.'}
 New-Item -ItemType Directory -Path $taskDirectory -Force|Out-Null
 $paths=@()
 foreach($file in @($dossier.tepSauBuoc1,$dossier.tepHoanTat)){
  if(-not $file.ready -or [string]$file.id -notmatch '^\d+$'){throw 'Ready file with numeric ID required'}
  $path=Join-Path $taskDirectory "minutes-$($row.id)-file-$($file.id).pdf"
  $response=Invoke-WebRequest -Uri "$taskBase/api/ctsv/tep/$($file.id)/noi-dung" -Headers @{Origin=$taskOrigin;Authorization='Bearer '+$script:taskToken} -OutFile $path -PassThru -SkipHttpErrorCheck -TimeoutSec 30
  if([int]$response.StatusCode -ne 200 -or (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant() -cne $file.sha256){throw 'Authenticated PDF download or SHA-256 verification failed.'}
  $paths+=$path
 }
 $firstBytes=[IO.File]::ReadAllBytes($paths[0]);$finalBytes=[IO.File]::ReadAllBytes($paths[1])
 if($finalBytes.Length -le $firstBytes.Length){throw 'The final PDF must be an incremental update to the first signed PDF.'}
 for($i=0;$i -lt $firstBytes.Length;$i++){if($firstBytes[$i] -ne $finalBytes[$i]){throw 'First signed PDF byte prefix was modified.'}}
 [ordered]@{AuthenticatedDownload=$true;Sha256Matches=$true;FirstSignedPdfPrefixPreserved=$true;FirstFileId=$dossier.tepSauBuoc1.id;FinalFileId=$dossier.tepHoanTat.id;FinalSha256=$dossier.tepHoanTat.sha256;VerifiedAtUtc=[datetime]::UtcNow.ToString('o')}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $taskDirectory "minutes-$($row.id)-pdf-verification.json") -Encoding utf8
}
function Summary($row,$dossier,$progress){
 [ordered]@{Tool='shcn.dev.faculty-report-fixture';Version='1.0.0';Action=$Action;Database='ctsv_dev';Actor=$taskUser;RoundId=$row.dotId;RoundName=$row.tenDot;Faculty=$row.maKhoa;Class=$row.maLop;ScheduleId=$row.lichHopId;MinutesId=$row.id;MinutesState=$dossier.trangThai;SigningState=$dossier.trangThaiKy;SigningError=$dossier.maLoi;CanSignTeacher=$dossier.choPhepKyGvcn;CanReconcile=$dossier.choPhepDoiSoat;FirstFile=$dossier.tepSauBuoc1;FinalFile=$dossier.tepHoanTat;Steps=@($dossier.buocKy|Select-Object thuTu,trangThai,vungKy);CompletedClasses=$progress.soLopHoanTat;TotalClasses=$progress.tongSoLop;CanCreateFacultyReport=$progress.duDieuKienLapBaoCao;FacultyReportNotCreatedByTool=$true;Diagnostics=$diagnostics}
}
try{
 $port=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
 if($port -lt 1 -or $port -gt 65535){throw 'DEV2022 SQL TCP port required.'}
 $taskConnection=[Data.SqlClient.SqlConnection]::new("Server=127.0.0.1,$port;Database=ctsv_dev;Integrated Security=true;Encrypt=true;TrustServerCertificate=true;Connect Timeout=10;Application Name=SHCN DEV faculty-report fixture v1")
 $taskConnection.Open()
 $meta=@(Sql @'
SELECT DB_NAME() dbname,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance_name,
 CASE WHEN owner_sid=SUSER_SID() THEN 1 ELSE 0 END owned,compatibility_level,collation_name,
 (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner') marker
FROM sys.databases WHERE database_id=DB_ID()
'@)
 if($meta.Count -ne 1 -or $meta[0].dbname -cne 'ctsv_dev' -or $meta[0].instance_name -cne 'DEV2022' -or $meta[0].owned -ne 1 -or $meta[0].compatibility_level -ne 160 -or $meta[0].collation_name -cne 'Vietnamese_100_CI_AS_SC' -or $meta[0].marker -cne 'ctsv-local-dev-v1'){throw 'Owned synthetic ctsv_dev target guard failed.'}
 $taskPassword=Open-DevSecret $taskConfig.Accounts.admin.Password
 $login=Api POST '/api/xac-thuc/dang-nhap' @{username=$taskUser;password=$taskPassword}
 $taskPassword=$null;$script:taskToken=[string]$login.accessToken;$login=$null
 $rows=[Collections.Generic.List[object]]::new();$page=0
 do{
  $result=Api GET "/api/shcn/bien-ban-lop?maKhoa=$taskFaculty&page=$page&size=100"
  foreach($item in $result.items){if($item.maKhoa -ceq $taskFaculty -and $item.maLop -ceq $taskClass -and (($RoundId -gt 0 -and [long]$item.dotId -eq $RoundId) -or ($RoundId -eq 0 -and $item.tenDot -ceq $RoundName))){$rows.Add($item)}}
  $page++
 }while($page*100 -lt $result.totalElements)
 if($rows.Count -ne 1 -or -not $rows[0].id){throw 'Exactly one existing synthetic ClassB minutes in the requested published round is required; no data was changed.'}
 $row=$rows[0]
 $stored=@(Sql @'
SELECT b.id,b.trang_thai,l.ma_giao_vien,d.trang_thai round_state,q.id request_id,q.che_do_thuc_hien,q.phien_ban_adapter
FROM shcn.shcn_bien_ban_lop b JOIN shcn.shcn_lich_hop_lop l ON l.id=b.ma_lich_hop
JOIN shcn.shcn_dot_sinh_hoat d ON d.id=b.ma_dot
JOIN dbo.van_ban v ON CONVERT(varchar(36),v.ma_van_ban)=b.ma_ho_so_tai_lieu AND v.ma_phan_he=N'SHCN' AND v.loai_van_ban=N'SHCN_BIEN_BAN_LOP'
JOIN dbo.phien_ban_van_ban p ON p.van_ban_id=v.id
JOIN dbo.yeu_cau_ky q ON q.phien_ban_van_ban_id=p.id AND q.phien_ban_adapter=N'ctsv-shcn-bb-lop-v1'
WHERE b.id=@p0 AND b.ma_khoa=@p1 AND l.ma_lop=@p2 AND b.ma_dot=@p3
'@ @([long]$row.id,$taskFaculty,$taskClass,[long]$row.dotId))
 if($stored.Count -ne 1 -or $stored[0].che_do_thuc_hien -cne 'TEST' -or $stored[0].round_state -cne 'DA_PHAT_HANH' -or $stored[0].ma_giao_vien -cne 'DEV-SHCN-GV-B'){throw 'Existing TEST signing request, published synthetic round and pinned FacultyB teacher required.'}
 $dossier=Dossier $row.id
 $self=Api GET '/api/xac-thuc/toi'
 $diagnostics=[ordered]@{ActiveIamPermissions=@($self.functions|Where-Object {$_.active -and $_.code.StartsWith('shcn.')}|ForEach-Object code);StaffAndPinnedStep=@(Sql @'
SELECT a.TenDangNhap,c.ma_cb,u.id user_id,s.nguoi_dung_noi_bo_id second_step_user,s.trang_thai second_step_state
FROM dbo.TaiKhoan a JOIN dbo.dinh_danh_dang_nhap d ON d.ma_chu_the_dang_nhap=CONVERT(varchar(36),a.ID) AND d.ma_nha_cung_cap=@p0
JOIN dbo.nguoi_dung u ON u.id=d.nguoi_dung_id JOIN dbo.can_bo c ON c.nguoi_dung_id=u.id
JOIN dbo.buoc_ky s ON s.yeu_cau_ky_id=@p1 AND s.thu_tu_ky=2
WHERE a.TenDangNhap=@p2
'@ @($taskBase,[long]$stored[0].request_id,$taskUser));EffectiveScopes=@(Sql @'
SELECT r.ma role_code,p.ma_phan_he,f.ma faculty,p.don_vi_id,p.hieu_luc_tu,p.hieu_luc_den
FROM dbo.TaiKhoan a JOIN dbo.dinh_danh_dang_nhap d ON d.ma_chu_the_dang_nhap=CONVERT(varchar(36),a.ID) AND d.ma_nha_cung_cap=@p0
JOIN dbo.phan_quyen_nguoi_dung p ON p.nguoi_dung_id=d.nguoi_dung_id JOIN dbo.vai_tro r ON r.id=p.vai_tro_id
LEFT JOIN dbo.don_vi f ON f.id=p.don_vi_id WHERE a.TenDangNhap=@p1 AND p.ma_phan_he=N'SHCN'
'@ @($taskBase,$taskUser))}
 $progress=Api GET "/api/shcn/dot-sinh-hoat/$($row.dotId)/bao-cao-khoa/tien-do?maKhoa=$taskFaculty"
 if($VerifyPdf -and $Action -ne 'complete'){VerifyCompletedPdf $dossier}
 if($Action -ne 'complete'){Summary $row $dossier $progress|ConvertTo-Json -Depth 8;return}
 if($dossier.trangThai -ceq 'HOAN_TAT'){
  if($VerifyPdf){VerifyCompletedPdf $dossier}
  Summary $row $dossier $progress|ConvertTo-Json -Depth 8
  if(-not $dossier.tepHoanTat -or -not $dossier.tepHoanTat.ready -or -not $progress.duDieuKienLapBaoCao){throw 'Already signed, but ready PDF/100% faculty progress still needs investigation. No sign was sent.'}
  return
 }
 if($dossier.trangThai -cne 'CHO_GVCN_KY'){throw 'Only the existing GVCN second step may be completed.'}
 if(-not $dossier.tepSauBuoc1 -or -not $dossier.tepSauBuoc1.ready){throw 'The immutable first signed PDF must already be ready.'}
 New-Item -ItemType Directory -Path $taskDirectory -Force|Out-Null
 $intentPath=Join-Path $taskDirectory "minutes-$($row.id)-teacher-consent.json"
 if($dossier.choPhepDoiSoat){
  [void](Api POST "/api/shcn/bien-ban-lop/$($row.id)/doi-soat-ky" @{version=$dossier.version})
 }elseif($dossier.trangThaiKy -in @('queued','signing')){
  Write-Output 'Existing signing request is in progress; polling without a second POST.'
 }else{
  if(Test-Path -LiteralPath $intentPath){throw 'A teacher-sign consent was already dispatched by this tool. Read status/reconcile; never replay sign automatically.'}
  if(-not $dossier.choPhepKyGvcn){throw 'Backend did not grant the pinned teacher permission to sign.'}
  $first=@($dossier.buocKy|Where-Object thuTu -eq 1)
  if($first.Count -ne 1 -or $first[0].trangThai -cne 'completed' -or -not $first[0].vungKy){throw 'Verified completed first step and geometry required.'}
  $box=@{soTrang=[int]$first[0].vungKy.page;x=320;y=60;width=180;height=70;version=[string]$dossier.version}
  $a=$first[0].vungKy
  if($box.x -lt $a.x+$a.width -and $a.x -lt $box.x+$box.width -and $box.y -lt $a.y+$a.height -and $a.y -lt $box.y+$box.height){throw 'Default teacher box overlaps the class-president signature; inspect geometry instead of signing.'}
  $intent=[ordered]@{Tool='shcn.dev.faculty-report-fixture';Version='1.0.0';Actor=$taskUser;MinutesId=$row.id;RoundId=$row.dotId;RequestId=$stored[0].request_id;InputFileId=$dossier.tepSauBuoc1.id;InputSha256=$dossier.tepSauBuoc1.sha256;DispatchIntentUtc=[datetime]::UtcNow.ToString('o');Body=$box}|ConvertTo-Json -Depth 6
  $intentStream=[IO.File]::Open($intentPath,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
  try{$intentBytes=[Text.Encoding]::UTF8.GetBytes($intent);$intentStream.Write($intentBytes,0,$intentBytes.Length);$intentStream.Flush($true)}finally{$intentStream.Dispose()}
  [void](Api POST "/api/shcn/bien-ban-lop/$($row.id)/gvcn-ky" $box)
 }
 $deadline=[datetime]::UtcNow.AddSeconds(45)
 do{
  Start-Sleep -Milliseconds 1000
  $dossier=Dossier $row.id
  if($dossier.trangThai -ceq 'HOAN_TAT'){break}
  if($dossier.trangThaiKy -in @('unknown','failed') -or $dossier.maLoi){throw "Signing not complete: state=$($dossier.trangThaiKy), code=$($dossier.maLoi). Read status; no sign replay."}
 }while([datetime]::UtcNow -lt $deadline)
 $progress=Api GET "/api/shcn/dot-sinh-hoat/$($row.dotId)/bao-cao-khoa/tien-do?maKhoa=$taskFaculty"
 if($VerifyPdf){VerifyCompletedPdf $dossier}
 $summary=Summary $row $dossier $progress
 $summary|ConvertTo-Json -Depth 8|Set-Content -LiteralPath (Join-Path $taskDirectory "minutes-$($row.id)-result.json") -Encoding utf8
 $summary|ConvertTo-Json -Depth 8
 if($dossier.trangThai -cne 'HOAN_TAT' -or -not $dossier.tepHoanTat -or -not $dossier.tepHoanTat.ready -or -not $progress.duDieuKienLapBaoCao){throw 'Completion/ready PDF/100% faculty progress is not yet verified; do not resend the sign command.'}
}finally{
 $script:taskToken=$null;$taskPassword=$null
 if($taskConnection){$taskConnection.Dispose()}
}
