param([ValidateSet('ctsv_dev','ctsv_backpay_test_20261202')][string]$Database='ctsv_dev')
$ErrorActionPreference='Stop'
$bpOut=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../../../docs/mghp/backpay-20261202'));[void][IO.Directory]::CreateDirectory($bpOut)
$db=[Data.SqlClient.SqlConnection]::new("Server=tcp:localhost,56826;Database=$Database;Integrated Security=True;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5");$db.Open();$transaction=$null
function Query([string]$sql,[object[]]$values=@()){$cmd=$db.CreateCommand();$cmd.Transaction=$transaction;$cmd.CommandTimeout=45;$cmd.CommandText=$sql;for($n=0;$n -lt $values.Count;$n++){[void]$cmd.Parameters.AddWithValue("@p$n",$(if($null -eq $values[$n]){[DBNull]::Value}else{$values[$n]}))};return $cmd}
function Scalar([string]$sql,[object[]]$values=@()){$cmd=Query $sql $values;try{$cmd.ExecuteScalar()}finally{$cmd.Dispose()}}
function Rows([string]$sql,[object[]]$values=@()){$cmd=Query $sql $values;$table=[Data.DataTable]::new();$reader=$cmd.ExecuteReader();try{$table.Load($reader)}finally{$reader.Dispose();$cmd.Dispose()};return ,$table}
try{
 if((Scalar "SELECT IIF(CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND owner_sid=SUSER_SID(),1,0) FROM sys.databases WHERE database_id=DB_ID()") -ne 1){throw 'Target owner/instance mismatch'}
 $markerName=if($Database -eq 'ctsv_dev'){'ctsv_dev_owner'}else{'backpay_test_owner'};$markerValue=if($Database -eq 'ctsv_dev'){'ctsv-local-dev-v1'}else{'ctsv-backpay-20261202'}
 if((Scalar 'SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=@p0' @($markerName)) -ne $markerValue){throw 'Target marker mismatch'}
 if((Scalar "SELECT COUNT(*) FROM sys.tables WHERE name=N'mghp_truy_linh_xac_nhan'") -ne 1){throw 'Migrate reviewed backpay schema first'}
 $transaction=$db.BeginTransaction([Data.IsolationLevel]::Serializable)
 [void](Scalar "DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=N'ctsv.backpay.fixture.20261202',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;IF @r<0 THROW 51966,N'Fixture lock unavailable',1;SELECT @r")
 $source=@"
FROM dbo.mghp_ket_qua_hoc_ky k JOIN dbo.mghp_dong_qd d ON d.id=k.dong_qd_id JOIN dbo.mghp_phien_ban_qd v ON v.id=d.phien_ban_qd_id
JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id JOIN dbo.mghp_dot_xet r ON r.id=q.dot_xet_id JOIN dbo.mghp_cong_bo c ON c.phien_ban_qd_id=v.id
WHERE r.trang_thai=N'completed' AND k.la_ban_hien_hanh=1 AND k.trang_thai=N'published' AND k.ty_le_giam>0
"@
 $round=[long](Scalar ('SELECT TOP(1) r.id '+$source+' ORDER BY r.id'))
 $students=Rows ('SELECT DISTINCT TOP(3) k.sinh_vien_id id,d.mssv_luc_chot code,d.ho_ten_luc_chot name '+$source+' AND r.id=@p0 ORDER BY k.sinh_vien_id') @($round)
 if($students.Rows.Count -lt 3){throw 'Expected three existing published fixture students; no new original applications will be created'}
 $tag='CTSV-BACKPAY-20261202'
 $system=Scalar 'SELECT id FROM dbo.he_thong_ngoai WHERE ma=@p0' @($tag)
 if($system -is [DBNull] -or $null -eq $system){$system=Scalar 'INSERT dbo.he_thong_ngoai(ma,ten,dang_hoat_dong,thoi_diem_tao) VALUES(@p0,N''Nguồn kiểm thử truy lĩnh nội bộ'',0,SYSDATETIMEOFFSET());SELECT CAST(SCOPE_IDENTITY() AS bigint)' @($tag)}
 $specs=@(@{code='BP-2024-HK1';name='Học kỳ 1';year='2024–2025';start='2024-09-01';end='2025-01-31'},@{code='BP-2024-HK2';name='Học kỳ 2';year='2024–2025';start='2025-02-01';end='2025-06-30'},@{code='BP-2025-HK1';name='Học kỳ 1';year='2025–2026';start='2025-09-01';end='2026-01-31'})
 $semesters=@(foreach($spec in $specs){$existing=Rows 'SELECT id,can_cu_xac_minh_moc marker FROM dbo.hoc_ky WHERE ma=@p0' @($spec.code);if($existing.Rows.Count){if($existing.Rows[0].marker -ne $tag){throw 'Semester code belongs to other data'};$id=[long]$existing.Rows[0].id}else{$id=[long](Scalar 'INSERT dbo.hoc_ky(ma,ten,nam_hoc_nguon,ngay_bat_dau,ngay_ket_thuc,trang_thai_xac_minh_moc,can_cu_xac_minh_moc) VALUES(@p0,@p1,@p2,@p3,@p4,N''verified'',@p5);SELECT CAST(SCOPE_IDENTITY() AS bigint)' @($spec.code,$spec.name,$spec.year,[datetime]$spec.start,[datetime]$spec.end,$tag))};@{id=$id;name=$spec.name;year=$spec.year}})
 $amounts=@(@(7800000,8400000,9200000),@(7500000,8000000,0),@(0,0,0));$result=@();$sIndex=0
 foreach($student in $students.Rows){$periods=@();for($i=0;$i -lt $semesters.Count;$i++){$semester=$semesters[$i];$external="$tag/$($student.id)/$i";$amount=[decimal]$amounts[$sIndex][$i];$current=Rows 'SELECT id,he_thong_nguon_id,ma_dinh_danh_ben_ngoai,hoc_phi_da_nop FROM dbo.hoc_phi_sinh_vien_ky WHERE sinh_vien_id=@p0 AND hoc_ky_id=@p1 AND dang_hien_dien_nguon=1' @([long]$student.id,[long]$semester.id)
   if($current.Rows.Count){if($current.Rows[0].he_thong_nguon_id -ne $system -or $current.Rows[0].ma_dinh_danh_ben_ngoai -ne $external -or $current.Rows[0].hoc_phi_da_nop -ne $amount){throw 'Existing tuition is not this fixture; no overwrite'}}else{$hash=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes("$external|$amount"))).ToLowerInvariant();[void](Scalar 'INSERT dbo.hoc_phi_sinh_vien_ky(sinh_vien_id,hoc_ky_id,hoc_phi_da_nop,hoc_ky_ma_goc_nguon,ma_ho_so_goc_nguon,he_thong_nguon_id,ma_dinh_danh_ben_ngoai,thoi_diem_tao,thoi_diem_cap_nhat,sha256_ban_ghi_nguon,phien_ban_anh_xa,trang_thai_chuan_hoa,dang_hien_dien_nguon) VALUES(@p0,@p1,@p2,@p7,@p3,@p4,@p5,SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET(),@p6,N''backpay-fixture-v1'',N''normalized'',1)' @([long]$student.id,[long]$semester.id,$amount,$tag,[long]$system,$external,$hash,([string]@(2410,2420,2510)[$i])))}
   $periods+=@{id=$semester.id;name=$semester.name;year=$semester.year;paid=$amount}
  };$result+=@{id=[long]$student.id;code=[string]$student.code;name=[string]$student.name;periods=$periods};$sIndex++}
 $transaction.Commit();$transaction.Dispose();$transaction=$null
 @{database=$Database;marker=$tag;roundId=$round;students=$result;realServices='React/Spring/SQL real; Foundation tuition fixture only; no SIS/CA calls'}|ConvertTo-Json -Depth 7|Set-Content "$bpOut/fixture-$Database.json" -Encoding utf8
 Write-Output "Fixture prepared/reused: 3 existing published students, 3 historical semesters, no original applications/results/signatures changed."
}catch{if($transaction){$transaction.Rollback()};throw}finally{if($transaction){$transaction.Dispose()};$db.Dispose()}
