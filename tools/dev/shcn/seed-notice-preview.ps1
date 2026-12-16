#requires -Version 7.0
[CmdletBinding()]
param([ValidateSet('plan','seed','status')][string]$Action='plan')
# Owner 12/12/2026: prepare one unsigned draft for the real upload/appendix UI.
# Business writes use existing authenticated APIs; no state reset, signing, migration or provisioning.
$ErrorActionPreference='Stop'
Set-StrictMode -Version Latest
$seedRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $seedRoot 'tools/dev/Dev.Common.ps1')
$seedHome=Get-DevHome $seedRoot
$seedConfig=Read-DevConfig $seedHome
if($seedConfig.Root -cne $seedRoot -or $seedConfig.BackendPort -ne 8443){throw 'Exact existing DEV checkout/HTTPS required'}
$seedEvidence=Join-Path $seedRoot 'target/shcn-notice-preview-seed-20261212'
$seedPackage='ctsv.shcn.dev.notice-preview'
$seedMarker='shcn_dev_notice_preview_20261212_v1'
$seedName='DEV - Chưa ký - Xem giao diện ghép Phụ lục - 12/12/2026'
$seedOperation=[guid]'d77c94e2-e289-4a64-8d50-1f85c6be8512'
$seedPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
if($seedPort -lt 1 -or $seedPort -gt 65535){throw 'Verified SQL port required'}
$seedDb=[Data.SqlClient.SqlConnection]::new("Server=127.0.0.1,$seedPort;Database=ctsv_dev;Integrated Security=true;Encrypt=true;TrustServerCertificate=true;Connect Timeout=5;Application Name=SHCN unsigned preview seed v1")
$seedToken=$null
function Rows([string]$Sql,[object[]]$Values=@(),[int]$Timeout=30){
 $command=$seedDb.CreateCommand();$command.CommandText=$Sql;$command.CommandTimeout=$Timeout
 for($i=0;$i -lt $Values.Count;$i++){[void]$command.Parameters.AddWithValue("@p$i",$Values[$i])}
 try{$reader=$command.ExecuteReader();try{while($reader.Read()){$row=[ordered]@{};for($i=0;$i -lt $reader.FieldCount;$i++){$row[$reader.GetName($i)]=if($reader.IsDBNull($i)){$null}else{$reader.GetValue($i)}};[pscustomobject]$row}}finally{$reader.Dispose()}}finally{$command.Dispose()}
}
function Scalar([string]$Sql,[object[]]$Values=@(),[int]$Timeout=30){$rows=@(Rows $Sql $Values $Timeout);if($rows.Count -ne 1){throw 'Expected one scalar row'};($rows[0].PSObject.Properties|Select-Object -First 1).Value}
function Ledger{$value=Scalar 'SELECT (SELECT CONVERT(nvarchar(4000),value) FROM sys.extended_properties WHERE class=0 AND name=@p0) value' @($seedMarker);if($value){$value|ConvertFrom-Json -AsHashtable}else{$null}}
function Store-Ledger([Collections.IDictionary]$Value){
 $text=$Value|ConvertTo-Json -Depth 5 -Compress
 if([Text.Encoding]::Unicode.GetByteCount($text) -gt 7400){throw 'Ledger too large'}
 if(Ledger){[void](Rows 'EXEC sys.sp_updateextendedproperty @name=@p0,@value=@p1' @($seedMarker,$text))}else{[void](Rows 'EXEC sys.sp_addextendedproperty @name=@p0,@value=@p1' @($seedMarker,$text))}
}
function Read-Json([string]$Sql){[string](Scalar ('SELECT ('+$Sql+' FOR JSON PATH,INCLUDE_NULL_VALUES) value'))}
function Protected-Snapshot{
 $queries=[ordered]@{
  OldRound='SELECT * FROM shcn.shcn_dot_sinh_hoat WHERE id=3 ORDER BY id'
  OldAudiences='SELECT * FROM shcn.shcn_doi_tuong_ap_dung WHERE ma_dot=3 ORDER BY id'
  OldTemplate='SELECT * FROM shcn.shcn_mau_bien_ban WHERE ma_dot=3 ORDER BY id'
  OldSections='SELECT * FROM shcn.shcn_muc_bien_ban WHERE ma_mau IN(SELECT id FROM shcn.shcn_mau_bien_ban WHERE ma_dot=3) ORDER BY id'
  OldSchedules='SELECT * FROM shcn.shcn_lich_hop_lop WHERE ma_dot=3 ORDER BY id'
  OldNotices='SELECT * FROM shcn.shcn_thong_bao_dot WHERE ma_dot=3 ORDER BY id'
  SigningRequests='SELECT * FROM dbo.yeu_cau_ky WHERE id IN(11,30) ORDER BY id'
  SigningAttempts='SELECT * FROM dbo.lan_goi_dich_vu_ky WHERE yeu_cau_ky_id=30 ORDER BY id'
  SigningReceipts='SELECT * FROM dbo.bien_nhan_ky WHERE yeu_cau_ky_id=30 ORDER BY id'
  SignedArtifacts='SELECT * FROM dbo.tep_ket_qua_ky WHERE yeu_cau_ky_id=30 ORDER BY id'
  Assignments='SELECT * FROM shcn.shcn_danh_sach_phan_cong_tong_hop ORDER BY id'
  Accounts='SELECT ID,TenDangNhap FROM dbo.TaiKhoan ORDER BY ID'
  Roles='SELECT * FROM dbo.TaiKhoan_VaiTro ORDER BY TaiKhoanID,VaiTroID'
  Scopes='SELECT * FROM dbo.phan_quyen_nguoi_dung ORDER BY id'
  Links='SELECT * FROM dbo.dinh_danh_dang_nhap ORDER BY id'
  History='SELECT * FROM dbo.flyway_schema_history ORDER BY installed_rank'
 }
 $result=[ordered]@{}
 foreach($entry in $queries.GetEnumerator()){$result[$entry.Key]=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes((Read-Json $entry.Value))))}
 $result
}
function Guard{
 $meta=@(Rows "SELECT DB_NAME() dbname,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance_name,CASE WHEN SUSER_SNAME(owner_sid)=SUSER_SNAME() THEN 1 ELSE 0 END owned,compatibility_level,collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner') marker FROM sys.databases WHERE database_id=DB_ID()")
 if($meta.Count -ne 1 -or $meta[0].dbname -cne 'ctsv_dev' -or $meta[0].instance_name -cne 'DEV2022' -or $meta[0].owned -ne 1 -or $meta[0].compatibility_level -ne 160 -or $meta[0].collation_name -cne 'Vietnamese_100_CI_AS_SC' -or $meta[0].marker -cne 'ctsv-local-dev-v1'){throw 'DEV target/owner/marker mismatch'}
 if([int](Scalar 'SELECT COUNT(*) value FROM dbo.flyway_schema_history WHERE success=1') -ne 81){throw 'Expected existing V81; never migrate'}
 if([int](Scalar "SELECT COUNT(*) value FROM shcn.shcn_dot_sinh_hoat WHERE id=3 AND trang_thai='DA_DUYET_KY' AND ngay_phat_hanh IS NULL") -ne 1){throw 'Preserved signed round changed'}
 if([int](Scalar "SELECT COUNT(*) value FROM dbo.yeu_cau_ky WHERE id=30 AND trang_thai='completed'") -ne 1){throw 'Preserved signature changed'}
}
function Api([string]$Method,[string]$Path,$Body=$null){
 $headers=@{Origin='https://127.0.0.1:5173';'X-CSRF-Protection'='1';Authorization='Bearer '+$seedToken}
 $arguments=@{Uri=('https://127.0.0.1:8443'+$Path);Method=$Method;Headers=$headers;TimeoutSec=45;SkipHttpErrorCheck=$true}
 if($null -ne $Body){$arguments.ContentType='application/json';$arguments.Body=[Text.Encoding]::UTF8.GetBytes(($Body|ConvertTo-Json -Depth 12 -Compress))}
 $response=Invoke-WebRequest @arguments
 if($response.StatusCode -lt 200 -or $response.StatusCode -ge 300){$code=try{($response.Content|ConvertFrom-Json).code}catch{'REQUEST_FAILED'};throw "$Method $Path returned HTTP $($response.StatusCode) $code; no automatic command replay"}
 if($response.Content){$response.Content|ConvertFrom-Json}
}
function Login{
 $password=Open-DevSecret $seedConfig.Accounts.specialist.Password
 try{$response=Invoke-WebRequest -Uri 'https://127.0.0.1:8443/api/xac-thuc/dang-nhap' -Method Post -Headers @{Origin='https://127.0.0.1:5173';'X-CSRF-Protection'='1'} -ContentType 'application/json' -Body ([Text.Encoding]::UTF8.GetBytes((@{username=$seedConfig.Accounts.specialist.Username;password=$password}|ConvertTo-Json -Compress))) -SkipHttpErrorCheck
  if($response.StatusCode -ne 200){throw 'Specialist login failed; credential details omitted'}
  $script:seedToken=($response.Content|ConvertFrom-Json).accessToken
 }finally{$password=$null}
}
try{
 $seedDb.Open();Guard;Login
 $record=Ledger
 if($record -and ($record.Package -cne $seedPackage -or $record.Operation -cne $seedOperation.ToString())){throw 'Foreign ledger; no takeover'}
 $source=Api GET '/api/shcn/dot-sinh-hoat/3'
 $existing=@(Rows "SELECT id,ten_dot,trang_thai FROM shcn.shcn_dot_sinh_hoat WHERE ma_hoc_ky='2610' AND trang_thai IN('NHAP','BI_TRA_LAI','CHO_PHO_PHONG_DUYET_KY')")
 $owned=@(Rows 'SELECT id,ten_dot,trang_thai FROM shcn.shcn_dot_sinh_hoat WHERE ten_dot=@p0' @($seedName))
 if($owned.Count -gt 1){throw 'Duplicate sample name; inspect manually'}
 if($record -and -not $record.RoundId -and $record.Stage -ceq 'creating'){
  if($owned.Count -ne 1){throw 'Uncertain create without unique read-back; do not replay POST'}
  $record.RoundId=[string]$owned[0].id;$record.Stage='created';if($Action -eq 'seed'){Store-Ledger $record}
 }
 if(-not $record -and $owned.Count){throw 'Existing sample without owned ledger; no takeover'}
 if($existing.Count -and (-not $record -or @($existing|Where-Object {([string]$_.id) -cne [string]$record.RoundId}).Count)){throw 'Another open round already exists for 2610; preserve it'}
 $plan=[ordered]@{Package=$seedPackage;Version='1.0.0';Database='DEV2022/ctsv_dev';SqlPort=$seedPort;Semester='2610';Name=$seedName;SourceRound='3';SourceAssignment=$source.maDanhSachPhanCongTongHop;ExpectedClasses=$source.tongSoLop;ExistingRound=if($record){$record.RoundId}else{$null};Stage=if($record){$record.Stage}else{'not_created'};Signing=$false;NoticeUpload=$false;PermissionsChanged=$false}
 if($Action -ne 'seed'){$plan|ConvertTo-Json -Depth 5;return}
 [void](New-Item -ItemType Directory -Force -Path $seedEvidence)
 [void](Rows "DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=N'SHCN_DEV_NOTICE_PREVIEW_SEED',@LockMode='Exclusive',@LockOwner='Session',@LockTimeout=5000;IF @r<0 THROW 51931,'Seed lock unavailable',1")
 if($record -and $record.Stage -ceq 'ready'){
  $current=Api GET ('/api/shcn/dot-sinh-hoat/'+$record.RoundId)
  [ordered]@{Status='ALREADY_EXISTS';RoundId=$record.RoundId;State=$current.trangThai;Scheduled=$current.soLopDaXepLich;Total=$current.tongSoLop;Url=('https://127.0.0.1:5173/shcn/dot-sinh-hoat?dotId='+$record.RoundId);Writes=0}|ConvertTo-Json;return
 }
 $before=Protected-Snapshot;$before|ConvertTo-Json|Set-Content (Join-Path $seedEvidence 'protected-before.json') -Encoding utf8
 if(-not $record){
  $directory=[string](Scalar "SELECT CONVERT(nvarchar(1024),SERVERPROPERTY('InstanceDefaultBackupPath')) value")
  $backup=Join-Path $directory ('ctsv_dev_pre_unsigned_notice_'+(Get-Date -Format yyyyMMdd_HHmmss)+'_'+[guid]::NewGuid().ToString('N').Substring(0,8)+'.bak')
  [void](Rows 'BACKUP DATABASE [ctsv_dev] TO DISK=@p0 WITH COPY_ONLY,CHECKSUM' @($backup) 180)
  [void](Rows 'RESTORE VERIFYONLY FROM DISK=@p0 WITH CHECKSUM' @($backup) 180)
  @{Path=$backup;CopyOnly=$true;Checksum=$true;Verified=$true}|ConvertTo-Json|Set-Content (Join-Path $seedEvidence 'backup.json') -Encoding utf8
  $record=[ordered]@{Package=$seedPackage;Version='1.0.0';Operation=$seedOperation.ToString();Stage='creating';RoundId='';CreatedAtUtc=[DateTimeOffset]::UtcNow.ToString('o')};Store-Ledger $record
  $audiences=@($source.doiTuongApDung|ForEach-Object{@{loaiDoiTuong=$_.loaiDoiTuong;maDoiTuong=$_.maDoiTuong;hinhThuc=$_.hinhThuc;tuNgay=$_.tuNgay;denNgay=$_.denNgay}})
  $created=Api POST '/api/shcn/dot-sinh-hoat' @{maHocKy='2610';tenDot=$seedName;tietUuTienDau=11;tietUuTienCuoi=12;doiTuongApDung=$audiences}
  $record.RoundId=[string]$created.id;$record.Stage='created';Store-Ledger $record
 }
 $roundId=[string]$record.RoundId
 $round=Api GET ('/api/shcn/dot-sinh-hoat/'+$roundId)
 if($round.tenDot -cne $seedName -or $round.trangThai -cne 'NHAP' -or $round.tongSoLop -ne $source.tongSoLop){throw 'Owned draft changed; do not overwrite'}
 $meetings=Api GET ('/api/shcn/dot-sinh-hoat/'+$roundId+'/lich-hop?page=0&size=100')
 if($record.Stage -ceq 'created'){
  $record.Stage='scheduling';Store-Ledger $record
  [void](Api POST ('/api/shcn/dot-sinh-hoat/'+$roundId+'/xep-lich') @{cheDo='CHI_LOP_CHUA_XEP'})
 }
 for($i=0;$i -lt 45;$i++){
  $meetings=Api GET ('/api/shcn/dot-sinh-hoat/'+$roundId+'/lich-hop?page=0&size=100')
  if($meetings.thongKe.soLopDangXepLich -eq 0){break};Start-Sleep -Seconds 1
 }
 if($meetings.thongKe.soLopDaXepLich -ne $meetings.thongKe.tongSoLop){$meetings|ConvertTo-Json -Depth 8|Set-Content (Join-Path $seedEvidence 'schedule-incomplete.json') -Encoding utf8;throw 'Draft exists but scheduling is incomplete; inspect instead of replaying commands'}
 $listing=Api GET ('/api/shcn/dot-sinh-hoat/'+$roundId+'/thong-bao')
 if($null -ne $listing.hienHanh -or -not $listing.canPrepare){throw 'Expected empty editable notice; no reset or upload'}
 $after=Protected-Snapshot;$after|ConvertTo-Json|Set-Content (Join-Path $seedEvidence 'protected-after.json') -Encoding utf8
 $changed=@($before.Keys|Where-Object {$before[$_] -cne $after[$_]});if($changed.Count){throw ('Protected data changed: '+($changed -join ', '))}
 $record.Stage='ready';$record['ReadyAtUtc']=[DateTimeOffset]::UtcNow.ToString('o');Store-Ledger $record
 if([int](Scalar 'SELECT COUNT(*) value FROM dbo.nhat_ky_thao_tac WHERE ma_lien_ket_yeu_cau=@p0' @($seedOperation)) -eq 0){[void](Rows "INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,hanh_dong,loai_doi_tuong,doi_tuong_id,ma_lien_ket_yeu_cau,ly_do,thoi_diem_tao) VALUES(NEWID(),N'dev_maintenance',N'SHCN_DEV_UNSIGNED_NOTICE_PREVIEW_SEEDED',N'shcn_dot',@p0,@p1,N'Owner 12/12/2026 yêu cầu đợt nháp chưa ký để xem giao diện tải PDF và ghép Phụ lục. Tạo/xếp lịch qua API; giữ đợt 3, chữ ký, quyền và nguồn; không upload/trình/ký.',SYSDATETIMEOFFSET())" @($roundId,$seedOperation))}
 $result=[ordered]@{Status='READY';RoundId=$roundId;State='NHAP';Semester='2610';Name=$seedName;Scheduled=$meetings.thongKe.soLopDaXepLich;Total=$meetings.thongKe.tongSoLop;NoticeUploaded=$false;Submitted=$false;Signed=$false;ProtectedGroups=$before.Count;ProtectedChanges=$changed;Url=('https://127.0.0.1:5173/shcn/dot-sinh-hoat?dotId='+$roundId)}
 $result|ConvertTo-Json -Depth 5|Set-Content (Join-Path $seedEvidence 'result.json') -Encoding utf8
 $meetings|ConvertTo-Json -Depth 8|Set-Content (Join-Path $seedEvidence 'meetings.json') -Encoding utf8
 $result|ConvertTo-Json -Depth 5
}finally{$seedToken=$null;$seedDb.Dispose()}
